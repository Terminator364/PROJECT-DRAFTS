package org.pcrc.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Durable pairing and authorization state. Secrets are encrypted with an
 * Android Keystore AES key; the app never stores credentials in source or logs.
 */
public final class PcrcConfig {
    private static final String PREFS = "pcrc_mobile_config";
    private static final String KEY_ALIAS = "pcrc-mobile-config-aes-v1";
    private static final String K_ENDPOINT = "endpoint";
    private static final String K_GRANT = "grant_id";
    private static final String K_EXPIRES = "grant_expires_ms";
    private static final String K_REVOKED = "revoked";
    private static final String K_DEVICE = "device_id";
    private static final String K_SECRET_IV = "secret_iv";
    private static final String K_SECRET_CT = "secret_ct";
    private static final Pattern DEVICE_ID = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    private final SharedPreferences prefs;

    public PcrcConfig(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String endpoint() { return prefs.getString(K_ENDPOINT, ""); }
    public String grantId() { return prefs.getString(K_GRANT, ""); }
    public String deviceId() {
        String id = prefs.getString(K_DEVICE, null);
        if (id == null || !DEVICE_ID.matcher(id).matches()) {
            id = "android-" + UUID.randomUUID();
            prefs.edit().putString(K_DEVICE, id).commit();
        }
        return id;
    }

    public long grantExpiresAtMs() { return prefs.getLong(K_EXPIRES, 0L); }
    public boolean revoked() { return prefs.getBoolean(K_REVOKED, false); }

    public boolean grantValid(long nowMs) {
        String endpoint = endpoint();
        return endpoint.startsWith("https://")
                && !revoked()
                && grantExpiresAtMs() > nowMs;
    }

    public boolean isPaired() {
        return grantValid(System.currentTimeMillis()) && prefs.contains(K_SECRET_CT);
    }

    /** Backward-compatible pairing API; keeps the already assigned device id. */
    public synchronized void pair(String endpoint, String grantId, long validitySeconds, String secret)
            throws GeneralSecurityException {
        pair(endpoint, grantId, validitySeconds, secret, deviceId());
    }

    /**
     * Pair with an explicitly provisioned device id. The server may require
     * this id to match its per-device bearer/authorization descriptor.
     */
    public synchronized void pair(String endpoint, String grantId, long validitySeconds,
                                  String secret, String requestedDeviceId)
            throws GeneralSecurityException {
        if (endpoint == null || !endpoint.trim().startsWith("https://")) {
            throw new IllegalArgumentException("PCRC endpoint must use HTTPS");
        }
        if (grantId == null || grantId.trim().isEmpty()) {
            throw new IllegalArgumentException("grant_id required");
        }
        if (secret == null || secret.length() < 16) {
            throw new IllegalArgumentException("pairing secret too short");
        }
        String normalizedDevice = requestedDeviceId == null ? "" : requestedDeviceId.trim();
        if (!DEVICE_ID.matcher(normalizedDevice).matches()) {
            throw new IllegalArgumentException("invalid device id");
        }
        long bounded = Math.max(1L, Math.min(10000L, validitySeconds));
        byte[] plain = secret.getBytes(StandardCharsets.UTF_8);
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getKey(), new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(plain);
        prefs.edit()
                .putString(K_ENDPOINT, endpoint.trim())
                .putString(K_GRANT, grantId.trim())
                .putString(K_DEVICE, normalizedDevice)
                .putLong(K_EXPIRES, System.currentTimeMillis() + bounded * 1000L)
                .putBoolean(K_REVOKED, false)
                .putString(K_SECRET_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(K_SECRET_CT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .apply();
    }

    public synchronized byte[] readSecret() throws GeneralSecurityException {
        String ivText = prefs.getString(K_SECRET_IV, null);
        String ctText = prefs.getString(K_SECRET_CT, null);
        if (ivText == null || ctText == null) {
            throw new GeneralSecurityException("pairing secret unavailable");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getKey(), new GCMParameterSpec(
                128, Base64.decode(ivText, Base64.NO_WRAP)));
        return cipher.doFinal(Base64.decode(ctText, Base64.NO_WRAP));
    }

    public synchronized String readSecretText() throws GeneralSecurityException {
        return new String(readSecret(), StandardCharsets.UTF_8);
    }

    public synchronized void revoke() {
        prefs.edit().putBoolean(K_REVOKED, true).apply();
    }

    public synchronized void clearPairing() {
        prefs.edit().remove(K_ENDPOINT).remove(K_GRANT).remove(K_EXPIRES)
                .remove(K_SECRET_IV).remove(K_SECRET_CT).putBoolean(K_REVOKED, true).apply();
    }

    private SecretKey getKey() throws GeneralSecurityException {
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (!store.containsAlias(KEY_ALIAS)) {
                KeyGenerator generator = KeyGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
                generator.init(new KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build());
                generator.generateKey();
            }
            return ((SecretKey) store.getKey(KEY_ALIAS, null));
        } catch (Exception keystoreFailure) {
            throw new GeneralSecurityException("Android Keystore unavailable", keystoreFailure);
        }
    }
}
