package com.nura.wirelesstest;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuideAccessibilityService extends AccessibilityService {

    public static volatile boolean isServiceConnected = false;
    public static volatile boolean guideOverlayEnabled = true;

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b(\\d{6})\\b");
    private static final Pattern IP_PORT_PATTERN = Pattern.compile("\\b(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{2,5})\\b");

    private WindowManager windowManager;
    private LinearLayout overlayView;
    private TextView overlayLabel;
    private Handler mainHandler;

    private String lastTriedPairKey = "";
    private long lastPairAttemptMs = 0;
    private long lastScanMs = 0;

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        isServiceConnected = true;
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mainHandler = new Handler(Looper.getMainLooper());
        AdbManager.log("✅ Guide Accessibility Connected");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        isServiceConnected = false;
        removeOverlaySafe();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        isServiceConnected = false;
        removeOverlaySafe();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        removeOverlaySafe();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!isServiceConnected) return;

        long now = System.currentTimeMillis();
        if (now - lastScanMs < 150) return;
        lastScanMs = now;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        String pkg = root.getPackageName() != null ? root.getPackageName().toString() : "";
        boolean isSettingsApp = pkg.contains("settings") || pkg.contains("miui.securitycenter");

        if (!isSettingsApp) {
            removeOverlaySafe();
            return;
        }

        List<NodeInfoItem> items = new ArrayList<NodeInfoItem>();
        collectNodes(root, items);

        // 1. முதலில் 6-நம்பர் Pairing Code Dialog வந்துள்ளதா எனப் பார்த்தல்
        if (tryAutoReadPairingDialog(items)) {
            return;
        }

        // 2. Settings-ல் எந்த விருப்பத்தைத் தொட வேண்டும் எனப் பச்சை பாக்ஸ் காட்டுதல்
        if (guideOverlayEnabled) {
            HighlightTarget target = findBestHighlightTarget(items);
            if (target != null) {
                showHighlightBox(target.bounds, target.hintText);
            } else {
                removeOverlaySafe();
            }
        } else {
            removeOverlaySafe();
        }
    }

    private boolean tryAutoReadPairingDialog(List<NodeInfoItem> items) {
        StringBuilder allText = new StringBuilder();
        String foundIp = null;
        int foundPort = -1;
        String foundCode = null;

        for (int i = 0; i < items.size(); i++) {
            String t = items.get(i).text;
            allText.append(t).append("\n");

            if (foundIp == null) {
                Matcher ipM = IP_PORT_PATTERN.matcher(t);
                if (ipM.find()) {
                    foundIp = ipM.group(1);
                    try {
                        foundPort = Integer.parseInt(ipM.group(2));
                    } catch (Exception ignored) {}
                }
            }
            if (foundCode == null) {
                Matcher codeM = CODE_PATTERN.matcher(t.trim());
                if (codeM.find()) {
                    foundCode = codeM.group(1);
                }
            }
        }

        String lowerAll = allText.toString().toLowerCase(Locale.ROOT);
        boolean isPairDialog = lowerAll.contains("pairing code")
                || lowerAll.contains("pair with device")
                || lowerAll.contains("wi-fi pairing");

        if (isPairDialog && foundCode != null) {
            final String pairKey = foundCode + "@" + (foundIp != null ? foundIp + ":" + foundPort : "mdns");
            long now = System.currentTimeMillis();
            if (pairKey.equals(lastTriedPairKey) && (now - lastPairAttemptMs < 6000)) {
                return true;
            }
            lastTriedPairKey = pairKey;
            lastPairAttemptMs = now;

            removeOverlaySafe();

            final String finalIp = foundIp;
            final int finalPort = foundPort;
            final String finalCode = foundCode;

            AdbManager.log("🔍 Auto-detected Pairing Code: " + finalCode
                    + (finalIp != null ? (" (" + finalIp + ":" + finalPort + ")") : " (mDNS)"));
            showToast("⚡ Code " + finalCode + " கிடைச்சது! Auto-Pairing...");

            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(GuideAccessibilityService.this);
                        boolean paired = false;
                        if (finalIp != null && finalPort > 0) {
                            try {
                                paired = adb.pairDirect(finalIp, finalPort, finalCode);
                            } catch (Exception e) {
                                AdbManager.log("Direct pair retry via mDNS: " + e.getMessage());
                            }
                        }
                        if (!paired) {
                            paired = adb.discoverAndPair(finalCode);
                        }
                        if (paired) {
                            Thread.sleep(500);
                            boolean connected = adb.connectAutoTls();
                            if (connected) {
                                showToast("✅ Auto-Paired & Connected!");
                            } else {
                                showToast("✅ Paired! App-ல் CONNECT அழுத்துங்க.");
                            }
                        } else {
                            showToast("❌ Pair ஆகல! Code சரிபாருங்க.");
                        }
                    } catch (final Exception e) {
                        AdbManager.log("❌ Auto-Pair Error: " + e.getMessage());
                        showToast("❌ Pair Error: " + e.getMessage());
                    }
                }
            }).start();

            return true;
        }
        return false;
    }

    private HighlightTarget findBestHighlightTarget(List<NodeInfoItem> items) {
        // Priority 1: Pair device with pairing code
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("pair device with pairing code") || low.contains("pair using pairing code")) {
                return new HighlightTarget(item.bounds, "👆 இதைத் தொடுங்க (Code வரும்)");
            }
        }
        // Priority 2: Wireless debugging
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.equals("wireless debugging") || low.contains("wireless debugging")) {
                return new HighlightTarget(item.bounds, "👆 Wireless Debugging ON/திறக்கவும்");
            }
        }
        // Priority 3: Xiaomi USB debugging (Security settings) / Disable permission monitoring
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("usb debugging (security") || low.contains("disable permission monitoring")) {
                return new HighlightTarget(item.bounds, "👆 Touch-க்காக இதை ON பண்ணுங்க");
            }
        }
        // Priority 4: Developer options
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.equals("developer options")) {
                return new HighlightTarget(item.bounds, "👆 இதைத் திறக்கவும்");
            }
        }
        return null;
    }

    private void showHighlightBox(final Rect bounds, final String hintText) {
        if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (windowManager == null) return;

                    if (overlayView == null) {
                        overlayView = new LinearLayout(GuideAccessibilityService.this);
                        overlayView.setOrientation(LinearLayout.VERTICAL);

                        GradientDrawable border = new GradientDrawable();
                        border.setColor(Color.parseColor("#2210B981"));
                        border.setStroke(6, Color.parseColor("#10B981"));
                        border.setCornerRadius(18f);
                        overlayView.setBackground(border);
                        overlayView.setPadding(12, 8, 12, 8);

                        overlayLabel = new TextView(GuideAccessibilityService.this);
                        overlayLabel.setTextColor(Color.WHITE);
                        overlayLabel.setTextSize(12f);
                        overlayLabel.setBackgroundColor(Color.parseColor("#CC065F46"));
                        overlayLabel.setPadding(12, 4, 12, 4);
                        overlayView.addView(overlayLabel);
                    }

                    overlayLabel.setText(hintText);

                    int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE;

                    int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            Math.max(bounds.width() + 24, 320),
                            bounds.height() + 56,
                            type,
                            flags,
                            PixelFormat.TRANSLUCENT
                    );
                    lp.gravity = Gravity.TOP | Gravity.START;
                    lp.x = Math.max(0, bounds.left - 12);
                    lp.y = Math.max(0, bounds.top - 10);

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    }

                    if (overlayView.getParent() == null) {
                        windowManager.addView(overlayView, lp);
                    } else {
                        windowManager.updateViewLayout(overlayView, lp);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void removeOverlaySafe() {
        if (mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (overlayView != null && overlayView.getParent() != null && windowManager != null) {
                        windowManager.removeView(overlayView);
                    }
                } catch (Exception ignored) {}
            }
        });
    }

    private void collectNodes(AccessibilityNodeInfo node, List<NodeInfoItem> out) {
        if (node == null) return;
        try {
            if (node.isVisibleToUser()) {
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                if (node.getText() != null && node.getText().length() > 0) {
                    out.add(new NodeInfoItem(node.getText().toString(), r));
                }
                if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
                    out.add(new NodeInfoItem(node.getContentDescription().toString(), r));
                }
            }
        } catch (Exception ignored) {}

        for (int i = 0; i < node.getChildCount(); i++) {
            collectNodes(node.getChild(i), out);
        }
    }

    private void showToast(final String msg) {
        if (mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(GuideAccessibilityService.this, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static class NodeInfoItem {
        String text;
        Rect bounds;
        NodeInfoItem(String text, Rect bounds) {
            this.text = text;
            this.bounds = bounds;
        }
    }

    private static class HighlightTarget {
        Rect bounds;
        String hintText;
        HighlightTarget(Rect bounds, String hintText) {
            this.bounds = bounds;
            this.hintText = hintText;
        }
    }
}
