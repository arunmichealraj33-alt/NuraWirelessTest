package com.nura.wirelesstest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

public class PairingReceiver extends BroadcastReceiver {

    public static final String CHANNEL_ID = "nura_adb_pairing_channel";
    public static final int NOTIF_ID = 3001;
    public static final String KEY_PAIRING_CODE = "key_pairing_code";

    public static void showPairingInputNotification(Context context) {
        if (context == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Wireless Pairing Input",
                        NotificationManager.IMPORTANCE_HIGH
                );
                ch.setDescription("Enter 6-digit Wireless Debugging pairing code");
                nm.createNotificationChannel(ch);
            }

            RemoteInput remoteInput = new RemoteInput.Builder(KEY_PAIRING_CODE)
                    .setLabel("6-Digit Pairing Code")
                    .build();

            Intent replyIntent = new Intent(context, PairingReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent replyPendingIntent = PendingIntent.getBroadcast(context, 10, replyIntent, flags);

            Notification.Action action = new Notification.Action.Builder(
                    android.R.drawable.ic_menu_send,
                    "ENTER CODE",
                    replyPendingIntent
            ).addRemoteInput(remoteInput).build();

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new Notification.Builder(context, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context);
                builder.setPriority(Notification.PRIORITY_HIGH);
            }

            builder.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                   .setContentTitle("⚡ Nura Wireless Pairing Ready")
                   .setContentText("Auto-Pair ஆகலன்னா இங்கேயே 6-நம்பர் கோட் டைப் பண்ணுங்க")
                   .addAction(action)
                   .setOngoing(false);

            nm.notify(NOTIF_ID, builder.build());
        } catch (Exception ignored) {}
    }

    public static void showStatusNotification(Context context, String title, String text) {
        if (context == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new Notification.Builder(context, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(context);
            }
            builder.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                   .setContentTitle(title)
                   .setContentText(text)
                   .setAutoCancel(true);
            nm.notify(NOTIF_ID, builder.build());
        } catch (Exception ignored) {}
    }

    public static void cancelNotification(Context context) {
        if (context == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Exception ignored) {}
    }

    @Override
    public void onReceive(final Context context, Intent intent) {
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        if (results == null) return;

        CharSequence seq = results.getCharSequence(KEY_PAIRING_CODE);
        final String code = seq != null ? seq.toString().replaceAll("[^0-9]", "") : "";

        if (code.length() != 6) {
            Toast.makeText(context, "⚠️ சரியான 6-நம்பர் கோட் டைப் செய்யவும்!", Toast.LENGTH_SHORT).show();
            showPairingInputNotification(context);
            return;
        }

        final PendingResult pending = goAsync();
        final Handler handler = new Handler(Looper.getMainLooper());
        showStatusNotification(context, "⏳ Pairing (" + code + ")...", "Wireless ADB இணைக்கப்படுகிறது...");

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    AdbManager adb = AdbManager.getInstance(context);
                    boolean paired = adb.discoverAndPair(code);
                    if (paired) {
                        Thread.sleep(500);
                        boolean connected = adb.connectAutoTls();
                        if (connected) {
                            showStatusNotification(context, "✅ Wireless ADB Connected!", "இப்போ Nura ஆப்புக்குத் திரும்பி டெஸ்ட் செய்யுங்கள்!");
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    Toast.makeText(context, "✅ Paired & Connected!", Toast.LENGTH_LONG).show();
                                }
                            });
                        } else {
                            showStatusNotification(context, "✅ Paired!", "ஆப்பில் போய் CONNECT NOW அழுத்துங்க.");
                        }
                    } else {
                        showPairingInputNotification(context);
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(context, "❌ Pair ஆகவில்லை! கோட் சரிபார்க்கவும்.", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                } catch (final Exception e) {
                    AdbManager.log("❌ Notif Pair Error: " + e.getMessage());
                    showPairingInputNotification(context);
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(context, "❌ Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    });
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}
