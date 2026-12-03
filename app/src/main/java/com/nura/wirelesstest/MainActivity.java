package com.nura.wirelesstest;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "NURA_WIRELESS_PREFS";
    private static final String KEY_BRAND = "selected_brand_key";

    private Handler mainHandler;
    private SharedPreferences prefs;
    private String selectedBrandKey;
    private boolean isManualBrand = false;

    private volatile boolean isDaemonAliveCached = false;
    private volatile boolean isAdbConnectedCached = false;

    // Two Pages
    private ScrollView wizardScroll;
    private ScrollView testScroll;

    // Wizard Views
    private TextView deviceBadgeTxt;
    private Button btnOneClickAutoSetup;
    private TextView[] stepSubViews = new TextView[5];
    private TextView[] stepTickViews = new TextView[5];
    private LinearLayout[] stepCardViews = new LinearLayout[5];
    private Button btnHideDevWizard;
    private LinearLayout setupBannerBox;
    private TextView setupBannerTick;
    private TextView setupBannerTitle;
    private TextView setupBannerSub;

    // Clean Page 2 (Scan + Auto-Click Test) Views
    private TextView p2StatusTxt;
    private Button btnTurnOffDev;
    private Button btnStartScan;
    private LinearLayout scannedListContainer;
    private Button btnAutoClickToggle;
    private TextView clickResultTxt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mainHandler = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        String savedBrand = prefs.getString(KEY_BRAND, "");
        if (savedBrand.isEmpty()) {
            selectedBrandKey = PhoneBrandGuide.detectBrandKey();
            isManualBrand = false;
        } else {
            selectedBrandKey = savedBrand;
            isManualBrand = true;
        }
        GuideAccessibilityService.selectedBrandKey = selectedBrandKey;

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
                }
            } catch (Throwable ignored) {}
        }

        buildRootUi();

        AdbManager.setLogListener(new AdbManager.LogListener() {
            @Override
            public void onLogUpdated() {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshAllStates();
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (GuideAccessibilityService.autoSetupRobotActive) {
            GuideAccessibilityService.autoSetupRobotActive = false;
        }
        refreshAllStates();
        checkConnectionAndReconnectInBg();
    }

    private void checkConnectionAndReconnectInBg() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    isDaemonAliveCached = AdbManager.isTouchDaemonAlive();
                    AdbManager adb = AdbManager.getInstance(MainActivity.this);
                    isAdbConnectedCached = adb.isConnected();

                    if (!isAdbConnectedCached
                            && PhoneBrandGuide.isDeveloperOptionsEnabled(MainActivity.this)
                            && AdbManager.isPairedOnce(MainActivity.this)) {
                        isAdbConnectedCached = adb.connectAutoTls();
                        if (isAdbConnectedCached) {
                            isDaemonAliveCached = AdbManager.isTouchDaemonAlive();
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshAllStates();
                        }
                    });
                }
            }
        }).start();
    }

    private void startOneClickAutoSetup() {
        boolean hasOvl = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        if (!hasOvl) {
            Toast.makeText(this, "முதலில் Overlay அனுமதியை ON பண்ணுங்க!", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (!GuideAccessibilityService.isServiceConnected) {
            Toast.makeText(this, "முதலில் Accessibility-ல் Nura Wireless Test ON பண்ணுங்க!", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }

        PairingReceiver.showPairingInputNotification(this);
        GuideAccessibilityService.selectedBrandKey = selectedBrandKey;
        GuideAccessibilityService.autoSetupRobotActive = true;
        GuideAccessibilityService.robotDeadlineMs = System.currentTimeMillis() + 90_000L;

        Toast.makeText(this, "🤖 Auto-Setup தொடங்கியது! முடிந்ததும் தானே திரும்பி வரும்...", Toast.LENGTH_LONG).show();

        if (PhoneBrandGuide.isDeveloperOptionsEnabled(this)) {
            openDeveloperSettingsSafe();
        } else {
            try {
                startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }
    }

    private void hideDevOptionsAction() {
        Toast.makeText(this, "⏳ Touch Daemon ஸ்டார்ட் செய்து Dev Options மறைக்கப்படுகிறது...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean hidden = false;
                try {
                    AdbManager adb = AdbManager.getInstance(MainActivity.this);
                    hidden = adb.hideDeveloperOptionsViaShell();
                    Thread.sleep(350);
                    isDaemonAliveCached = AdbManager.isTouchDaemonAlive();
                    isAdbConnectedCached = adb.isConnected();
                } catch (Throwable ignored) {}
                final boolean fHidden = hidden;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fHidden && isDaemonAliveCached) {
                            Toast.makeText(MainActivity.this, "✅ Dev Options Hidden! Touch Daemon உயிரோடு இருக்கு — இப்போது Porter/Ola திறக்கலாம்!", Toast.LENGTH_LONG).show();
                        } else if (fHidden) {
                            Toast.makeText(MainActivity.this, "✅ Dev Options Hidden! (Accessibility Fallback Active)", Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(MainActivity.this, "⚠️ முதலில் Step 5 Connect Wireless ADB செய்யவும்!", Toast.LENGTH_SHORT).show();
                        }
                        refreshAllStates();
                    }
                });
            }
        }).start();
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundBg(String fillHex, int radiusDp, int strokeDp, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null && strokeDp > 0) {
            gd.setStroke(dp(strokeDp), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private void buildRootUi() {
        LinearLayout rootWrapper = new LinearLayout(this);
        rootWrapper.setOrientation(LinearLayout.VERTICAL);
        rootWrapper.setBackgroundColor(Color.parseColor("#050A18"));

        wizardScroll = buildWizardPage();
        testScroll = buildCleanTestPage();
        testScroll.setVisibility(View.GONE);

        rootWrapper.addView(wizardScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
        ));
        rootWrapper.addView(testScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
        ));

        setContentView(rootWrapper);
        refreshAllStates();
    }

    private ScrollView buildWizardPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(14), dp(14), dp(14), dp(22));
        scroll.addView(container);

        // Top Header
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(0, 0, 0, dp(10));

        TextView iconBadge = new TextView(this);
        iconBadge.setText("⚙️⚡");
        iconBadge.setTextSize(22f);
        iconBadge.setGravity(Gravity.CENTER);
        iconBadge.setBackground(roundBg("#0C1E3A", 14, 2, "#38BDF8"));
        iconBadge.setPadding(dp(10), dp(8), dp(10), dp(8));
        headerRow.addView(iconBadge);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(12), 0, 0, 0);

        TextView appTitle = new TextView(this);
        appTitle.setText("Nura Auto Clicker");
        appTitle.setTextColor(Color.parseColor("#FACC15"));
        appTitle.setTextSize(20f);
        appTitle.setTypeface(null, Typeface.BOLD);
        titleCol.addView(appTitle);

        TextView appSub = new TextView(this);
        appSub.setText("— Smart ADB Setup Wizard —");
        appSub.setTextColor(Color.parseColor("#7DD3FC"));
        appSub.setTextSize(12f);
        titleCol.addView(appSub);
        headerRow.addView(titleCol);
        container.addView(headerRow);

        // Detected Device Cyan Pill + Change Button
        LinearLayout devicePill = new LinearLayout(this);
        devicePill.setOrientation(LinearLayout.HORIZONTAL);
        devicePill.setGravity(Gravity.CENTER_VERTICAL);
        devicePill.setBackground(roundBg("#081B33", 20, 1, "#00E5FF"));
        devicePill.setPadding(dp(12), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams dpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        dpLp.bottomMargin = dp(10);
        devicePill.setLayoutParams(dpLp);

        deviceBadgeTxt = new TextView(this);
        deviceBadgeTxt.setTextColor(Color.parseColor("#E0F2FE"));
        deviceBadgeTxt.setTextSize(12f);
        deviceBadgeTxt.setTypeface(null, Typeface.BOLD);
        deviceBadgeTxt.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ));
        devicePill.addView(deviceBadgeTxt);

        Button btnChangeBrand = new Button(this);
        btnChangeBrand.setText("Change ▾");
        btnChangeBrand.setAllCaps(false);
        btnChangeBrand.setTextColor(Color.WHITE);
        btnChangeBrand.setTextSize(11f);
        btnChangeBrand.setTypeface(null, Typeface.BOLD);
        btnChangeBrand.setBackground(roundBg("#0369A1", 14, 1, "#38BDF8"));
        btnChangeBrand.setPadding(dp(10), 0, dp(10), 0);
        btnChangeBrand.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)
        ));
        btnChangeBrand.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBrandPickerDialog();
            }
        });
        devicePill.addView(btnChangeBrand);
        container.addView(devicePill);

        // 1-CLICK AUTO SETUP & PAIR BUTTON
        btnOneClickAutoSetup = new Button(this);
        btnOneClickAutoSetup.setText("🤖 1-CLICK AUTO SETUP & PAIR");
        btnOneClickAutoSetup.setAllCaps(false);
        btnOneClickAutoSetup.setTextColor(Color.WHITE);
        btnOneClickAutoSetup.setTextSize(14f);
        btnOneClickAutoSetup.setTypeface(null, Typeface.BOLD);
        btnOneClickAutoSetup.setBackground(roundBg("#7C3AED", 18, 2, "#C084FC"));
        LinearLayout.LayoutParams ocaLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        );
        ocaLp.bottomMargin = dp(12);
        btnOneClickAutoSetup.setLayoutParams(ocaLp);
        btnOneClickAutoSetup.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startOneClickAutoSetup();
            }
        });
        container.addView(btnOneClickAutoSetup);

        // 5 Neon Wizard Cards
        String[] titles = new String[] {
                "App Permissions",
                "Enable Developer Options",
                "USB Debugging & Security",
                "Wireless Debugging & Auto-Pair",
                "Connect Wireless ADB"
        };

        for (int i = 0; i < 5; i++) {
            final int stepIndex = i;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(roundBg("#0D1B36", 18, 1, "#1D4ED8"));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cLp.bottomMargin = dp(8);
            card.setLayoutParams(cLp);

            TextView numBadge = new TextView(this);
            numBadge.setText(String.valueOf(i + 1));
            numBadge.setTextColor(Color.WHITE);
            numBadge.setTextSize(15f);
            numBadge.setTypeface(null, Typeface.BOLD);
            numBadge.setGravity(Gravity.CENTER);
            numBadge.setBackground(roundBg("#0284C7", 18, 1, "#38BDF8"));
            numBadge.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
            card.addView(numBadge);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setPadding(dp(12), 0, dp(8), 0);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ));

            TextView tView = new TextView(this);
            tView.setText(titles[i]);
            tView.setTextColor(Color.WHITE);
            tView.setTextSize(14f);
            tView.setTypeface(null, Typeface.BOLD);
            textCol.addView(tView);

            TextView sView = new TextView(this);
            sView.setTextColor(Color.parseColor("#CBD5E1"));
            sView.setTextSize(11f);
            sView.setPadding(0, dp(2), 0, 0);
            textCol.addView(sView);
            card.addView(textCol);

            TextView tickView = new TextView(this);
            tickView.setText("→");
            tickView.setTextColor(Color.WHITE);
            tickView.setTextSize(14f);
            tickView.setTypeface(null, Typeface.BOLD);
            tickView.setGravity(Gravity.CENTER);
            tickView.setBackground(roundBg("#E11D48", 16, 1, "#FDA4AF"));
            tickView.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
            card.addView(tickView);

            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handleWizardStepClick(stepIndex);
                }
            });

            stepCardViews[i] = card;
            stepSubViews[i] = sView;
            stepTickViews[i] = tickView;
            container.addView(card);
        }

        // Hide Dev Options Button on Wizard Page
        btnHideDevWizard = makeBtn("🛡️ HIDE DEV OPTIONS (Porter / Ola திறக்க)", "#0F766E", "#FFFFFF", 16);
        btnHideDevWizard.setVisibility(View.GONE);
        btnHideDevWizard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDevOptionsAction();
            }
        });
        container.addView(btnHideDevWizard);

        // Setup Complete Banner
        setupBannerBox = new LinearLayout(this);
        setupBannerBox.setOrientation(LinearLayout.HORIZONTAL);
        setupBannerBox.setGravity(Gravity.CENTER_VERTICAL);
        setupBannerBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        sbLp.topMargin = dp(8);
        sbLp.bottomMargin = dp(12);
        setupBannerBox.setLayoutParams(sbLp);

        setupBannerTick = new TextView(this);
        setupBannerTick.setText("✓");
        setupBannerTick.setTextColor(Color.parseColor("#059669"));
        setupBannerTick.setTextSize(18f);
        setupBannerTick.setTypeface(null, Typeface.BOLD);
        setupBannerTick.setGravity(Gravity.CENTER);
        setupBannerTick.setBackground(roundBg("#FFFFFF", 18, 0, null));
        setupBannerTick.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        setupBannerBox.addView(setupBannerTick);

        LinearLayout sbTextCol = new LinearLayout(this);
        sbTextCol.setOrientation(LinearLayout.VERTICAL);
        sbTextCol.setPadding(dp(12), 0, 0, 0);

        setupBannerTitle = new TextView(this);
        setupBannerTitle.setTextColor(Color.WHITE);
        setupBannerTitle.setTextSize(16f);
        setupBannerTitle.setTypeface(null, Typeface.BOLD);
        sbTextCol.addView(setupBannerTitle);

        setupBannerSub = new TextView(this);
        setupBannerSub.setTextColor(Color.parseColor("#ECFDF5"));
        setupBannerSub.setTextSize(11f);
        sbTextCol.addView(setupBannerSub);
        setupBannerBox.addView(sbTextCol);
        container.addView(setupBannerBox);

        // Bottom Row
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);

        Button btnBack = new Button(this);
        btnBack.setText("← Reset Pair");
        btnBack.setAllCaps(false);
        btnBack.setTextColor(Color.WHITE);
        btnBack.setTextSize(14f);
        btnBack.setTypeface(null, Typeface.BOLD);
        btnBack.setBackground(roundBg("#0284C7", 22, 1, "#38BDF8"));
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        bbLp.rightMargin = dp(8);
        btnBack.setLayoutParams(bbLp);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AdbManager.setPairedOnce(MainActivity.this, false);
                Toast.makeText(MainActivity.this, "🔄 Pair நிலை Reset செய்யப்பட்டது", Toast.LENGTH_SHORT).show();
                refreshAllStates();
            }
        });
        bottomRow.addView(btnBack);

        Button btnNext = new Button(this);
        btnNext.setText("Next (Scanner) →");
        btnNext.setAllCaps(false);
        btnNext.setTextColor(Color.WHITE);
        btnNext.setTextSize(14f);
        btnNext.setTypeface(null, Typeface.BOLD);
        btnNext.setBackground(roundBg("#10B981", 22, 1, "#6EE7B7"));
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        nbLp.leftMargin = dp(8);
        btnNext.setLayoutParams(nbLp);
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wizardScroll.setVisibility(View.GONE);
                testScroll.setVisibility(View.VISIBLE);
                checkConnectionAndReconnectInBg();
            }
        });
        bottomRow.addView(btnNext);
        container.addView(bottomRow);

        return scroll;
    }

    private ScrollView buildCleanTestPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(14), dp(14), dp(14), dp(24));
        scroll.addView(container);

        TextView title = new TextView(this);
        title.setText("🔍 Order Scanner & Click Test");
        title.setTextColor(Color.parseColor("#38BDF8"));
        title.setTextSize(19f);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        p2StatusTxt = new TextView(this);
        p2StatusTxt.setTextSize(12f);
        p2StatusTxt.setTypeface(null, Typeface.BOLD);
        p2StatusTxt.setPadding(dp(12), dp(10), dp(12), dp(10));
        p2StatusTxt.setBackground(roundBg("#0D1B36", 14, 1, "#1E293B"));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stLp.topMargin = dp(10);
        stLp.bottomMargin = dp(10);
        p2StatusTxt.setLayoutParams(stLp);
        container.addView(p2StatusTxt);

        btnTurnOffDev = makeBtn("🛡️ HIDE DEV OPTIONS (Porter / Ola திறக்க)", "#0F766E", "#FFFFFF", 14);
        btnTurnOffDev.setVisibility(View.GONE);
        btnTurnOffDev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideDevOptionsAction();
            }
        });
        container.addView(btnTurnOffDev);

        // 1. BIG START SCANNING BUTTON CARD
        LinearLayout scanCard = new LinearLayout(this);
        scanCard.setOrientation(LinearLayout.VERTICAL);
        scanCard.setBackground(roundBg("#0D1B36", 18, 1, "#0284C7"));
        scanCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        scLp.topMargin = dp(6);
        scLp.bottomMargin = dp(12);
        scanCard.setLayoutParams(scLp);

        TextView scTitle = new TextView(this);
        scTitle.setText("1️⃣ ஆர்டர் ஸ்கேன் (Search / Start)");
        scTitle.setTextColor(Color.WHITE);
        scTitle.setTextSize(15f);
        scTitle.setTypeface(null, Typeface.BOLD);
        scanCard.addView(scTitle);

        TextView scSub = new TextView(this);
        scSub.setText("இதை START பண்ணிட்டு Porter / Ola / Uber / Rapido திறந்தால், ஆர்டர் வந்த உடனே அதன் எழுத்துக்கள் கீழே உள்ள பாக்ஸிலும் பாப்-அப்-ஆகவும் வரும்.");
        scSub.setTextColor(Color.parseColor("#CBD5E1"));
        scSub.setTextSize(11f);
        scSub.setPadding(0, dp(4), 0, dp(6));
        scanCard.addView(scSub);

        btnStartScan = makeBtn("▶ START SCANNING", "#10B981", "#030712", 16);
        btnStartScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!GuideAccessibilityService.isServiceConnected) {
                    Toast.makeText(MainActivity.this, "⚠️ முதலில் Step 1-ல் Accessibility ON பண்ணுங்க!", Toast.LENGTH_LONG).show();
                    return;
                }
                GuideAccessibilityService.scanModeEnabled = !GuideAccessibilityService.scanModeEnabled;
                refreshAllStates();
            }
        });
        scanCard.addView(btnStartScan);
        container.addView(scanCard);

        // 2. SCANNED ORDERS DISPLAY BOX
        LinearLayout boxCard = new LinearLayout(this);
        boxCard.setOrientation(LinearLayout.VERTICAL);
        boxCard.setBackground(roundBg("#0D1B36", 18, 1, "#38BDF8"));
        boxCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        bcLp.bottomMargin = dp(12);
        boxCard.setLayoutParams(bcLp);

        LinearLayout boxHeader = new LinearLayout(this);
        boxHeader.setOrientation(LinearLayout.HORIZONTAL);
        boxHeader.setGravity(Gravity.CENTER_VERTICAL);

        TextView boxTitle = new TextView(this);
        boxTitle.setText("📦 ஸ்கேன் ஆன ஆர்டர்கள் (Scanned Box)");
        boxTitle.setTextColor(Color.parseColor("#38BDF8"));
        boxTitle.setTextSize(14f);
        boxTitle.setTypeface(null, Typeface.BOLD);
        boxTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        boxHeader.addView(boxTitle);

        Button btnClearBox = new Button(this);
        btnClearBox.setText("Clear");
        btnClearBox.setAllCaps(false);
        btnClearBox.setTextColor(Color.WHITE);
        btnClearBox.setTextSize(11f);
        btnClearBox.setBackground(roundBg("#334155", 10, 0, null));
        btnClearBox.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(30)));
        btnClearBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AdbManager.clearScannedOrders();
            }
        });
        boxHeader.addView(btnClearBox);
        boxCard.addView(boxHeader);

        scannedListContainer = new LinearLayout(this);
        scannedListContainer.setOrientation(LinearLayout.VERTICAL);
        scannedListContainer.setPadding(0, dp(8), 0, 0);
        boxCard.addView(scannedListContainer);
        container.addView(boxCard);

        // 3. SEPARATE AUTO-CLICK TEST BOX
        LinearLayout clickCard = new LinearLayout(this);
        clickCard.setOrientation(LinearLayout.VERTICAL);
        clickCard.setBackground(roundBg("#0D1B36", 18, 1, "#A855F7"));
        clickCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        ccLp.bottomMargin = dp(14);
        clickCard.setLayoutParams(ccLp);

        TextView ccTitle = new TextView(this);
        ccTitle.setText("2️⃣ 👆 கிளிக் ஆகுதா? (Auto-Click Test Box)");
        ccTitle.setTextColor(Color.parseColor("#E9D5FF"));
        ccTitle.setTextSize(14f);
        ccTitle.setTypeface(null, Typeface.BOLD);
        clickCard.addView(ccTitle);

        TextView ccSub = new TextView(this);
        ccSub.setText("ACCEPT IN 6/5.. முடிந்து வெறும் ACCEPT வந்தவுடன் தானாகக் கிளிக் செய்து ரிசல்ட் காட்டும்.");
        ccSub.setTextColor(Color.parseColor("#CBD5E1"));
        ccSub.setTextSize(11f);
        ccSub.setPadding(0, dp(4), 0, dp(4));
        clickCard.addView(ccSub);

        btnAutoClickToggle = makeBtn("👆 AUTO-CLICK TEST: OFF", "#334155", "#FFFFFF", 14);
        btnAutoClickToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GuideAccessibilityService.autoClickTestEnabled = !GuideAccessibilityService.autoClickTestEnabled;
                if (GuideAccessibilityService.autoClickTestEnabled && !GuideAccessibilityService.scanModeEnabled) {
                    GuideAccessibilityService.scanModeEnabled = true;
                }
                refreshAllStates();
            }
        });
        clickCard.addView(btnAutoClickToggle);

        clickResultTxt = new TextView(this);
        clickResultTxt.setTextSize(12f);
        clickResultTxt.setTextColor(Color.parseColor("#FDE68A"));
        clickResultTxt.setBackground(roundBg("#050A18", 10, 1, "#1E293B"));
        clickResultTxt.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams crLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        crLp.topMargin = dp(10);
        clickResultTxt.setLayoutParams(crLp);
        clickCard.addView(clickResultTxt);
        container.addView(clickCard);

        Button btnBackWizard = makeBtn("← Back to Setup Wizard", "#0284C7", "#FFFFFF", 14);
        btnBackWizard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testScroll.setVisibility(View.GONE);
                wizardScroll.setVisibility(View.VISIBLE);
                refreshAllStates();
            }
        });
        container.addView(btnBackWizard);

        return scroll;
    }

    private Button makeBtn(String label, String bgHex, String textHex, int radiusDp) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(textHex));
        b.setTextSize(14f);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackground(roundBg(bgHex, radiusDp, 0, null));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46)
        );
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private void showBrandPickerDialog() {
        final String[] keys = PhoneBrandGuide.ALL_KEYS;
        final String[] labels = new String[keys.length + 1];
        labels[0] = "🤖 Auto-Detected (" + PhoneBrandGuide.getAutoDetectedDeviceLabel() + ")";
        for (int i = 0; i < keys.length; i++) {
            labels[i + 1] = PhoneBrandGuide.getBrandDisplayName(keys[i]);
        }

        new AlertDialog.Builder(this)
                .setTitle("Select Phone Brand")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            isManualBrand = false;
                            selectedBrandKey = PhoneBrandGuide.detectBrandKey();
                            prefs.edit().remove(KEY_BRAND).apply();
                        } else {
                            isManualBrand = true;
                            selectedBrandKey = keys[which - 1];
                            prefs.edit().putString(KEY_BRAND, selectedBrandKey).apply();
                        }
                        GuideAccessibilityService.selectedBrandKey = selectedBrandKey;
                        refreshAllStates();
                    }
                })
                .show();
    }

    private void handleWizardStepClick(int stepIndex) {
        if (stepIndex == 0) {
            boolean hasOvl = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
            if (!hasOvl) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            } else {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        } else if (stepIndex == 1) {
            if (!PhoneBrandGuide.isDeveloperOptionsEnabled(this)) {
                try {
                    startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            } else {
                openDeveloperSettingsSafe();
            }
        } else if (stepIndex == 2) {
            openDeveloperSettingsSafe();
        } else if (stepIndex == 3) {
            PairingReceiver.showPairingInputNotification(this);
            openDeveloperSettingsSafe();
        } else if (stepIndex == 4) {
            if (!PhoneBrandGuide.isDeveloperOptionsEnabled(this)) {
                Toast.makeText(this, "முதலில் Step 2-ல் Developer Options ஆன் பண்ணுங்க!", Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, "⏳ Connecting Wireless ADB...", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(MainActivity.this);
                        isAdbConnectedCached = adb.connectAutoTls();
                        isDaemonAliveCached = AdbManager.isTouchDaemonAlive();
                    } catch (Throwable ignored) {}
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            refreshAllStates();
                        }
                    });
                }
            }).start();
        }
    }

    private void openDeveloperSettingsSafe() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "முதலில் Step 2-ல் Developer Options ஆன் பண்ணுங்க!", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
            } catch (Exception e2) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }
    }

    private void refreshAllStates() {
        if (isManualBrand) {
            deviceBadgeTxt.setText("📱 Selected: " + PhoneBrandGuide.getBrandDisplayName(selectedBrandKey));
        } else {
            deviceBadgeTxt.setText("📱 Detected: " + PhoneBrandGuide.getAutoDetectedDeviceLabel());
        }

        boolean hasOvl = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean hasAcc = GuideAccessibilityService.isServiceConnected;
        boolean step1Done = hasOvl && hasAcc;
        boolean step2Done = PhoneBrandGuide.isDeveloperOptionsEnabled(this);
        boolean step3Done = PhoneBrandGuide.isUsbDebuggingEnabled(this);
        boolean step4Done = AdbManager.isPairedOnce(this) || isAdbConnectedCached;
        boolean step5Done = isAdbConnectedCached || isDaemonAliveCached;

        if (!step1Done) {
            btnOneClickAutoSetup.setText("🤖 1-CLICK AUTO SETUP (முதலில் Step 1 ஆன் செய்க)");
            btnOneClickAutoSetup.setBackground(roundBg("#475569", 18, 1, "#94A3B8"));
        } else if (step5Done && isDaemonAliveCached) {
            btnOneClickAutoSetup.setText("✅ AUTO-SETUP READY! (மறுபடியும் Run செய்யத் தொடவும்)");
            btnOneClickAutoSetup.setBackground(roundBg("#059669", 18, 2, "#6EE7B7"));
        } else {
            btnOneClickAutoSetup.setText("🤖 1-CLICK AUTO SETUP & PAIR (தொடவும்)");
            btnOneClickAutoSetup.setBackground(roundBg("#7C3AED", 18, 2, "#C084FC"));
        }

        stepSubViews[0].setText("Overlay: " + (hasOvl ? "ON ✓" : "Tap to allow") + "  |  Accessibility: " + (hasAcc ? "ON ✓" : "Tap to allow"));
        stepSubViews[1].setText(PhoneBrandGuide.getDevOptionsSubtitle(selectedBrandKey));
        stepSubViews[2].setText(PhoneBrandGuide.getUsbSecuritySubtitle(selectedBrandKey));
        stepSubViews[3].setText(PhoneBrandGuide.getWirelessSubtitle(selectedBrandKey));
        stepSubViews[4].setText(isDaemonAliveCached
                ? "Touch Daemon Alive • Dev Options Hidden/OFF OK!"
                : (isAdbConnectedCached ? "Wireless ADB Connected • Ready" : "Tap here after Pairing to Connect"));

        boolean[] doneStates = new boolean[] {
                step1Done,
                step2Done || isDaemonAliveCached,
                step3Done || isDaemonAliveCached,
                step4Done,
                step5Done
        };
        for (int i = 0; i < 5; i++) {
            if (doneStates[i]) {
                stepTickViews[i].setText("✓");
                stepTickViews[i].setBackground(roundBg("#10B981", 16, 1, "#6EE7B7"));
                stepCardViews[i].setBackground(roundBg("#0D1F38", 18, 1, "#10B981"));
            } else {
                stepTickViews[i].setText("→");
                stepTickViews[i].setBackground(roundBg("#E11D48", 16, 1, "#FDA4AF"));
                stepCardViews[i].setBackground(roundBg("#0D1B36", 18, 1, "#1D4ED8"));
            }
        }

        btnHideDevWizard.setVisibility((isAdbConnectedCached && step2Done) ? View.VISIBLE : View.GONE);

        boolean allDone = step1Done && step4Done && step5Done;
        if (allDone) {
            setupBannerBox.setBackground(roundBg("#059669", 20, 2, "#6EE7B7"));
            setupBannerTick.setText("✓");
            setupBannerTick.setTextColor(Color.parseColor("#059669"));
            setupBannerTitle.setText("Setup Complete!");
            setupBannerSub.setText(isDaemonAliveCached && !step2Done
                    ? "Dev Options Hidden ✓ | Touch Daemon Active ✓"
                    : "Next (Scanner) தொட்டு ஆர்டர் ஸ்கேன் & கிளிக் டெஸ்ட் பாருங்கள்");
        } else {
            setupBannerBox.setBackground(roundBg("#1E293B", 20, 1, "#38BDF8"));
            setupBannerTick.setText("⏳");
            setupBannerTick.setTextColor(Color.parseColor("#0284C7"));
            setupBannerTitle.setText("Setup In Progress");
            setupBannerSub.setText("மேலே '🤖 1-CLICK AUTO SETUP & PAIR' அழுத்தவும்");
        }

        String touchLabel = isDaemonAliveCached ? "🟢 Daemon READY"
                : (isAdbConnectedCached ? "🟢 ADB READY" : "🔴 Daemon Offline (Acc Fallback)");
        String accLabel = hasAcc ? "🟢 Scanner ON" : "🔴 Scanner OFF";
        p2StatusTxt.setText(touchLabel + "   |   " + accLabel);
        p2StatusTxt.setTextColor((isDaemonAliveCached || isAdbConnectedCached) && hasAcc
                ? Color.parseColor("#34D399")
                : Color.parseColor("#FDE68A"));

        btnTurnOffDev.setVisibility((isAdbConnectedCached && step2Done) ? View.VISIBLE : View.GONE);

        if (GuideAccessibilityService.scanModeEnabled) {
            btnStartScan.setText("⏹ STOP SCANNING (இப்போ ON-ல் இருக்கு 🟢)");
            btnStartScan.setBackground(roundBg("#E11D48", 16, 0, null));
            btnStartScan.setTextColor(Color.WHITE);
        } else {
            btnStartScan.setText("▶ START SCANNING");
            btnStartScan.setBackground(roundBg("#10B981", 16, 0, null));
            btnStartScan.setTextColor(Color.parseColor("#030712"));
        }

        if (GuideAccessibilityService.autoClickTestEnabled) {
            btnAutoClickToggle.setText("👆 AUTO-CLICK TEST: ON ✅");
            btnAutoClickToggle.setBackground(roundBg("#7C3AED", 14, 0, null));
        } else {
            btnAutoClickToggle.setText("👆 AUTO-CLICK TEST: OFF");
            btnAutoClickToggle.setBackground(roundBg("#334155", 14, 0, null));
        }

        clickResultTxt.setText(AdbManager.getLastClickStatus());

        scannedListContainer.removeAllViews();
        List<String> orders = AdbManager.getScannedOrders();
        if (orders.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("📭 இன்னும் ஆர்டர் ஸ்கேன் ஆகவில்லை.\n'▶ START SCANNING' அழுத்தி Porter / Ola / Uber / Rapido திறந்து பாருங்கள்.");
            empty.setTextColor(Color.parseColor("#94A3B8"));
            empty.setTextSize(12f);
            empty.setPadding(dp(6), dp(10), dp(6), dp(10));
            scannedListContainer.addView(empty);
        } else {
            for (int i = 0; i < orders.size(); i++) {
                TextView card = new TextView(this);
                card.setText(orders.get(i));
                card.setTextColor(Color.parseColor("#E2E8F0"));
                card.setTextSize(11.5f);
                card.setBackground(roundBg("#050A18", 12, 1, "#10B981"));
                card.setPadding(dp(10), dp(10), dp(10), dp(10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                );
                lp.bottomMargin = dp(8);
                card.setLayoutParams(lp);
                scannedListContainer.addView(card);
            }
        }
    }
}
