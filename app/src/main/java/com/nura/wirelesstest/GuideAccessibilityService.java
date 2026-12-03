package com.nura.wirelesstest;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuideAccessibilityService extends AccessibilityService {

    public static volatile boolean isServiceConnected = false;
    public static volatile boolean guideOverlayEnabled = true;
    public static volatile boolean scanModeEnabled = false;
    public static volatile boolean autoClickTestEnabled = false;
    public static volatile boolean autoSetupRobotActive = false;
    public static volatile long robotDeadlineMs = 0;
    public static volatile String selectedBrandKey = PhoneBrandGuide.detectBrandKey();

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b(\\d{6})\\b");
    private static final Pattern IP_PORT_PATTERN = Pattern.compile("\\b(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{2,5})\\b");
    private static final Pattern PRICE_PATTERN = Pattern.compile("(?:₹|Rs\\.?)[\\s]*(\\d+)", Pattern.CASE_INSENSITIVE);

    private WindowManager windowManager;
    private LinearLayout overlayView;
    private TextView overlayLabel;
    private LinearLayout scanPopupView;
    private TextView scanPopupText;
    private Handler mainHandler;

    private final AtomicBoolean isPairingBusy = new AtomicBoolean(false);
    private final AtomicBoolean isConnectingBusy = new AtomicBoolean(false);

    private String lastTriedCode = "";
    private long lastPairAttemptMs = 0;
    private volatile int lastPairingPort = -1;

    private String lastConnectTarget = "";
    private long lastConnectAttemptMs = 0;
    private long lastScanMs = 0;
    private long lastRobotStepMs = 0;
    private long lastBuildTapMs = 0;
    private long lastDevJumpMs = 0;
    private volatile boolean isOrderCountdownActive = false;

    private String lastOrderSignature = "";
    private long lastOrderCaptureMs = 0;
    private long lastClickAttemptMs = 0;

    private final Runnable hideScanPopupRunnable = new Runnable() {
        @Override
        public void run() {
            removeScanPopupSafe();
        }
    };

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        isServiceConnected = true;
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mainHandler = new Handler(Looper.getMainLooper());
    }

    @Override
    public boolean onUnbind(Intent intent) {
        isServiceConnected = false;
        autoSetupRobotActive = false;
        removeOverlaySafe();
        removeScanPopupSafe();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        isServiceConnected = false;
        autoSetupRobotActive = false;
        removeOverlaySafe();
        removeScanPopupSafe();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        removeOverlaySafe();
        removeScanPopupSafe();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!isServiceConnected) return;

        long now = System.currentTimeMillis();
        long minInterval = isOrderCountdownActive ? 35 : 130;
        if (now - lastScanMs < minInterval) return;
        lastScanMs = now;

        if (autoSetupRobotActive && now > robotDeadlineMs) {
            autoSetupRobotActive = false;
            removeOverlaySafe();
        }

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
            } catch (Throwable ignored) {}
        }

        if (roots.isEmpty()) {
            removeOverlaySafe();
            return;
        }

        boolean inSettings = false;
        List<NodeInfoItem> visibleSettingsItems = new ArrayList<NodeInfoItem>();
        AccessibilityNodeInfo settingsRoot = null;
        boolean lockScreenDetected = false;

        for (int i = 0; i < roots.size(); i++) {
            AccessibilityNodeInfo r = roots.get(i);
            String pkg = r.getPackageName() != null ? r.getPackageName().toString().toLowerCase(Locale.ROOT) : "";

            // 1. ஆர்டர் ஸ்கேனிங் & கிளிக் டெஸ்ட்
            if (scanModeEnabled && !pkg.isEmpty()
                    && !pkg.contains("settings")
                    && !pkg.contains("systemui")
                    && !pkg.contains("launcher")
                    && !pkg.contains("inputmethod")
                    && !pkg.contains("gboard")) {
                List<NodeInfoItem> appItems = new ArrayList<NodeInfoItem>();
                collectVisibleNodes(r, appItems);
                handleOrderScanAndClick(pkg, appItems, now);
            }

            // 2. Settings Auto-Pair & Robot
            boolean isSystemOrSettings = pkg.contains("settings")
                    || pkg.contains("vivo")
                    || pkg.contains("iqoo")
                    || pkg.contains("miui")
                    || pkg.contains("coloros")
                    || pkg.contains("oplus")
                    || pkg.contains("samsung")
                    || pkg.contains("biometric")
                    || pkg.equals("android");

            if (!isSystemOrSettings) continue;

            List<NodeInfoItem> allItems = new ArrayList<NodeInfoItem>();
            collectAllTextNodes(r, allItems);

            if (isLockOrPatternPrompt(r, allItems)) {
                lockScreenDetected = true;
            }

            if (PhoneBrandGuide.isDeveloperOptionsEnabled(this)) {
                if (tryAutoReadPairingDialog(allItems)) {
                    return;
                }
                if (pkg.contains("settings") || pkg.contains("miui.securitycenter")) {
                    tryAutoDirectConnectFromScreen(allItems);
                }
            }

            if (pkg.contains("settings") || pkg.contains("miui.securitycenter") || pkg.equals("android")) {
                inSettings = true;
                if (settingsRoot == null) settingsRoot = r;
                collectVisibleNodes(r, visibleSettingsItems);
            }
        }

        if (autoSetupRobotActive) {
            if (lockScreenDetected) {
                // Pattern / PIN / Password போடும் வரை ரோபோ முழுமையாகக் காத்திருக்கும்!
                robotDeadlineMs = Math.max(robotDeadlineMs, now + 45000L);
                lastRobotStepMs = now;
                showRobotStatusBanner("🔐 உங்கள் Pattern / PIN போடுங்கள் — போட்டதும் தானே தொடரும்!");
                return;
            }
            if (inSettings) {
                runAutoSetupRobot(settingsRoot, visibleSettingsItems, now);
                return;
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

    private boolean isLockOrPatternPrompt(AccessibilityNodeInfo root, List<NodeInfoItem> items) {
        if (hasLockViewId(root)) return true;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            sb.append(items.get(i).text.toLowerCase(Locale.ROOT)).append(" ");
        }
        String t = sb.toString();
        return t.contains("confirm your pattern")
                || t.contains("draw your pattern")
                || t.contains("draw pattern")
                || t.contains("enter your pin")
                || t.contains("confirm your pin")
                || t.contains("enter pin")
                || t.contains("confirm your password")
                || t.contains("enter your password")
                || t.contains("verify your identity")
                || t.contains("verify it's you")
                || t.contains("wrong pattern");
    }

    private boolean hasLockViewId(AccessibilityNodeInfo node) {
        if (node == null) return false;
        try {
            String vid = node.getViewIdResourceName();
            if (vid != null) {
                String low = vid.toLowerCase(Locale.ROOT);
                if (low.contains("lockpattern")
                        || low.contains("lock_pattern")
                        || low.contains("password_entry")
                        || low.contains("pinentry")
                        || low.contains("confirm_lock")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        for (int i = 0; i < node.getChildCount(); i++) {
            if (hasLockViewId(node.getChild(i))) return true;
        }
        return false;
    }

    // ==================== 1-CLICK AUTO-PAIR ROBOT ====================

    private void runAutoSetupRobot(AccessibilityNodeInfo root, List<NodeInfoItem> items, long now) {
        if (isPairingBusy.get() || isConnectingBusy.get()) {
            showRobotStatusBanner("🤖 Auto-Pairing & Connecting...");
            return;
        }
        if (now - lastRobotStepMs < 750) return;

        boolean devEnabled = PhoneBrandGuide.isDeveloperOptionsEnabled(this);

        StringBuilder fullSb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            fullSb.append(items.get(i).text.toLowerCase(Locale.ROOT)).append(" ");
        }
        String screenLow = fullSb.toString();

        // A. System Confirmation Popups ("Allow wireless debugging?", "Allow USB debugging?")
        if (screenLow.contains("allow wireless debugging") || screenLow.contains("allow usb debugging")
                || screenLow.contains("always allow on this network") || screenLow.contains("important warning")) {
            showRobotStatusBanner("🤖 Allow பொத்தானை அழுத்துகிறது...");
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                String low = it.text.toLowerCase(Locale.ROOT);
                if (low.contains("always allow") || low.contains("aware of the possible")) {
                    AccessibilityNodeInfo cb = findCheckableNear(it.node);
                    if (cb != null && !cb.isChecked()) {
                        performRobotClick(cb, it.bounds);
                        lastRobotStepMs = now;
                        return;
                    }
                }
            }
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                String low = it.text.trim().toLowerCase(Locale.ROOT);
                if (low.equals("allow") || low.equals("ok") || low.equals("accept")) {
                    if (performRobotClick(it.node, it.bounds)) {
                        lastRobotStepMs = now;
                        return;
                    }
                }
            }
        }

        // B. Inside "Wireless debugging" sub-screen
        if (screenLow.contains("pair device with pairing code") || screenLow.contains("pair using pairing code")) {
            showRobotStatusBanner("🤖 Pair Code திறக்கிறது...");
            AccessibilityNodeInfo topSwitch = findFirstSwitchInScreen(root);
            if (topSwitch != null && !topSwitch.isChecked()) {
                performRobotClick(topSwitch, null);
                lastRobotStepMs = now;
                return;
            }
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                String low = it.text.toLowerCase(Locale.ROOT);
                if (low.contains("pair device with pairing code") || low.contains("pair using pairing code")) {
                    if (performRobotClick(it.node, it.bounds)) {
                        lastRobotStepMs = now;
                        return;
                    }
                }
            }
        }

        // C. If Developer Options is NOT unlocked yet -> tap Build number 7x
        if (!devEnabled) {
            if (now - lastBuildTapMs < 4000) {
                showRobotStatusBanner("🔐 Pattern / PIN கேட்டால் போடவும்...");
                return;
            }
            showRobotStatusBanner("🤖 Developer Options ஆன் செய்கிறது...");
            String brand = selectedBrandKey;
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                String low = it.text.trim().toLowerCase(Locale.ROOT);
                boolean isTargetBuild = low.equals("build number")
                        || (PhoneBrandGuide.BRAND_XIAOMI.equals(brand)
                            && (low.contains("miui version") || low.contains("os version") || low.contains("hyperos")));
                if (isTargetBuild) {
                    lastBuildTapMs = now;
                    for (int k = 0; k < 7; k++) {
                        performRobotClick(it.node, it.bounds);
                        try { Thread.sleep(65); } catch (Throwable ignored) {}
                    }
                    lastRobotStepMs = now;
                    return;
                }
            }
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                String low = it.text.trim().toLowerCase(Locale.ROOT);
                if (low.equals("software information") || low.equals("version") || low.equals("detailed info and specs")) {
                    if (performRobotClick(it.node, it.bounds)) {
                        lastRobotStepMs = now;
                        return;
                    }
                }
            }
            scrollForwardOrSwipe(root);
            lastRobotStepMs = now;
            return;
        }

        // D. Developer Options IS unlocked -> jump to Developer Options if not there yet
        boolean insideDevOptions = screenLow.contains("stay awake")
                || screenLow.contains("usb debugging")
                || screenLow.contains("oem unlocking")
                || screenLow.contains("wireless debugging")
                || screenLow.contains("logger buffer");

        if (!insideDevOptions) {
            showRobotStatusBanner("🤖 Developer Options திறக்கிறது...");
            for (int i = 0; i < items.size(); i++) {
                NodeInfoItem it = items.get(i);
                if (it.text.trim().equalsIgnoreCase("Developer options")) {
                    if (performRobotClick(it.node, it.bounds)) {
                        lastRobotStepMs = now;
                        return;
                    }
                }
            }
            if (now - lastDevJumpMs > 2000) {
                lastDevJumpMs = now;
                lastRobotStepMs = now;
                try {
                    Intent devIntent = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
                    devIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(devIntent);
                    return;
                } catch (Throwable ignored) {}
            }
            return;
        }

        // E. Inside Developer Options -> Turn ON USB & Wireless Debugging -> Open Wireless Debugging
        showRobotStatusBanner("🤖 Wireless Debugging தேடுகிறது...");

        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem it = items.get(i);
            String low = it.text.trim().toLowerCase(Locale.ROOT);
            if (low.equals("usb debugging")) {
                AccessibilityNodeInfo sw = findRowSwitch(it.node);
                if (sw != null && !sw.isChecked()) {
                    performRobotClick(sw, it.bounds);
                    lastRobotStepMs = now;
                    return;
                }
            }
        }

        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem it = items.get(i);
            String low = it.text.trim().toLowerCase(Locale.ROOT);
            if (low.equals("wireless debugging")) {
                AccessibilityNodeInfo sw = findRowSwitch(it.node);
                if (sw != null && !sw.isChecked()) {
                    performRobotClick(sw, it.bounds);
                    lastRobotStepMs = now;
                    return;
                } else {
                    performRobotClick(it.node, it.bounds);
                    lastRobotStepMs = now;
                    return;
                }
            }
        }

        scrollForwardOrSwipe(root);
        lastRobotStepMs = now;
    }

    private void showRobotStatusBanner(String msg) {
        Rect bannerRect = new Rect(40, 110, 920, 200);
        showHighlightBox(bannerRect, msg);
    }

    private AccessibilityNodeInfo findRowSwitch(AccessibilityNodeInfo textNode) {
        if (textNode == null) return null;
        AccessibilityNodeInfo cur = textNode;
        for (int up = 0; up < 4 && cur != null; up++) {
            Rect r = new Rect();
            cur.getBoundsInScreen(r);
            if (r.height() > 0 && r.height() < 320) {
                AccessibilityNodeInfo sw = findFirstSwitchInScreen(cur);
                if (sw != null) return sw;
            }
            cur = cur.getParent();
        }
        return null;
    }

    private AccessibilityNodeInfo findFirstSwitchInScreen(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            if (node.isCheckable()) return node;
        } catch (Throwable ignored) {}
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = findFirstSwitchInScreen(node.getChild(i));
            if (child != null) return child;
        }
        return null;
    }

    private AccessibilityNodeInfo findCheckableNear(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            if (node.isCheckable()) return node;
        } catch (Throwable ignored) {}
        AccessibilityNodeInfo p = node.getParent();
        return p != null ? findFirstSwitchInScreen(p) : null;
    }

    private boolean performRobotClick(AccessibilityNodeInfo node, Rect fallbackBounds) {
        try {
            AccessibilityNodeInfo cur = node;
            for (int i = 0; i < 4 && cur != null; i++) {
                if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
                cur = cur.getParent();
            }
        } catch (Throwable ignored) {}

        if (fallbackBounds != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                && fallbackBounds.centerX() > 0 && fallbackBounds.centerY() > 0) {
            try {
                GestureDescription.Builder b = new GestureDescription.Builder();
                Path p = new Path();
                p.moveTo(fallbackBounds.centerX(), fallbackBounds.centerY());
                p.lineTo(fallbackBounds.centerX() + 1, fallbackBounds.centerY() + 1);
                b.addStroke(new GestureDescription.StrokeDescription(p, 0, 50));
                return dispatchGesture(b.build(), null, null);
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private void scrollForwardOrSwipe(AccessibilityNodeInfo root) {
        if (root != null) {
            AccessibilityNodeInfo scrollable = findScrollableNode(root);
            if (scrollable != null) {
                try {
                    if (scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                        return;
                    }
                } catch (Throwable ignored) {}
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                DisplayMetrics dm = getResources().getDisplayMetrics();
                int x = dm.widthPixels / 2;
                int y1 = (int) (dm.heightPixels * 0.72f);
                int y2 = (int) (dm.heightPixels * 0.28f);
                GestureDescription.Builder b = new GestureDescription.Builder();
                Path p = new Path();
                p.moveTo(x, y1);
                p.lineTo(x, y2);
                b.addStroke(new GestureDescription.StrokeDescription(p, 0, 260));
                dispatchGesture(b.build(), null, null);
            } catch (Throwable ignored) {}
        }
    }

    private AccessibilityNodeInfo findScrollableNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            if (node.isScrollable()) return node;
        } catch (Throwable ignored) {}
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findScrollableNode(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }

    // ==================== ORDER SCANNER & ACCEPT READY TRIGGER ====================

    private String friendlyAppName(String pkg) {
        if (pkg.contains("porter")) return "Porter";
        if (pkg.contains("ola")) return "Ola";
        if (pkg.contains("uber")) return "Uber";
        if (pkg.contains("rapido")) return "Rapido";
        if (pkg.contains("redtaxi") || pkg.contains("red.taxi")) return "Red Taxi";
        return pkg;
    }

    private void handleOrderScanAndClick(String pkg, List<NodeInfoItem> items, long now) {
        if (items == null || items.isEmpty()) return;

        String foundBtnText = null;
        Rect foundBtnBounds = null;
        AccessibilityNodeInfo foundBtnNode = null;
        String foundCountdownText = null;
        String foundPrice = null;
        StringBuilder lettersSb = new StringBuilder();

        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String t = item.text.trim();
            if (t.isEmpty()) continue;

            if (lettersSb.length() < 260) {
                if (lettersSb.length() > 0) lettersSb.append(" | ");
                lettersSb.append(t);
            }

            if (foundPrice == null) {
                Matcher pm = PRICE_PATTERN.matcher(t);
                if (pm.find()) {
                    foundPrice = pm.group(0);
                }
            }

            String low = t.toLowerCase(Locale.ROOT);
            if (low.startsWith("accept in ")) {
                foundCountdownText = t;
            }

            if (foundBtnText == null) {
                if (low.equals("accept")
                        || low.equals("match")
                        || low.equals("accept order")
                        || low.equals("accept ride")
                        || low.contains("tap to accept")
                        || low.equals("ஏற்றுக்கொள்")) {
                    if (item.bounds.width() > 15 && item.bounds.height() > 15
                            && item.bounds.centerX() > 0 && item.bounds.centerY() > 0) {
                        foundBtnText = t;
                        foundBtnBounds = item.bounds;
                        foundBtnNode = item.node;
                    }
                }
            }
        }

        isOrderCountdownActive = (foundCountdownText != null && foundBtnText == null);

        String appName = friendlyAppName(pkg);
        boolean isKnownRideApp = pkg.contains("porter") || pkg.contains("ola")
                || pkg.contains("uber") || pkg.contains("rapido") || pkg.contains("redtaxi");
        boolean looksLikeOrder = (foundBtnText != null) || (foundCountdownText != null) || (isKnownRideApp && foundPrice != null);

        if (!looksLikeOrder) return;

        if (autoClickTestEnabled && foundCountdownText != null && foundBtnText == null) {
            AdbManager.setLastClickStatus("⏳ தயார்! \"" + foundCountdownText + "\" முடிந்ததும் 'ACCEPT' வந்தவுடன் கிளிக் ஆகும்...");
        }

        String letters = lettersSb.toString();
        String sig = appName + "|" + (foundPrice != null ? foundPrice : "") + "|" + (foundBtnText != null ? foundBtnText : (foundCountdownText != null ? foundCountdownText : ""));

        if (!sig.equals(lastOrderSignature) || (now - lastOrderCaptureMs > 3000)) {
            lastOrderSignature = sig;
            lastOrderCaptureMs = now;

            String timeStr = new SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(new Date());
            String btnLine;
            if (foundBtnText != null) {
                btnLine = "🔘 Button: \"" + foundBtnText + "\" (" + foundBtnBounds.centerX() + ", " + foundBtnBounds.centerY() + ")\n";
            } else if (foundCountdownText != null) {
                btnLine = "⏳ Ready: \"" + foundCountdownText + "\" (ACCEPT வரக் காத்திருக்கிறது)\n";
            } else {
                btnLine = "🔘 Button: Accept பட்டன் இன்னும் தெரியவில்லை\n";
            }

            String card = "🕒 " + timeStr + "  |  📱 " + appName + "\n"
                    + (foundPrice != null ? ("💰 Price: " + foundPrice + "\n") : "")
                    + btnLine
                    + "📝 Letters: " + letters;

            AdbManager.addScannedOrder(card);

            String popupMsg = "🔍 Scanned: " + appName
                    + (foundPrice != null ? (" • " + foundPrice) : "")
                    + (foundBtnText != null ? (" • [" + foundBtnText + "]") : (foundCountdownText != null ? (" • [" + foundCountdownText + "]") : ""));
            showScanPopup(popupMsg);
        }

        if (autoClickTestEnabled && foundBtnText != null && foundBtnBounds != null) {
            if (now - lastClickAttemptMs < 2000) return;
            lastClickAttemptMs = now;
            isOrderCountdownActive = false;

            final int cx = foundBtnBounds.centerX();
            final int cy = foundBtnBounds.centerY();
            final String btnLabel = foundBtnText;
            final String fApp = appName;
            final AccessibilityNodeInfo targetNode = foundBtnNode;

            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(GuideAccessibilityService.this);
                        String method = adb.sendShellTapIfConnected(cx, cy);
                        if (method != null) {
                            String okMsg = "✅ Clicked \"" + btnLabel + "\" (" + fApp + ") at (" + cx + "," + cy + ") via " + method;
                            AdbManager.setLastClickStatus(okMsg);
                            showScanPopup("✅ CLICKED: " + btnLabel + " (" + method + ")");
                            return;
                        }
                    } catch (Throwable ignored) {}

                    boolean accOk = tryAccessibilityFallbackClick(targetNode, cx, cy);
                    if (accOk) {
                        String okMsg = "✅ Sent Accessibility Click \"" + btnLabel + "\" (" + fApp + ") at (" + cx + "," + cy + ") [Daemon Offline]";
                        AdbManager.setLastClickStatus(okMsg);
                        showScanPopup("👆 Acc Click Sent: " + btnLabel);
                    } else {
                        String failMsg = "❌ கிளிக் ஆகல! (" + fApp + ": " + btnLabel + ") — Touch Daemon Offline";
                        AdbManager.setLastClickStatus(failMsg);
                        showScanPopup("❌ Click Failed (Daemon Offline)");
                    }
                }
            }).start();
        }
    }

    private boolean tryAccessibilityFallbackClick(AccessibilityNodeInfo node, int cx, int cy) {
        boolean performed = false;
        try {
            if (node != null) {
                if (node.isClickable() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    performed = true;
                } else {
                    AccessibilityNodeInfo cur = node.getParent();
                    for (int i = 0; i < 5 && cur != null; i++) {
                        if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            performed = true;
                            break;
                        }
                        cur = cur.getParent();
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && cx > 0 && cy > 0) {
            try {
                GestureDescription.Builder b = new GestureDescription.Builder();
                Path p = new Path();
                p.moveTo(cx, cy);
                p.lineTo(cx + 1, cy + 1);
                b.addStroke(new GestureDescription.StrokeDescription(p, 0, 75));
                if (dispatchGesture(b.build(), null, null)) {
                    performed = true;
                }
            } catch (Throwable ignored) {}
        }
        return performed;
    }

    // ==================== AUTO-READ PAIRING CODE & RETURN ====================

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
        final boolean wasRobotActive = autoSetupRobotActive;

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
                        if (connected && wasRobotActive) {
                            finishRobotAndReturnToApp(adb);
                        } else if (connected) {
                            showToast("✅ Wireless ADB CONNECTED! ஆப்புக்கு வாருங்கள்!");
                        }
                    } else {
                        showToast("❌ Pair ஆகல! மீண்டும் முயற்சிக்கவும்.");
                    }
                } catch (Throwable e) {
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
        } catch (Throwable ignored) {}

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
            final boolean wasRobotActive = autoSetupRobotActive;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(GuideAccessibilityService.this);
                        if (!adb.isConnected()) {
                            boolean ok = adb.connectDirect(fIp, fPort);
                            if (ok && wasRobotActive) {
                                finishRobotAndReturnToApp(adb);
                            } else if (ok) {
                                showToast("✅ Connected (" + fIp + ":" + fPort + ")! ஆப்புக்கு வாருங்கள்!");
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        isConnectingBusy.set(false);
                    }
                }
            }).start();
        }
    }

    private void finishRobotAndReturnToApp(AdbManager adb) {
        try {
            adb.hideDeveloperOptionsViaShell();
        } catch (Throwable ignored) {}
        autoSetupRobotActive = false;
        removeOverlaySafe();
        showToast("🎉 Auto-Setup Complete! Nura ஆப்புக்குத் திரும்புகிறது...");

        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    performGlobalAction(GLOBAL_ACTION_BACK);
                } catch (Throwable ignored) {}
            }
        });
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    performGlobalAction(GLOBAL_ACTION_BACK);
                } catch (Throwable ignored) {}
            }
        }, 200);
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent back = new Intent(GuideAccessibilityService.this, MainActivity.class);
                    back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(back);
                } catch (Throwable ignored) {}
            }
        }, 420);
    }

    private HighlightTarget findBestHighlightTarget(List<NodeInfoItem> items) {
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            full.append(items.get(i).text.toLowerCase(Locale.ROOT)).append(" ");
        }
        String screenTxt = full.toString();
        String brand = selectedBrandKey;

        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("pair device with pairing code") || low.contains("pair using pairing code")) {
                return new HighlightTarget(item.bounds, "👆 இதைத் தொடுங்க (Code வரும்)");
            }
        }
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.equals("wireless debugging") || low.contains("wireless debugging")) {
                return new HighlightTarget(item.bounds, "👆 Wireless Debugging ON பண்ணி உள்ளே போங்க");
            }
        }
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
        for (int i = 0; i < items.size(); i++) {
            NodeInfoItem item = items.get(i);
            String low = item.text.toLowerCase(Locale.ROOT);
            if (low.contains("usb debugging (security") || low.contains("disable permission monitoring")) {
                return new HighlightTarget(item.bounds, "👆 Touch-க்காக இதை ON பண்ணுங்க");
            }
        }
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
        if (screenTxt.contains("usb debugging") || screenTxt.contains("stay awake") || screenTxt.contains("oem unlocking")) {
            Rect topBanner = new Rect(60, 140, 880, 230);
            return new HighlightTarget(topBanner, "⬇️ கீழே Scroll பண்ணி 'Wireless debugging' தேடுங்க!");
        }
        return null;
    }

    private void showScanPopup(final String msg) {
        if (mainHandler == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            showToast(msg);
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (windowManager == null) return;
                    if (scanPopupView == null) {
                        scanPopupView = new LinearLayout(GuideAccessibilityService.this);
                        GradientDrawable bg = new GradientDrawable();
                        bg.setColor(Color.parseColor("#E6064E3B"));
                        bg.setStroke(4, Color.parseColor("#10B981"));
                        bg.setCornerRadius(24f);
                        scanPopupView.setBackground(bg);
                        scanPopupView.setPadding(24, 14, 24, 14);

                        scanPopupText = new TextView(GuideAccessibilityService.this);
                        scanPopupText.setTextColor(Color.WHITE);
                        scanPopupText.setTextSize(13f);
                        scanPopupView.addView(scanPopupText);
                    }
                    scanPopupText.setText(msg);

                    int type = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE;
                    int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            type,
                            flags,
                            PixelFormat.TRANSLUCENT
                    );
                    lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                    lp.y = 110;

                    if (scanPopupView.getParent() == null) {
                        windowManager.addView(scanPopupView, lp);
                    } else {
                        windowManager.updateViewLayout(scanPopupView, lp);
                    }
                    mainHandler.removeCallbacks(hideScanPopupRunnable);
                    mainHandler.postDelayed(hideScanPopupRunnable, 3200);
                } catch (Throwable ignored) {}
            }
        });
    }

    private void removeScanPopupSafe() {
        if (mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (scanPopupView != null && scanPopupView.getParent() != null && windowManager != null) {
                        windowManager.removeView(scanPopupView);
                    }
                } catch (Throwable ignored) {}
            }
        });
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
                } catch (Throwable ignored) {}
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
                } catch (Throwable ignored) {}
            }
        });
    }

    private void collectAllTextNodes(AccessibilityNodeInfo node, List<NodeInfoItem> out) {
        if (node == null) return;
        try {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (node.getText() != null && node.getText().length() > 0) {
                out.add(new NodeInfoItem(node.getText().toString(), r, node));
            }
            if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
                out.add(new NodeInfoItem(node.getContentDescription().toString(), r, node));
            }
        } catch (Throwable ignored) {}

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
                    out.add(new NodeInfoItem(node.getText().toString(), r, node));
                }
                if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
                    out.add(new NodeInfoItem(node.getContentDescription().toString(), r, node));
                }
            }
        } catch (Throwable ignored) {}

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
        AccessibilityNodeInfo node;
        NodeInfoItem(String text, Rect bounds, AccessibilityNodeInfo node) {
            this.text = text;
            this.bounds = bounds;
            this.node = node;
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
