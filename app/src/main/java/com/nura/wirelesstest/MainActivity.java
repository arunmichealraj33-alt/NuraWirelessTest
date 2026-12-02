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
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "NURA_WIRELESS_PREFS";
    private static final String KEY_BRAND = "selected_brand_key";

    private Handler mainHandler;
    private SharedPreferences prefs;
    private String selectedBrandKey;
    private boolean isManualBrand = false;

    // Two Pages
    private ScrollView wizardScroll;
    private ScrollView testScroll;

    // Wizard Views
    private TextView deviceBadgeTxt;
    private TextView[] stepSubViews = new TextView[5];
    private TextView[] stepTickViews = new TextView[5];
    private LinearLayout[] stepCardViews = new LinearLayout[5];
    private LinearLayout setupBannerBox;
    private TextView setupBannerTick;
    private TextView setupBannerTitle;
    private TextView setupBannerSub;

    // Test Page Views
    private TextView testStatusTxt;
    private TextView logTextView;
    private Button btnSpyToggle;
    private EditText xInput;
    private EditText yInput;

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
            } catch (Exception ignored) {}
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
        refreshAllStates();
        // ஏற்கனவே Pair ஆகியிருந்தால் பின்னணியில் தானாக Connect ஆக முயற்சி செய்யும்
        if (AdbManager.isPairedOnce(this)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager adb = AdbManager.getInstance(MainActivity.this);
                        if (!adb.isConnected()) {
                            adb.connectAutoTls();
                        }
                    } catch (Exception ignored) {}
                }
            }).start();
        }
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
        testScroll = buildTestPage();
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
        dpLp.bottomMargin = dp(12);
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
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)
        );
        btnChangeBrand.setLayoutParams(cbLp);
        btnChangeBrand.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showBrandPickerDialog();
            }
        });
        devicePill.addView(btnChangeBrand);
        container.addView(devicePill);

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
            card.setPadding(dp(12), dp(11), dp(12), dp(11));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cLp.bottomMargin = dp(9);
            card.setLayoutParams(cLp);

            // Number Circle
            TextView numBadge = new TextView(this);
            numBadge.setText(String.valueOf(i + 1));
            numBadge.setTextColor(Color.WHITE);
            numBadge.setTextSize(15f);
            numBadge.setTypeface(null, Typeface.BOLD);
            numBadge.setGravity(Gravity.CENTER);
            numBadge.setBackground(roundBg("#0284C7", 18, 1, "#38BDF8"));
            LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(dp(34), dp(34));
            numBadge.setLayoutParams(nbLp);
            card.addView(numBadge);

            // Title + Subtitle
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

            // Right Status Circle (✓ or !)
            TextView tickView = new TextView(this);
            tickView.setText("!");
            tickView.setTextColor(Color.WHITE);
            tickView.setTextSize(14f);
            tickView.setTypeface(null, Typeface.BOLD);
            tickView.setGravity(Gravity.CENTER);
            tickView.setBackground(roundBg("#DC2626", 16, 1, "#FCA5A5"));
            tickView.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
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

        // Setup Complete Banner
        setupBannerBox = new LinearLayout(this);
        setupBannerBox.setOrientation(LinearLayout.HORIZONTAL);
        setupBannerBox.setGravity(Gravity.CENTER_VERTICAL);
        setupBannerBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        sbLp.topMargin = dp(4);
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
        setupBannerTitle.setTextSize(17f);
        setupBannerTitle.setTypeface(null, Typeface.BOLD);
        sbTextCol.addView(setupBannerTitle);

        setupBannerSub = new TextView(this);
        setupBannerSub.setTextColor(Color.parseColor("#ECFDF5"));
        setupBannerSub.setTextSize(11f);
        sbTextCol.addView(setupBannerSub);
        setupBannerBox.addView(sbTextCol);
        container.addView(setupBannerBox);

        // Bottom Row: Back & Next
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
        btnNext.setText("Next (Test) →");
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
                refreshAllStates();
            }
        });
        bottomRow.addView(btnNext);
        container.addView(bottomRow);

        return scroll;
    }

    private ScrollView buildTestPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(14), dp(14), dp(14), dp(24));
        scroll.addView(container);

        TextView title = new TextView(this);
        title.setText("⚡ Real Touch & Order Spy Test");
        title.setTextColor(Color.parseColor("#38BDF8"));
        title.setTextSize(18f);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        testStatusTxt = new TextView(this);
        testStatusTxt.setTextSize(14f);
        testStatusTxt.setTypeface(null, Typeface.BOLD);
        testStatusTxt.setPadding(dp(12), dp(12), dp(12), dp(12));
        testStatusTxt.setBackground(roundBg("#0D1B36", 14, 1, "#1E293B"));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        stLp.topMargin = dp(10);
        stLp.bottomMargin = dp(12);
        testStatusTxt.setLayoutParams(stLp);
        container.addView(testStatusTxt);

        // Touch Test Card
        LinearLayout touchCard = new LinearLayout(this);
        touchCard.setOrientation(LinearLayout.VERTICAL);
        touchCard.setBackground(roundBg("#0D1B36", 16, 1, "#1D4ED8"));
        touchCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tcLp.bottomMargin = dp(12);
        touchCard.setLayoutParams(tcLp);

        TextView tcTitle = new TextView(this);
        tcTitle.setText("1️⃣ Wireless ADB Shell & Touch Test");
        tcTitle.setTextColor(Color.WHITE);
        tcTitle.setTextSize(14f);
        tcTitle.setTypeface(null, Typeface.BOLD);
        touchCard.addView(tcTitle);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        final int defX = dm.widthPixels / 2;
        final int defY = (int) (dm.heightPixels * 0.82f);

        LinearLayout xyRow = new LinearLayout(this);
        xyRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams xyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        xyLp.topMargin = dp(8);
        xyRow.setLayoutParams(xyLp);

        xInput = new EditText(this);
        xInput.setText(String.valueOf(defX));
        xInput.setTextColor(Color.WHITE);
        xInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        xInput.setBackground(roundBg("#050A18", 10, 1, "#1E293B"));
        xInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams xLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        xLp.rightMargin = dp(6);
        xInput.setLayoutParams(xLp);
        xyRow.addView(xInput);

        yInput = new EditText(this);
        yInput.setText(String.valueOf(defY));
        yInput.setTextColor(Color.WHITE);
        yInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        yInput.setBackground(roundBg("#050A18", 10, 1, "#1E293B"));
        yInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        yInput.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        xyRow.addView(yInput);
        touchCard.addView(xyRow);

        Button btnShell = makeTestBtn("🖥 TEST SHELL (whoami / id)", "#0F766E", "#FFFFFF");
        btnShell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            String out = AdbManager.getInstance(MainActivity.this).runShellCommand("id");
                            AdbManager.log("Shell Output: " + out);
                        } catch (Exception e) {
                            AdbManager.log("❌ Shell Error: " + e.getMessage());
                        }
                    }
                }).start();
            }
        });
        touchCard.addView(btnShell);

        Button btnTap = makeTestBtn("👆 TEST HARDWARE TAP IN 5 SEC", "#10B981", "#030712");
        btnTap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int x = defX;
                int y = defY;
                try {
                    x = Integer.parseInt(xInput.getText().toString().trim());
                    y = Integer.parseInt(yInput.getText().toString().trim());
                } catch (Exception ignored) {}

                final int tx = x;
                final int ty = y;
                Toast.makeText(MainActivity.this, "⏳ 5 வினாடியில் (" + tx + ", " + ty + ") டச் ஆகும்! Porter/Ola திறங்க...", Toast.LENGTH_LONG).show();
                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    AdbManager.getInstance(MainActivity.this).sendHardwareTap(tx, ty);
                                } catch (Exception e) {
                                    AdbManager.log("❌ Tap Error: " + e.getMessage());
                                }
                            }
                        }).start();
                    }
                }, 5000);
            }
        });
        touchCard.addView(btnTap);
        container.addView(touchCard);

        // Order Spy Card
        LinearLayout spyCard = new LinearLayout(this);
        spyCard.setOrientation(LinearLayout.VERTICAL);
        spyCard.setBackground(roundBg("#0D1B36", 16, 1, "#7C3AED"));
        spyCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        scLp.bottomMargin = dp(12);
        spyCard.setLayoutParams(scLp);

        TextView spTitle = new TextView(this);
        spTitle.setText("2️⃣ Order Scanner Spy (Ola / Uber / Porter)");
        spTitle.setTextColor(Color.WHITE);
        spTitle.setTextSize(14f);
        spTitle.setTypeface(null, Typeface.BOLD);
        spyCard.addView(spTitle);

        TextView spDesc = new TextView(this);
        spDesc.setText("இதை ON பண்ணிட்டு Porter/Ola/Uber திறந்தால், ஆர்டர் Accept/Match பட்டன் பெயர் மற்றும் (X,Y) இடம் கீழே Log-ல் பதிவாகும்.");
        spDesc.setTextColor(Color.parseColor("#CBD5E1"));
        spDesc.setTextSize(11f);
        spDesc.setPadding(0, dp(4), 0, dp(4));
        spyCard.addView(spDesc);

        btnSpyToggle = makeTestBtn("🔍 ORDER SPY: OFF", "#334155", "#FFFFFF");
        btnSpyToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                GuideAccessibilityService.orderSpyEnabled = !GuideAccessibilityService.orderSpyEnabled;
                refreshAllStates();
            }
        });
        spyCard.addView(btnSpyToggle);
        container.addView(spyCard);

        // Log Box
        LinearLayout logCard = new LinearLayout(this);
        logCard.setOrientation(LinearLayout.VERTICAL);
        logCard.setBackground(roundBg("#0D1B36", 16, 1, "#1E293B"));
        logCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lcLp.bottomMargin = dp(12);
        logCard.setLayoutParams(lcLp);

        TextView lTitle = new TextView(this);
        lTitle.setText("📜 Logs");
        lTitle.setTextColor(Color.parseColor("#FACC15"));
        lTitle.setTextSize(13f);
        lTitle.setTypeface(null, Typeface.BOLD);
        logCard.addView(lTitle);

        logTextView = new TextView(this);
        logTextView.setTextColor(Color.parseColor("#E2E8F0"));
        logTextView.setTextSize(11f);
        logTextView.setTypeface(Typeface.MONOSPACE);
        logTextView.setPadding(0, dp(6), 0, 0);
        logCard.addView(logTextView);
        container.addView(logCard);

        Button btnBackWizard = makeTestBtn("← Back to Setup Wizard", "#0284C7", "#FFFFFF");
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

    private Button makeTestBtn(String label, String bgHex, String textHex) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(textHex));
        b.setTextSize(13f);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackground(roundBg(bgHex, 12, 0, null));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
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
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                startActivity(i);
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
                Toast.makeText(this, "✅ Developer Options ஏற்கனவே ON ஆக உள்ளது!", Toast.LENGTH_SHORT).show();
                openDeveloperSettingsSafe();
            }
        } else if (stepIndex == 2) {
            openDeveloperSettingsSafe();
        } else if (stepIndex == 3) {
            PairingReceiver.showPairingInputNotification(this);
            openDeveloperSettingsSafe();
        } else if (stepIndex == 4) {
            Toast.makeText(this, "⏳ Connecting Wireless ADB...", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AdbManager.getInstance(MainActivity.this).connectAutoTls();
                    } catch (Exception e) {
                        AdbManager.log("❌ Connect Error: " + e.getMessage());
                    }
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
        boolean adbConnected = false;
        try {
            adbConnected = AdbManager.getInstance(this).isConnected();
        } catch (Exception ignored) {}
        boolean step4Done = AdbManager.isPairedOnce(this) || adbConnected;
        boolean step5Done = adbConnected;

        stepSubViews[0].setText("Overlay: " + (hasOvl ? "ON ✓" : "Tap to allow") + "  |  Accessibility: " + (hasAcc ? "ON ✓" : "Tap to allow"));
        stepSubViews[1].setText(PhoneBrandGuide.getDevOptionsSubtitle(selectedBrandKey));
        stepSubViews[2].setText(PhoneBrandGuide.getUsbSecuritySubtitle(selectedBrandKey));
        stepSubViews[3].setText(PhoneBrandGuide.getWirelessSubtitle(selectedBrandKey));
        stepSubViews[4].setText(step5Done ? "Wireless ADB Connected • Real Touch Ready" : "Tap here after Pairing to Connect ADB");

        boolean[] doneStates = new boolean[] { step1Done, step2Done, step3Done, step4Done, step5Done };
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

        boolean allDone = step1Done && step2Done && step3Done && step4Done && step5Done;
        if (allDone) {
            setupBannerBox.setBackground(roundBg("#059669", 20, 2, "#6EE7B7"));
            setupBannerTick.setText("✓");
            setupBannerTick.setTextColor(Color.parseColor("#059669"));
            setupBannerTitle.setText("Setup Complete!");
            setupBannerSub.setText("Nura Auto Clicker is ready to use");
        } else {
            setupBannerBox.setBackground(roundBg("#1E293B", 20, 1, "#38BDF8"));
            setupBannerTick.setText("⏳");
            setupBannerTick.setTextColor(Color.parseColor("#0284C7"));
            setupBannerTitle.setText("Setup In Progress");
            setupBannerSub.setText("சிவப்பு '→' உள்ள ஸ்டெப்பைத் தொட்டு ON செய்யவும்");
        }

        // Test Page Updates
        if (adbConnected) {
            testStatusTxt.setText("Wireless ADB: CONNECTED ✅");
            testStatusTxt.setTextColor(Color.parseColor("#10B981"));
        } else {
            testStatusTxt.setText("Wireless ADB: NOT CONNECTED ❌");
            testStatusTxt.setTextColor(Color.parseColor("#F43F5E"));
        }

        if (GuideAccessibilityService.orderSpyEnabled) {
            btnSpyToggle.setText("🔍 ORDER SPY: ON ✅");
            btnSpyToggle.setBackground(roundBg("#059669", 12, 0, null));
        } else {
            btnSpyToggle.setText("🔍 ORDER SPY: OFF");
            btnSpyToggle.setBackground(roundBg("#334155", 12, 0, null));
        }

        String logs = AdbManager.getAllLogsText();
        logTextView.setText(logs.isEmpty() ? "Ready." : logs);
    }
}
