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
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuideAccessibilityService extends AccessibilityService {

    public static volatile boolean isServiceConnected = false;
    public static volatile boolean guideOverlayEnabled = true;
    public static volatile boolean orderSpyEnabled = false;
    public static volatile String selectedBrandKey = PhoneBrandGuide.detectBrandKey();

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b(\\d{6})\\b");
    private static final Pattern IP_PORT_PATTERN = Pattern.compile("\\b(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{2,5})\\b");
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?:₹|Rs\\.?)[\\s]*(\\d+)", Pattern.CASE_INSENSITIVE);

    private WindowManager windowManager;
    private LinearLayout overlayView;
    private TextView overlayLabel;
    private Handler mainHandler;

    private final AtomicBoolean isPairingBusy = new AtomicBoolean(false);
    private final AtomicBoolean isConnectingBusy = new AtomicBoolean(false);

    private String lastTriedCode = "";
    private long lastPairAttemptMs = 0;
    private volatile int lastPairingPort = -1;

    private String lastConnectTarget = "";
    private long lastConnectAttemptMs = 0;
    private long lastScanMs = 0;
    private long lastSpyLogMs = 0;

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
        if (now - lastScanMs < 180) return;
        lastScanMs = now;

        String myPkg = getPackageName().toLowerCase(Locale.ROOT);
        List<AccessibilityNodeInfo> roots = new ArrayList<AccessibilityNodeInfo>();

        AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
        if (activeRoot != null) {
            String pkg = activeRoot.getPackageName() != null ? activeRoot.getPackageName().toString().toLowerCase(Locale.ROOT) : "";
            if (!pkg.equals(myPkg)) {
                roots.add(activeRoot);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                List<AccessibilityWindowInfo> windows = getWindows();
                if (windows != null) {
                    for (int w = 0; w < windows.size(); w++) {
                        AccessibilityWindowInfo win = windows.get(w);
                        if (win != null) {
                            AccessibilityNodeInfo r = win.getRoot();
                            if (r != null) {
                                String pkg = r.getPackageName() != null ? r.getPackageName().toString().toLowerCase(Locale.ROOT) : "";
                                if (!pkg.equals(myPkg) && !roots.contains(r)) {
                                    roots.add(r);
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        if (roots.isEmpty()) {
            removeOverlaySafe();
            return;
        }

        boolean inSettings = false;
        List<NodeInfoItem> visibleSettingsItems = new ArrayList<NodeInfoItem>();

        for (int i = 0; i < roots.size(); i++) {
            AccessibilityNodeInfo r = roots.get(i);
            String pkg = r.getPackageName() != null ? r.getPackageName().toString().toLowerCase(Locale.ROOT) : "";

            // Order Spy Mode (Ola / Uber / Porter / Rapido / Red Taxi)
            if (orderSpyEnabled && !pkg.contains("settings") && !pkg.contains("systemui")) {
                if (now - lastSpyLogMs > 1500) {
                    List<NodeInfoItem> appItems = new ArrayList<NodeInfoItem>();
                    collectVisibleNodes(r, appItems);
                    if (trySpyOrderScreen(pkg, appItems)) {
                        lastSpyLogMs = now;
                    }
                }
            }

            boolean isSystemOrSettings = pkg.contains("settings")
                    || pkg.contains("vivo")
                    || pkg.contains("iqoo")
                    || pkg.contains("miui")
                    || pkg.contains("coloros")
                    || pkg.contains("oplus")
                    || pkg.contains("samsung")
                    || pkg.equals("android");

            if (!isSystemOrSettings) continue;

            List<NodeInfoItem> allItems = new ArrayList<NodeInfoItem>();
            collectAllTextNodes(r, allItems);
            if (tryAutoReadPairingDialog(allItems)) {
                return;
            }

            if (pkg.contains("settings") || pkg.contains("miui.securitycenter")) {
                inSettings = true;
                collectVisibleNodes(r, visibleSettingsItems);
                tryAutoDirectConnectFromScreen(allItems);
            }
        }

        if (!inSettings || !guideOverlayEnabled) {
            removeOverlaySafe();
            return;
        }

        HighlightTarget target = findBestHighlightTarget(visibleSettingsItems);
        if (target != null) {
            showHighlightBox(target.bounds, target.hintText);
        } else {
            removeOverlaySafe();
        }
    }

    private boolean trySpyOrderScreen(String pkg, List<NodeInfoItem> items) {
        String foundBtnText = null;
        Rect foundBtnBounds = null;
        String foundPrice = null;

        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String t = item.text.trim();
            String low = t.toLowerCase(Locale.ROOT);

            if (foundPrice == null) {
                Matcher pm = PRICE_PATTERN.matcher(t);
                if (pm.find()) {
                    foundPrice = pm.group(0);
                }
            }

            if (foundBtnText == null) {
                if (low.equals("accept")
                        || low.equals("match")
                        || low.contains("accept order")
                        || low.contains("accept ride")
                        || low.contains("tap to accept")
                        || low.equals("ஏற்றுக்கொள்")) {
                    if (item.bounds.width() > 15 && item.bounds.height() > 15) {
                        foundBtnText = t;
                        foundBtnBounds = item.bounds;
                    }
                }
            }
        }

        if (foundBtnText != null && foundBtnBounds != null) {
            AdbManager.log("🔍 SPY [" + pkg + "] Button='" + foundBtnText
                    + "' at (" + foundBtnBounds.centerX() + "," + foundBtnBounds.centerY() + ")"
                    + (foundPrice != null ? (" | Fare=" + foundPrice) : ""));
            return true;
        }
        return false;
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

        if (!isPairDialog || foundCode == null || foundIp == null || foundPort <= 0) {
            return false;
        }

        long now = System.currentTimeMillis();
        if (foundCode.equals(lastTriedCode) && (now - lastPairAttemptMs < 30000)) {
            return true;
        }
        if (!isPairingBusy.compareAndSet(false, true)) {
            return true;
        }

        lastTriedCode = foundCode;
        lastPairAttemptMs = now;
        lastPairingPort = foundPort;
        removeOverlaySafe();

        final String finalIp = foundIp;
        final int finalPort = foundPort;
        final String finalCode = foundCode;

        AdbManager.log("🔍 Pairing Code: " + finalCode + " at " + finalIp + ":" + finalPort);
        showToast("⚡ Code " + finalCode + " எடுத்தாச்சு! Pairing...");

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AdbManager adb = AdbManager.getInstance(GuideAccessibilityService.this);
                    boolean paired = adb.pairDirect(finalIp, finalPort, finalCode);
                    if (paired) {
                        PairingReceiver.cancelNotification(GuideAccessibilityService.this);
                        showToast("✅ Paired! Connecting...");
                        Thread.sleep(700);
                        boolean connected = adb.connectAutoTls();
                        if (connected) {
                            showToast("✅ Wireless ADB CONNECTED! ஆப்புக்கு வாருங்கள்!");
                        }
                    } else {
                        showToast("❌ Pair ஆகல! மீண்டும் முயற்சிக்கவும்.");
                    }
                } catch (final Exception e) {
                    AdbManager.log("❌ Pair Error: " + e.getMessage());
                    showToast("❌ Error: " + e.getMessage());
                } finally {
                    isPairingBusy.set(false);
                }
            }
        }).start();

        return true;
    }

    private void tryAutoDirectConnectFromScreen(List<NodeInfoItem> items) {
        if (isPairingBusy.get() || isConnectingBusy.get()) return;

        try {
            if (AdbManager.getInstance(this).isConnected()) return;
        } catch (Exception ignored) {}

        StringBuilder sb = new StringBuilder();
        String connectIp = null;
        int connectPort = -1;

        for (int i = 0; i < items.size(); i++) {
            String t = items.get(i).text;
            sb.append(t.toLowerCase(Locale.ROOT)).append(" ");
            Matcher ipM = IP_PORT_PATTERN.matcher(t);
            if (ipM.find()) {
                try {
                    int p = Integer.parseInt(ipM.group(2));
                    if (p > 0 && p != lastPairingPort) {
                        connectIp = ipM.group(1);
                        connectPort = p;
                    }
                } catch (Exception ignored) {}
            }
        }

        String screenLow = sb.toString();
        if (!screenLow.contains("wireless debugging") || !screenLow.contains("ip address")) {
            return;
        }

        boolean pairedKnown = AdbManager.isPairedOnce(this) || screenLow.contains("nurawirelesstest");
        if (!pairedKnown) return;

        if (connectIp != null && connectPort > 0) {
            final String targetKey = connectIp + ":" + connectPort;
            long now = System.currentTimeMillis();
            if (targetKey.equals(lastConnectTarget) && (now - lastConnectAttemptMs < 5000)) {
                return;
            }
            if (!isConnectingBusy.compareAndSet(false, true)) {
                return;
            }
            lastConnectTarget = targetKey;
            lastConnectAttemptMs = now;

            final String fIp = connectIp;
            final int fPort = connectPort;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(GuideAccessibilityService.this);
                        if (!adb.isConnected()) {
                            boolean ok = adb.connectDirect(fIp, fPort);
                            if (ok) {
                                showToast("✅ Connected (" + fIp + ":" + fPort + ")! ஆப்புக்கு வாருங்கள்!");
                            }
                        }
                    } catch (Exception e) {
                        AdbManager.log("Direct Connect Error: " + e.getMessage());
                    } finally {
                        isConnectingBusy.set(false);
                    }
                }
            }).start();
        }
    }

    private HighlightTarget findBestHighlightTarget(List<NodeInfoItem> items) {
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            full.append(items.get(i).text.toLowerCase(Locale.ROOT)).append(" ");
        }
        String screenTxt = full.toString();
        String brand = selectedBrandKey;

        // 1. Pair device with pairing code
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("pair device with pairing code") || low.contains("pair using pairing code")) {
                return new HighlightTarget(item.bounds, "👆 இதைத் தொடுங்க (Code வரும்)");
            }
        }
        // 2. Wireless debugging
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.equals("wireless debugging") || low.contains("wireless debugging")) {
                return new HighlightTarget(item.bounds, "👆 Wireless Debugging ON பண்ணி உள்ளே போங்க");
            }
        }
        // 3. Brand-specific Developer Options unlock items
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (PhoneBrandGuide.BRAND_XIAOMI.equals(brand) && (low.contains("miui version") || low.contains("os version"))) {
                return new HighlightTarget(item.bounds, "👆 7 முறை தொடுங்க (Developer Options)");
            }
            if (PhoneBrandGuide.BRAND_OPPO.equals(brand) && (low.equals("version") || low.equals("about device"))) {
                return new HighlightTarget(item.bounds, "👆 உள்ளே போய் Build Number 7 முறை தொடுங்க");
            }
            if (low.equals("build number")) {
                return new HighlightTarget(item.bounds, "👆 இதை 7 முறை தொடுங்க (Developer Options)");
            }
            if (low.equals("software information")) {
                return new HighlightTarget(item.bounds, "👆 உள்ளே போய் Build Number 7 முறை தொடுங்க");
            }
        }
        // 4. Brand-specific Security toggles inside Developer Options
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("usb debugging (security") || low.contains("disable permission monitoring")) {
                return new HighlightTarget(item.bounds, "👆 Touch-க்காக இதை ON பண்ணுங்க");
            }
        }
        // 5. Developer options / Additional settings / System management menus
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.equals("developer options")) {
                return new HighlightTarget(item.bounds, "👆 Developer Options உள்ளே போங்க");
            }
            if (PhoneBrandGuide.BRAND_VIVO.equals(brand) && low.equals("system management")) {
                return new HighlightTarget(item.bounds, "👆 இதற்குள் Developer Options இருக்கு");
            }
            if (PhoneBrandGuide.BRAND_XIAOMI.equals(brand) && low.equals("additional settings")) {
                return new HighlightTarget(item.bounds, "👆 இதற்குள் Developer Options இருக்கு");
            }
        }
        // 6. Scroll guidance inside Developer options
        if (screenTxt.contains("usb debugging") || screenTxt.contains("stay awake") || screenTxt.contains("oem unlocking") || screenTxt.contains("take bug report")) {
            Rect topBanner = new Rect(60, 140, 880, 230);
            return new HighlightTarget(topBanner, "⬇️ கீழே Scroll பண்ணி 'Wireless debugging' தேடுங்க!");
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
                        overlayLabel.setBackgroundColor(Color.parseColor("#DD065F46"));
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
                            Math.max(bounds.width() + 24, 340),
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

    private void collectAllTextNodes(AccessibilityNodeInfo node, List<NodeInfoItem> out) {
        if (node == null) return;
        try {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (node.getText() != null && node.getText().length() > 0) {
                out.add(new NodeInfoItem(node.getText().toString(), r));
            }
            if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
                out.add(new NodeInfoItem(node.getContentDescription().toString(), r));
            }
        } catch (Exception ignored) {}

        for (int i = 0; i < node.getChildCount(); i++) {
            collectAllTextNodes(node.getChild(i), out);
        }
    }

    private void collectVisibleNodes(AccessibilityNodeInfo node, List<NodeInfoItem> out) {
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
            collectVisibleNodes(node.getChild(i), out);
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
