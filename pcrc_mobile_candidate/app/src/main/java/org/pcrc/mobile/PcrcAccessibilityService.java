package org.pcrc.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Optional Android-approved UI bridge. The owner must enable this service in
 * Android Settings; it never bypasses the system permission gate.
 */
public final class PcrcAccessibilityService extends AccessibilityService {
    private static volatile PcrcAccessibilityService instance;
    private volatile String lastPackage = "";
    private volatile String lastClass = "";

    @Override public void onServiceConnected() {
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 100;
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        setServiceInfo(info);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        CharSequence pkg = event.getPackageName();
        CharSequence cls = event.getClassName();
        lastPackage = pkg == null ? "" : pkg.toString();
        lastClass = cls == null ? "" : cls.toString();
    }

    @Override public void onInterrupt() {
        // Android may interrupt the service; durable PCRC jobs remain queued.
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public static JSONObject status() throws Exception {
        PcrcAccessibilityService service = instance;
        JSONObject out = new JSONObject();
        out.put("enabled", service != null);
        out.put("last_package", service == null ? "" : service.lastPackage);
        out.put("last_class", service == null ? "" : service.lastClass);
        out.put("verified", service != null);
        return out;
    }

    public static JSONObject observe() throws Exception {
        PcrcAccessibilityService service = requireService();
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        JSONObject out = status();
        JSONArray nodes = new JSONArray();
        if (root == null) {
            out.put("nodes", nodes);
            out.put("verified", false);
            out.put("reason", "no active window or device is locked");
            return out;
        }
        collect(root, nodes, 0, 128);
        out.put("nodes", nodes);
        out.put("root_package", value(root.getPackageName()));
        out.put("root_class", value(root.getClassName()));
        out.put("verified", true);
        root.recycle();
        return out;
    }

    public static JSONObject clickText(String targetPackage, String targetText) throws Exception {
        if (targetPackage == null || targetPackage.trim().isEmpty()) {
            throw new SecurityException("target_package is required");
        }
        if (targetText == null || targetText.trim().isEmpty()) {
            throw new SecurityException("target_text is required");
        }
        PcrcAccessibilityService service = requireService();
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return unavailable("no active window or device is locked");
        if (!targetPackage.equals(value(root.getPackageName()))) {
            root.recycle();
            return unavailable("target package is not foreground");
        }
        AccessibilityNodeInfo node = findText(root, targetText.trim(), 0);
        if (node == null) {
            root.recycle();
            return unavailable("target text not found");
        }
        boolean clicked = false;
        AccessibilityNodeInfo clickable = node;
        for (int i = 0; i < 5 && clickable != null; i++) {
            if (clickable.isClickable() && clickable.isEnabled()) {
                clicked = clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                break;
            }
            clickable = clickable.getParent();
        }
        JSONObject out = new JSONObject();
        out.put("operation", "ui.click_text");
        out.put("target_package", targetPackage);
        out.put("target_text", targetText);
        out.put("event_sent", clicked);
        out.put("effect_confirmed", false);
        out.put("verification_required", "observe the target window or result state");
        node.recycle();
        root.recycle();
        return out;
    }

    public static JSONObject writeText(String targetPackage, String targetText, String text)
            throws Exception {
        if (targetPackage == null || targetPackage.trim().isEmpty()) {
            throw new SecurityException("target_package is required");
        }
        if (targetText == null || targetText.trim().isEmpty()) {
            throw new SecurityException("target_text is required");
        }
        if (text == null) throw new SecurityException("text is required");
        PcrcAccessibilityService service = requireService();
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return unavailable("no active window or device is locked");
        if (!targetPackage.equals(value(root.getPackageName()))) {
            root.recycle();
            return unavailable("target package is not foreground");
        }
        AccessibilityNodeInfo node = findText(root, targetText.trim(), 0);
        if (node == null) {
            root.recycle();
            return unavailable("target text not found");
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean accepted = node.isEnabled()
                && node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        String observed = value(node.getText());
        JSONObject out = new JSONObject();
        out.put("operation", "ui.write_text");
        out.put("target_package", targetPackage);
        out.put("target_text", targetText);
        out.put("event_sent", accepted);
        out.put("observed_text", observed);
        out.put("effect_confirmed", accepted && text.equals(observed));
        node.recycle();
        root.recycle();
        return out;
    }

    private static PcrcAccessibilityService requireService() {
        PcrcAccessibilityService service = instance;
        if (service == null) {
            throw new SecurityException(
                    "Android Accessibility permission is not enabled by the owner");
        }
        return service;
    }

    private static JSONObject unavailable(String reason) throws Exception {
        JSONObject out = new JSONObject();
        out.put("verified", false);
        out.put("effect_confirmed", false);
        out.put("reason", reason);
        return out;
    }

    private static void collect(AccessibilityNodeInfo node, JSONArray nodes,
                                int depth, int remaining) throws Exception {
        if (node == null || nodes.length() >= remaining || depth > 24) return;
        JSONObject item = new JSONObject();
        item.put("text", value(node.getText()));
        item.put("content_description", value(node.getContentDescription()));
        item.put("class", value(node.getClassName()));
        item.put("view_id", value(node.getViewIdResourceName()));
        item.put("clickable", node.isClickable());
        item.put("editable", node.isEditable());
        item.put("enabled", node.isEnabled());
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        item.put("left", bounds.left);
        item.put("top", bounds.top);
        item.put("right", bounds.right);
        item.put("bottom", bounds.bottom);
        nodes.put(item);
        for (int i = 0; i < node.getChildCount() && nodes.length() < remaining; i++) {
            collect(node.getChild(i), nodes, depth + 1, remaining);
        }
    }

    private static AccessibilityNodeInfo findText(AccessibilityNodeInfo node,
                                                  String target, int depth) {
        if (node == null || depth > 24) return null;
        String text = value(node.getText());
        String description = value(node.getContentDescription());
        if (target.equals(text) || target.equals(description)) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findText(node.getChild(i), target, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    private static String value(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }
}
