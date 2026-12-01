package org.pcrc.mobile;

import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;

/**
 * HTTPS-only transport for signed, idempotent PCRC envelopes.
 *
 * The executor protocol uses /v1/mobile/* with HMAC-signed envelopes. The
 * compatibility methods use the installed Core's existing POST /v1/submit and
 * POST /v1/status bearer contract, so the same APK can control a current PCRC
 * Core while the executor-side route is promoted separately.
 */
public final class PcrcTransport {
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_BODY_BYTES = 1024 * 1024;

    private final PcrcConfig config;

    public PcrcTransport(PcrcConfig config) {
        this.config = config;
    }

    /** Poll the executor queue. The Core must explicitly publish this route. */
    public Result poll(String missionId) throws Exception {
        ensureAuthorized();
        long now = System.currentTimeMillis();
        long expires = config.grantExpiresAtMs();
        String requestId = UUID.randomUUID().toString();
        String nonce = UUID.randomUUID().toString();
        String canonical = canonical(config.deviceId(), missionId, requestId, "poll",
                "", "{}", now, expires, nonce);
        String query = "?device_id=" + enc(config.deviceId())
                + "&mission_id=" + enc(missionId)
                + "&grant_id=" + enc(config.grantId())
                + "&request_id=" + enc(requestId);
        String[] headers = signedHeaders(missionId, requestId, expires, now, nonce,
                sign(canonical));
        return request("GET", endpoint("/v1/mobile/poll" + query), null, headers);
    }

    public Result postEnvelope(String missionId, String requestId, String operation,
                               String payloadJson, String effectKey) throws Exception {
        ensureAuthorized();
        long now = System.currentTimeMillis();
        long expires = config.grantExpiresAtMs();
        String nonce = UUID.randomUUID().toString();
        String payload = payloadJson == null ? "{}" : payloadJson;
        String canonical = canonical(config.deviceId(), missionId, requestId, operation,
                effectKey, payload, now, expires, nonce);
        JSONObject body = new JSONObject();
        body.put("device_id", config.deviceId());
        body.put("mission_id", missionId);
        body.put("request_id", requestId);
        body.put("operation", operation);
        body.put("effect_key", effectKey);
        body.put("payload", new JSONObject(payload));
        body.put("created_at_ms", now);
        body.put("grant_expires_at_ms", expires);
        body.put("nonce", nonce);
        body.put("signature", sign(canonical));
        return request("POST", endpoint("/v1/mobile/envelope"), body.toString(), requestHeaders(
                missionId, requestId, expires));
    }

    public Result postResult(String missionId, String requestId, String effectKey,
                             String state, String resultJson) throws Exception {
        ensureAuthorized();
        long now = System.currentTimeMillis();
        long expires = config.grantExpiresAtMs();
        String payload = resultJson == null ? "{}" : resultJson;
        String nonce = UUID.randomUUID().toString();
        String canonical = canonical(config.deviceId(), missionId, requestId, "result",
                effectKey, payload, now, expires, nonce);
        JSONObject body = new JSONObject();
        body.put("device_id", config.deviceId());
        body.put("mission_id", missionId);
        body.put("request_id", requestId);
        body.put("effect_key", effectKey);
        body.put("state", state);
        body.put("result", new JSONObject(payload));
        body.put("created_at_ms", now);
        body.put("grant_expires_at_ms", expires);
        body.put("nonce", nonce);
        body.put("signature", sign(canonical));
        return request("POST", endpoint("/v1/mobile/result"), body.toString(), requestHeaders(
                missionId, requestId, expires));
    }

    /**
     * Compatibility path for the installed PCRC MobileBridge. It does not
     * execute on Android; it submits an allowlisted request to the HP Core.
     */
    public Result submitToCurrentCore(String operation, JSONObject arguments,
                                      String missionId, String idempotencyKey) throws Exception {
        ensureAuthorized();
        if (operation == null || operation.trim().isEmpty()
                || arguments == null || missionId == null || idempotencyKey == null
                || idempotencyKey.trim().isEmpty()) {
            throw new IllegalArgumentException("current Core request fields required");
        }
        long issued = System.currentTimeMillis() / 1000L;
        long grantExpiry = config.grantExpiresAtMs() / 1000L;
        long expires = Math.min(grantExpiry, issued + 9000L);
        if (expires <= issued) throw new SecurityException("grant expired");
        JSONObject body = new JSONObject();
        body.put("schema_version", 1);
        body.put("device_id", config.deviceId());
        body.put("idempotency_key", idempotencyKey);
        body.put("operation", operation);
        body.put("arguments", arguments);
        body.put("issued_at", issued);
        body.put("expires_at", expires);
        return request("POST", endpoint("/v1/submit"), body.toString(),
                currentCoreHeaders(missionId, idempotencyKey));
    }

    /** Read a durable receipt from the installed Core without executing it. */
    public Result statusFromCurrentCore(String jobId, String missionId) throws Exception {
        ensureAuthorized();
        if (jobId == null || jobId.trim().isEmpty()) {
            throw new IllegalArgumentException("job_id required");
        }
        JSONObject body = new JSONObject();
        body.put("job_id", jobId);
        return request("POST", endpoint("/v1/status"), body.toString(),
                currentCoreHeaders(missionId, jobId));
    }

    private void ensureAuthorized() throws GeneralSecurityException {
        if (!config.grantValid(System.currentTimeMillis())) {
            throw new SecurityException("PCRC grant expired or revoked");
        }
        config.readSecret();
    }

    private String endpoint(String suffix) throws IOException {
        String base = config.endpoint();
        if (base == null || !base.startsWith("https://")) {
            throw new SecurityException("HTTPS PCRC endpoint required");
        }
        if (base.endsWith("/")) return base.substring(0, base.length() - 1) + suffix;
        return base + suffix;
    }

    private String[] requestHeaders(String missionId, String requestId, long expires) {
        return new String[] {
                "X-PCRC-Device", config.deviceId(),
                "X-PCRC-Mission", missionId,
                "X-PCRC-Request", requestId,
                "X-PCRC-Grant-Expires", Long.toString(expires),
                "Authorization", "Bearer " + safeSecret()
        };
    }

    private String[] signedHeaders(String missionId, String requestId, long expires,
                                   long created, String nonce, String signature) {
        return new String[] {
                "X-PCRC-Device", config.deviceId(),
                "X-PCRC-Mission", missionId,
                "X-PCRC-Request", requestId,
                "X-PCRC-Grant-Expires", Long.toString(expires),
                "Authorization", "Bearer " + safeSecret(),
                "X-PCRC-Created", Long.toString(created),
                "X-PCRC-Nonce", nonce,
                "X-PCRC-Signature", signature
        };
    }

    private String[] currentCoreHeaders(String missionId, String requestId) {
        return new String[] {
                "Authorization", "Bearer " + safeSecret(),
                "X-PCRC-Client", "1",
                "X-PCRC-Device-ID", config.deviceId(),
                "X-PCRC-Device-Type", "mobile",
                "X-PCRC-Mission", missionId,
                "X-PCRC-Request", requestId
        };
    }

    private String safeSecret() {
        try {
            return config.readSecretText();
        } catch (GeneralSecurityException failure) {
            throw new SecurityException("pairing secret unavailable", failure);
        }
    }

    private Result request(String method, String urlText, String body, String[] headers)
            throws IOException {
        URL url = new URL(urlText);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new SecurityException("cleartext transport rejected");
        }
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestMethod(method);
        connection.setUseCaches(false);
        connection.setDoInput(true);
        if (headers != null) {
            for (int i = 0; i + 1 < headers.length; i += 2) {
                connection.setRequestProperty(headers[i], headers[i + 1]);
            }
        }
        if (body != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            connection.getOutputStream().write(bytes);
        }
        int code = connection.getResponseCode();
        InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
        String response = stream == null ? "" : readLimited(stream);
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED
                || code == HttpURLConnection.HTTP_FORBIDDEN) {
            config.revoke();
        }
        connection.disconnect();
        return new Result(code, response);
    }

    private String readLimited(InputStream stream) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BODY_BYTES) throw new IOException("PCRC response too large");
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }

    private String sign(String canonical) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(config.readSecret(), "HmacSHA256"));
        return Base64.encodeToString(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)),
                Base64.NO_WRAP);
    }

    private static String canonical(String device, String mission, String request,
                                    String operation, String effect, String payload,
                                    long created, long expires, String nonce) {
        return device + "|" + mission + "|" + request + "|" + operation + "|"
                + effect + "|" + payload + "|" + created + "|" + expires + "|" + nonce;
    }

    private static String enc(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    public static final class Result {
        public final int code;
        public final String body;

        public Result(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }

        public boolean ok() { return code >= 200 && code < 300; }
        public boolean retryable() { return code == 0 || code == 408 || code == 425
                || code == 429 || code >= 500; }
    }
}
