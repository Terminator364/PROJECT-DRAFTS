package org.pcrc.mobile;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/** One-time pairing and transparent local health view; no per-operation prompts. */
public final class MainActivity extends Activity {
    private PcrcConfig config;
    private JobDatabase database;
    private TextView status;
    private EditText endpoint;
    private EditText device;
    private EditText grant;
    private EditText secret;
    private EditText validity;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        config = new PcrcConfig(this);
        database = new JobDatabase(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
        }
        buildUi();
        refresh();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);

        status = new TextView(this);
        status.setTextSize(16);
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        endpoint = field("PCRC HTTPS endpoint", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        device = field("Identifiant de l’appareil provisionné", InputType.TYPE_CLASS_TEXT);
        device.setText(config.deviceId());
        grant = field("Grant ID", InputType.TYPE_CLASS_TEXT);
        secret = field("Pairing secret / bearer (une fois)", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        validity = field("Grant validity seconds (max 10000)", InputType.TYPE_CLASS_NUMBER);
        validity.setText("10000");
        root.addView(endpoint);
        root.addView(device);
        root.addView(grant);
        root.addView(secret);
        root.addView(validity);

        Button pair = new Button(this);
        pair.setText("Associer et démarrer");
        pair.setOnClickListener(v -> pairAndStart());
        root.addView(pair);

        Button accessibility = new Button(this);
        accessibility.setText("Activer le pont UI Android");
        accessibility.setOnClickListener(v -> openAccessibilitySettings());
        root.addView(accessibility);

        Button revoke = new Button(this);
        revoke.setText("Révoquer immédiatement");
        revoke.setOnClickListener(v -> {
            config.revoke();
            stopService(new Intent(this, PcrcAgentService.class));
            refresh();
        });
        root.addView(revoke);

        setContentView(root);
    }

    private EditText field(String hint, int inputType) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(inputType);
        field.setSingleLine(true);
        return field;
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception failure) {
            status.setText("Réglages Accessibilité indisponibles: " + failure.getMessage());
        }
    }

    private void pairAndStart() {
        try {
            long seconds = Long.parseLong(validity.getText().toString().trim());
            config.pair(endpoint.getText().toString(), grant.getText().toString(),
                    seconds, secret.getText().toString(), device.getText().toString());
            Intent service = new Intent(this, PcrcAgentService.class);
            service.setAction(PcrcAgentService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
            else startService(service);
            refresh();
        } catch (Exception failure) {
            status.setText("Association refusée: " + failure.getMessage());
        }
    }

    private void refresh() {
        String expiry = config.grantExpiresAtMs() == 0 ? "non défini"
                : DateFormat.getDateTimeInstance().format(new Date(config.grantExpiresAtMs()));
        boolean uiEnabled = false;
        try {
            uiEnabled = PcrcAccessibilityService.status().optBoolean("enabled", false);
        } catch (Exception ignored) {
            // Status remains conservative when Android does not expose the service.
        }
        status.setText("PCRC Mobile agent\n\n"
                + "Device: " + config.deviceId() + "\n"
                + "Pairé: " + config.isPaired() + "\n"
                + "Révoqué: " + config.revoked() + "\n"
                + "Expiration: " + expiry + "\n"
                + "Demandes persistantes: " + database.pendingCount() + "\n"
                + "Workers: 2 | capacité: 100\n"
                + "Mémoire: arrêt <100 MiB, attente <200 MiB, reprise 250 MiB\n"
                + "Pont UI Android: " + (uiEnabled ? "activé" : "autorisation requise") + "\n"
                + "Transport: HTTPS signé / bearer compatibilité, sans root");
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null) refresh();
    }

    @Override protected void onDestroy() {
        database.close();
        super.onDestroy();
    }
}
