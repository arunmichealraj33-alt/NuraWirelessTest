package com.nura.wirelesstest;

import android.app.Activity;
import android.content.Intent;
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
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private TextView statusBanner;
    private TextView permStatusTxt;
    private TextView logTextView;
    private EditText codeInput;
    private EditText xInput;
    private EditText yInput;
    private Handler mainHandler;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mainHandler = new Handler(Looper.getMainLooper());

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
                }
            } catch (Exception ignored) {}
        }

        buildUi();

        AdbManager.setLogListener(new AdbManager.LogListener() {
            @Override
            public void onLogUpdated() {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        refreshStatusAndLogs();
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatusAndLogs();
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable boxBg(String fillHex, int radiusDp, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private Button makeBtn(String label, String bgHex, String textHex) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(textHex));
        b.setTextSize(13f);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackground(boxBg(bgHex, 12, null));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)
        );
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(boxBg("#131D31", 16, "#1E293B"));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private void buildUi() {
        ScrollView rootScroll = new ScrollView(this);
        rootScroll.setBackgroundColor(Color.parseColor("#0B0F19"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(24));
        rootScroll.addView(root);

        // Title
        TextView title = new TextView(this);
        title.setText("⚡ NURA WIRELESS ADB TEST");
        title.setTextColor(Color.parseColor("#38BDF8"));
        title.setTextSize(18f);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Built-in Shizuku Alternative (Auto-Read Code + Real Touch)");
        sub.setTextColor(Color.parseColor("#94A3B8"));
        sub.setTextSize(11f);
        sub.setPadding(0, dp(2), 0, dp(12));
        root.addView(sub);

        // Status Card
        LinearLayout statusCard = makeCard();
        statusBanner = new TextView(this);
        statusBanner.setText("Status: Checking...");
        statusBanner.setTextSize(15f);
        statusBanner.setTypeface(null, Typeface.BOLD);
        statusCard.addView(statusBanner);

        permStatusTxt = new TextView(this);
        permStatusTxt.setTextSize(12f);
        permStatusTxt.setTextColor(Color.parseColor("#CBD5E1"));
        permStatusTxt.setPadding(0, dp(6), 0, 0);
        statusCard.addView(permStatusTxt);
        root.addView(statusCard);

        // Step 1 Card: Guide Permissions
        LinearLayout permCard = makeCard();
        TextView pTitle = new TextView(this);
        pTitle.setText("1️⃣ Auto-Guide & Auto-Code Reader Permissions");
        pTitle.setTextColor(Color.WHITE);
        pTitle.setTextSize(14f);
        pTitle.setTypeface(null, Typeface.BOLD);
        permCard.addView(pTitle);

        Button btnOvl = makeBtn("Enable Overlay (பச்சை பாக்ஸ் வழிகாட்டி)", "#0284C7", "#FFFFFF");
        btnOvl.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                }
            }
        });
        permCard.addView(btnOvl);

        Button btnAcc = makeBtn("Enable Accessibility (Auto Code Reader)", "#059669", "#FFFFFF");
        btnAcc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        permCard.addView(btnAcc);
        root.addView(permCard);

        // Step 2 Card: Wireless Debugging & Pairing
        LinearLayout pairCard = makeCard();
        TextView wTitle = new TextView(this);
        wTitle.setText("2️⃣ Wireless Debugging Pair & Connect");
        wTitle.setTextColor(Color.WHITE);
        wTitle.setTextSize(14f);
        wTitle.setTypeface(null, Typeface.BOLD);
        pairCard.addView(wTitle);

        TextView wHint = new TextView(this);
        wHint.setText("கீழே உள்ள பட்டனை அழுத்தி 'Wireless debugging' -> 'Pair device with pairing code' அழுத்துங்க. 6-நம்பர் கோட் வந்ததும் ஆட்டோமேட்டிக்கா Pair ஆகும்! (அல்லது Notification-லேயே கோட் டைப் செய்யலாம்).");
        wHint.setTextColor(Color.parseColor("#94A3B8"));
        wHint.setTextSize(11f);
        wHint.setPadding(0, dp(4), 0, dp(4));
        pairCard.addView(wHint);

        Button btnAboutPhone = makeBtn("📱 ABOUT PHONE (Developer Options ON பண்ண)", "#334155", "#FFFFFF");
        btnAboutPhone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
        pairCard.addView(btnAboutPhone);

        Button btnOpenDev = makeBtn("🚀 OPEN WIRELESS DEBUGGING SETTINGS", "#7C3AED", "#FFFFFF");
        btnOpenDev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PairingReceiver.showPairingInputNotification(MainActivity.this);
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "முதலில் About Phone-ல் Build Number 7 முறை தொடுங்க!", Toast.LENGTH_LONG).show();
                    try {
                        startActivity(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
                    } catch (Exception e2) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                }
            }
        });
        pairCard.addView(btnOpenDev);

        Button btnConnect = makeBtn("🔗 CONNECT NOW (Already Paired)", "#0284C7", "#FFFFFF");
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectInBg();
            }
        });
        pairCard.addView(btnConnect);

        codeInput = new EditText(this);
        codeInput.setHint("Manual 6-Digit Code (தேவைப்பட்டால் மட்டும்)");
        codeInput.setHintTextColor(Color.parseColor("#64748B"));
        codeInput.setTextColor(Color.WHITE);
        codeInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeInput.setBackground(boxBg("#070B13", 10, "#1E293B"));
        codeInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        ciLp.topMargin = dp(10);
        codeInput.setLayoutParams(ciLp);
        pairCard.addView(codeInput);

        Button btnManualPair = makeBtn("PAIR WITH CODE (mDNS)", "#D97706", "#FFFFFF");
        btnManualPair.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String code = codeInput.getText().toString().trim();
                if (code.length() != 6) {
                    Toast.makeText(MainActivity.this, "6-நம்பர் கோட் தேவை!", Toast.LENGTH_SHORT).show();
                    return;
                }
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            AdbManager adb = AdbManager.getInstance(MainActivity.this);
                            if (adb.discoverAndPair(code)) {
                                Thread.sleep(500);
                                adb.connectAutoTls();
                            }
                        } catch (final Exception e) {
                            AdbManager.log("❌ Manual Pair Error: " + e.getMessage());
                        }
                    }
                }).start();
            }
        });
        pairCard.addView(btnManualPair);
        root.addView(pairCard);

        // Step 3 Card: Test Hardware Tap & Shell
        LinearLayout testCard = makeCard();
        TextView tTitle = new TextView(this);
        tTitle.setText("3️⃣ Real Hardware Touch Test (Ola / Uber / Porter)");
        tTitle.setTextColor(Color.WHITE);
        tTitle.setTextSize(14f);
        tTitle.setTypeface(null, Typeface.BOLD);
        testCard.addView(tTitle);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int defX = dm.widthPixels / 2;
        int defY = (int) (dm.heightPixels * 0.82f);

        LinearLayout xyRow = new LinearLayout(this);
        xyRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        rowLp.topMargin = dp(8);
        xyRow.setLayoutParams(rowLp);

        xInput = new EditText(this);
        xInput.setText(String.valueOf(defX));
        xInput.setHint("X");
        xInput.setTextColor(Color.WHITE);
        xInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        xInput.setBackground(boxBg("#070B13", 10, "#1E293B"));
        xInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams xLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        xLp.rightMargin = dp(6);
        xInput.setLayoutParams(xLp);
        xyRow.addView(xInput);

        yInput = new EditText(this);
        yInput.setText(String.valueOf(defY));
        yInput.setHint("Y");
        yInput.setTextColor(Color.WHITE);
        yInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        yInput.setBackground(boxBg("#070B13", 10, "#1E293B"));
        yInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams yLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        yInput.setLayoutParams(yLp);
        xyRow.addView(yInput);
        testCard.addView(xyRow);

        Button btnTestShell = makeBtn("🖥 TEST SHELL (whoami / id)", "#0F766E", "#FFFFFF");
        btnTestShell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            String out = AdbManager.getInstance(MainActivity.this).runShellCommand("id");
                            AdbManager.log("Shell Output: " + out);
                        } catch (Exception e) {
                            AdbManager.log("❌ Shell Test Error: " + e.getMessage());
                        }
                    }
                }).start();
            }
        });
        testCard.addView(btnTestShell);

        Button btnTestTap = makeBtn("👆 TEST HARDWARE TAP IN 5 SEC", "#10B981", "#030712");
        btnTestTap.setOnClickListener(new View.OnClickListener() {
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
                Toast.makeText(MainActivity.this, "⏳ 5 வினாடியில் (" + tx + ", " + ty + ") இடத்தில் டச் ஆகும்! இப்போ Ola/Uber திறங்க...", Toast.LENGTH_LONG).show();
                AdbManager.log("⏳ 5s countdown started for tap (" + tx + ", " + ty + ")");

                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    AdbManager.getInstance(MainActivity.this).sendHardwareTap(tx, ty);
                                } catch (final Exception e) {
                                    AdbManager.log("❌ Tap Error: " + e.getMessage());
                                }
                            }
                        }).start();
                    }
                }, 5000);
            }
        });
        testCard.addView(btnTestTap);
        root.addView(testCard);

        // Live Log Card
        LinearLayout logCard = makeCard();
        TextView lTitle = new TextView(this);
        lTitle.setText("📜 Live Logs");
        lTitle.setTextColor(Color.parseColor("#FBBF24"));
        lTitle.setTextSize(13f);
        lTitle.setTypeface(null, Typeface.BOLD);
        logCard.addView(lTitle);

        logTextView = new TextView(this);
        logTextView.setTextColor(Color.parseColor("#E2E8F0"));
        logTextView.setTextSize(11f);
        logTextView.setTypeface(Typeface.MONOSPACE);
        logTextView.setPadding(0, dp(6), 0, 0);
        logCard.addView(logTextView);
        root.addView(logCard);

        setContentView(rootScroll);
    }

    private void connectInBg() {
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

    private void refreshStatusAndLogs() {
        boolean hasOvl = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean hasAcc = GuideAccessibilityService.isServiceConnected;
        boolean adbConnected = false;
        try {
            adbConnected = AdbManager.getInstance(this).isConnected();
        } catch (Exception ignored) {}

        if (adbConnected) {
            statusBanner.setText("Wireless ADB: CONNECTED ✅");
            statusBanner.setTextColor(Color.parseColor("#10B981"));
        } else {
            statusBanner.setText("Wireless ADB: NOT CONNECTED ❌");
            statusBanner.setTextColor(Color.parseColor("#F43F5E"));
        }

        permStatusTxt.setText(
                "Overlay (பச்சை பாக்ஸ்): " + (hasOvl ? "ON ✅" : "OFF ❌")
                        + "   |   Accessibility: " + (hasAcc ? "ON ✅" : "OFF ❌")
        );

        String logs = AdbManager.getAllLogsText();
        logTextView.setText(logs.isEmpty() ? "Ready. Enable permissions & open Wireless Debugging." : logs);
    }
}
