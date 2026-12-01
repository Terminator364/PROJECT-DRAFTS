package org.pcrc.mobile;

import android.app.ActivityManager;
import android.content.Context;
import android.os.BatteryManager;
import android.os.Build;
import android.os.StatFs;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import android.util.Base64;

/**
 * Allowlisted Android-side operations. Arbitrary shell/root execution is not
 * exposed; each operation is bounded to the permissions Android grants.
 */
public final class PcrcWorkflow {
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;
    private final Context context;

    public PcrcWorkflow(Context context) {
        this.context = context.getApplicationContext();
    }

    public JSONObject execute(String operation, JSONObject payload) throws Exception {
        if ("device.status".equals(operation)) return deviceStatus();
        if ("file.read".equals(operation)) return fileRead(payload);
        if ("file.write".equals(operation)) return fileWrite(payload);
        if ("ui.observe".equals(operation)) return PcrcAccessibilityService.observe();
        if ("ui.click_text".equals(operation)) return PcrcAccessibilityService.clickText(
                payload.optString("target_package", ""),
                payload.optString("target_text", ""));
        if ("ui.write_text".equals(operation)) return PcrcAccessibilityService.writeText(
                payload.optString("target_package", ""),
                payload.optString("target_text", ""),
                payload.optString("text", ""));
        throw new SecurityException("operation not allowlisted: " + operation);
    }

    private JSONObject deviceStatus() throws Exception {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        BatteryManager battery = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        int batteryPct = battery == null ? -1 : battery.getIntProperty(
                BatteryManager.BATTERY_PROPERTY_CAPACITY);
        StatFs storage = new StatFs(context.getFilesDir().getAbsolutePath());
        JSONObject out = new JSONObject();
        out.put("device_id", new PcrcConfig(context).deviceId());
        out.put("manufacturer", Build.MANUFACTURER);
        out.put("model", Build.MODEL);
        out.put("sdk_int", Build.VERSION.SDK_INT);
        out.put("available_memory_bytes", memory.availMem);
        out.put("low_memory", memory.lowMemory);
        out.put("battery_percent", batteryPct);
        out.put("app_storage_free_bytes", storage.getAvailableBytes());
        out.put("verified", true);
        return out;
    }

    private JSONObject fileRead(JSONObject payload) throws Exception {
        File file = safeFile(payload.optString("path", ""));
        long length = file.length();
        if (!file.isFile() || length > MAX_FILE_BYTES) {
            throw new SecurityException("file is missing or exceeds mobile limit");
        }
        byte[] bytes = readAll(file, (int) length);
        JSONObject out = new JSONObject();
        out.put("path", relative(file));
        out.put("content_base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
        out.put("sha256", sha256(bytes));
        out.put("bytes", bytes.length);
        out.put("verified", true);
        return out;
    }

    private JSONObject fileWrite(JSONObject payload) throws Exception {
        File file = safeFile(payload.optString("path", ""));
        String text = payload.optString("text", null);
        byte[] bytes;
        if (text != null) {
            bytes = text.getBytes(StandardCharsets.UTF_8);
        } else {
            String encoded = payload.optString("content_base64", "");
            bytes = Base64.decode(encoded, Base64.DEFAULT);
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new SecurityException("mobile file write exceeds limit");
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("cannot create app-private directory");
        }
        File temp = new File(file.getPath() + ".pcrc.tmp");
        try (FileOutputStream stream = new FileOutputStream(temp)) {
            stream.write(bytes);
            stream.flush();
            stream.getFD().sync();
        }
        if (!temp.renameTo(file)) {
            throw new IllegalStateException("atomic file replacement failed");
        }
        byte[] readback = readAll(file, bytes.length);
        String expected = sha256(bytes);
        String actual = sha256(readback);
        if (!expected.equals(actual)) throw new IllegalStateException("file readback mismatch");
        JSONObject out = new JSONObject();
        out.put("path", relative(file));
        out.put("sha256", actual);
        out.put("bytes", readback.length);
        out.put("verified", true);
        return out;
    }

    private File safeFile(String relative) throws Exception {
        if (relative == null || relative.isEmpty() || relative.contains("\\")
                || relative.startsWith("/") || relative.contains(":")
                || relative.contains("..")) {
            throw new SecurityException("path must be relative to app-private storage");
        }
        File root = context.getFilesDir().getCanonicalFile();
        File file = new File(root, relative).getCanonicalFile();
        String rootPath = root.getPath();
        if (!file.getPath().startsWith(rootPath + File.separator)) {
            throw new SecurityException("path escapes app-private storage");
        }
        return file;
    }

    private String relative(File file) {
        String root = context.getFilesDir().getAbsolutePath();
        String path = file.getAbsolutePath();
        return path.startsWith(root) ? path.substring(root.length()).replace(File.separatorChar, '/') : path;
    }

    private static byte[] readAll(File file, int expected) throws Exception {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(32, expected))) {
            byte[] buffer = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_FILE_BYTES) throw new SecurityException("file too large");
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (byte b : digest) out.append(String.format(Locale.US, "%02x", b));
        return out.toString();
    }
}
