package org.pcrc.mobile;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.IBinder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Persistent Android agent. It is dormant until a valid one-time pairing is
 * present, then polls signed PCRC envelopes and executes only allowlisted
 * Android workflows through the durable two-worker queue.
 */
public final class PcrcAgentService extends Service {
    public static final String ACTION_START = "org.pcrc.mobile.START";
    public static final String ACTION_REVOKE = "org.pcrc.mobile.REVOKE";
    private static final String CHANNEL = "pcrc_mobile_agent";
    private static final int NOTIFICATION_ID = 41;
    private static final String DEFAULT_MISSION = "PCRC-MOBILE-AUTO";
    private static final long RETRY_MIN_MS = 5000L;
    private static final long RETRY_MAX_MS = 120000L;

    private PcrcConfig config;
    private JobDatabase database;
    private JobExecutor executor;
    private PcrcTransport transport;
    private PcrcWorkflow workflow;
    private ScheduledExecutorService scheduler;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile boolean memoryPaused;
    private volatile int transientFailures;
    private volatile long retryAfterMs;

    @Override public void onCreate() {
        super.onCreate();
        config = new PcrcConfig(this);
        database = new JobDatabase(this);
        database.recoverNonTerminal();
        executor = new JobExecutor(database);
        transport = new PcrcTransport(config);
        workflow = new PcrcWorkflow(this);
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, notification("PCRC Mobile: agent prêt"));
        registerConnectivity();
        scheduler = Executors.newScheduledThreadPool(1);
        restoreQueuedJobs();
        scheduler.scheduleWithFixedDelay(this::syncOnce, 0L, 15L, TimeUnit.SECONDS);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_REVOKE.equals(intent.getAction())) {
            config.revoke();
            stopSelf();
            return START_NOT_STICKY;
        }
        triggerSync();
        return START_STICKY;
    }

    private void restoreQueuedJobs() {
        List<JobDatabase.JobRecord> records = database.queuedJobs();
        for (JobDatabase.JobRecord record : records) {
            executor.restore(record, () -> executeRecord(record));
        }
    }

    private void syncOnce() {
        try {
            if (!config.isPaired()) return;
            long now = System.currentTimeMillis();
            if (now < retryAfterMs) return;

            ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            if (manager != null) {
                manager.getMemoryInfo(info);
                ResourcePolicy.Decision decision = ResourcePolicy.decide(info.availMem);
                if (decision == ResourcePolicy.Decision.STOP) {
                    memoryPaused = true;
                    updateNotification("PCRC Mobile: arrêt sécurité mémoire");
                    stopSelf();
                    return;
                }
                if (memoryPaused && !ResourcePolicy.mayResume(info.availMem)) {
                    updateNotification("PCRC Mobile: attente mémoire (reprise à 250 Mio)");
                    return;
                }
                if (decision == ResourcePolicy.Decision.WAIT
                        || (memoryPaused && ResourcePolicy.mayResume(info.availMem))) {
                    if (!ResourcePolicy.mayResume(info.availMem)) {
                        memoryPaused = true;
                        updateNotification("PCRC Mobile: attente mémoire (<200 Mio)");
                        return;
                    }
                    memoryPaused = false;
                }
            }

            PcrcTransport.Result response = transport.poll(DEFAULT_MISSION);
            if (!response.ok()) {
                if (response.code == 401 || response.code == 403) {
                    updateNotification("PCRC Mobile: autorisation expirée/révoquée");
                } else if (response.retryable()) {
                    scheduleRetry();
                } else if (response.code == 404 || response.code == 405) {
                    updateNotification("PCRC Mobile: route exécuteur Core non publiée");
                } else {
                    updateNotification("PCRC Mobile: serveur HTTP " + response.code);
                }
                return;
            }
            markSuccess();
            if (response.body.length() == 0) return;
            enqueueJobs(response.body);
            updateNotification("PCRC Mobile: " + database.pendingCount() + " demande(s)");
        } catch (SecurityException denied) {
            updateNotification("PCRC Mobile: autorisation expirée/révoquée");
        } catch (Exception transientFailure) {
            scheduleRetry();
            updateNotification("PCRC Mobile: reprise réseau en attente");
        }
    }

    private void scheduleRetry() {
        int exponent = Math.min(transientFailures, 5);
        long delay = RETRY_MIN_MS << exponent;
        if (delay > RETRY_MAX_MS) delay = RETRY_MAX_MS;
        transientFailures = Math.min(transientFailures + 1, 6);
        retryAfterMs = System.currentTimeMillis() + delay;
    }

    private void markSuccess() {
        transientFailures = 0;
        retryAfterMs = 0L;
    }

    private void enqueueJobs(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray jobs = root.optJSONArray("jobs");
        if (jobs == null && root.has("job_id")) {
            jobs = new JSONArray();
            jobs.put(root);
        }
        if (jobs == null) return;
        for (int i = 0; i < jobs.length(); i++) {
            JSONObject job = jobs.getJSONObject(i);
            String jobId = job.optString("job_id", "");
            String missionId = job.optString("mission_id", DEFAULT_MISSION);
            String operation = job.optString("operation", "");
            String resource = job.optString("resource_key", operation);
            long expires = job.optLong("expires_at_ms", config.grantExpiresAtMs());
            String envelope = job.toString();
            if (jobId.isEmpty() || operation.isEmpty()) continue;
            String effectKey = job.optString("effect_key", missionId + ":" + jobId);
            executor.admitPersistent(jobId, missionId, envelope, resource, expires, effectKey,
                    () -> executeRecord(new JobDatabase.JobRecord(
                            jobId, missionId, envelope, "QUEUED", effectKey, resource, expires, 0)));
        }
    }

    private void executeRecord(JobDatabase.JobRecord record) {
        try {
            JSONObject envelope = new JSONObject(record.envelopeJson);
            String operation = envelope.optString("operation", "");
            JSONObject payload = envelope.optJSONObject("payload");
            if (payload == null) payload = new JSONObject();
            JSONObject result = workflow.execute(operation, payload);
            database.markResult(record.jobId, "VERIFYING", result.toString(), null);
            PcrcTransport.Result delivery = transport.postResult(record.missionId,
                    record.jobId, record.effectKey, "DONE", result.toString());
            if (delivery.ok()) {
                database.markResult(record.jobId, "DONE", result.toString(), null);
            } else {
                database.markResult(record.jobId, "VERIFYING", result.toString(),
                        "result delivery HTTP " + delivery.code);
            }
        } catch (SecurityException denied) {
            database.markResult(record.jobId, "FAILED", "{}", denied.toString());
            throw denied;
        } catch (Exception failure) {
            database.markResult(record.jobId, "FAILED", "{}", failure.toString());
            throw new IllegalStateException(failure);
        }
    }

    private void triggerSync() {
        if (scheduler != null) scheduler.execute(this::syncOnce);
    }

    private void registerConnectivity() {
        connectivity = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (connectivity == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { triggerSync(); }
            @Override public void onCapabilitiesChanged(Network network,
                    NetworkCapabilities capabilities) { triggerSync(); }
        };
        try { connectivity.registerDefaultNetworkCallback(networkCallback); }
        catch (Exception ignored) { }
    }

    private Notification notification(String text) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        builder.setContentTitle("PCRC Mobile")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        return builder.build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification(text));
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "PCRC Mobile agent", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override public void onDestroy() {
        if (connectivity != null && networkCallback != null) {
            try { connectivity.unregisterNetworkCallback(networkCallback); } catch (Exception ignored) { }
        }
        if (scheduler != null) scheduler.shutdownNow();
        if (executor != null) executor.close();
        if (database != null) database.close();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
