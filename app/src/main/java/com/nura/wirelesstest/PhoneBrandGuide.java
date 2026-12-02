package com.nura.wirelesstest;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import java.util.Locale;

public class PhoneBrandGuide {

    public static final String BRAND_VIVO = "VIVO";
    public static final String BRAND_XIAOMI = "XIAOMI";
    public static final String BRAND_OPPO = "OPPO";
    public static final String BRAND_SAMSUNG = "SAMSUNG";
    public static final String BRAND_STOCK = "STOCK";

    public static final String[] ALL_KEYS = new String[] {
            BRAND_VIVO, BRAND_XIAOMI, BRAND_OPPO, BRAND_SAMSUNG, BRAND_STOCK
    };

    public static String detectBrandKey() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("vivo") || m.contains("iqoo")) return BRAND_VIVO;
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return BRAND_XIAOMI;
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus") || m.contains("oplus")) return BRAND_OPPO;
        if (m.contains("samsung")) return BRAND_SAMSUNG;
        return BRAND_STOCK;
    }

    public static String getAutoDetectedDeviceLabel() {
        String mfg = Build.MANUFACTURER != null ? Build.MANUFACTURER.trim() : "Android";
        if (!mfg.isEmpty()) {
            mfg = mfg.substring(0, 1).toUpperCase(Locale.ROOT) + mfg.substring(1);
        }
        String model = Build.MODEL != null ? Build.MODEL.trim() : "";
        String deviceName = model.toLowerCase(Locale.ROOT).startsWith(mfg.toLowerCase(Locale.ROOT))
                ? model
                : (mfg + " " + model).trim();
        String ver = Build.VERSION.RELEASE != null ? Build.VERSION.RELEASE : "";
        return deviceName + " • Android " + ver;
    }

    public static String getBrandDisplayName(String key) {
        if (BRAND_VIVO.equals(key)) return "Vivo / iQOO (FuntouchOS)";
        if (BRAND_XIAOMI.equals(key)) return "Xiaomi / Redmi / Poco";
        if (BRAND_OPPO.equals(key)) return "Oppo / Realme / OnePlus";
        if (BRAND_SAMSUNG.equals(key)) return "Samsung (One UI)";
        return "Motorola / Pixel / Nothing";
    }

    public static String getDevOptionsSubtitle(String key) {
        if (BRAND_VIVO.equals(key)) {
            return "Settings → About phone → Software info\nTap 'Build number' 7 times";
        }
        if (BRAND_XIAOMI.equals(key)) {
            return "Settings → About phone\nTap 'MIUI / OS version' 7 times";
        }
        if (BRAND_OPPO.equals(key)) {
            return "Settings → About device → Version\nTap 'Build number' 7 times";
        }
        if (BRAND_SAMSUNG.equals(key)) {
            return "Settings → About phone → Software info\nTap 'Build number' 7 times";
        }
        return "Settings → About phone\nTap 'Build number' 7 times";
    }

    public static String getUsbSecuritySubtitle(String key) {
        if (BRAND_VIVO.equals(key)) {
            return "System management → Developer options\nTurn ON 'USB debugging'";
        }
        if (BRAND_XIAOMI.equals(key)) {
            return "Additional settings → Developer options\nON 'USB debugging' + 'USB debugging (Security)'";
        }
        if (BRAND_OPPO.equals(key)) {
            return "Additional settings → Developer options\nON 'USB debugging' + 'Disable permission monitoring'";
        }
        if (BRAND_SAMSUNG.equals(key)) {
            return "Settings (Bottom) → Developer options\nTurn ON 'USB debugging'";
        }
        return "Settings → System → Developer options\nTurn ON 'USB debugging'";
    }

    public static String getWirelessSubtitle(String key) {
        if (BRAND_VIVO.equals(key)) {
            return "Developer options → Turn ON 'Wireless debugging'\nTap inside → 'Pair device with pairing code' (No PC)";
        }
        if (BRAND_XIAOMI.equals(key)) {
            return "Developer options → Turn ON 'Wireless debugging'\nAllow Wi-Fi → Tap 'Pair with pairing code' (No PC)";
        }
        if (BRAND_OPPO.equals(key)) {
            return "Developer options → Turn ON 'Wireless debugging'\nTap inside → 'Pair device with pairing code' (No PC)";
        }
        return "Developer options → Turn ON 'Wireless debugging'\nTap 'Pair device with pairing code' (No PC)";
    }

    public static boolean isDeveloperOptionsEnabled(Context ctx) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isUsbDebuggingEnabled(Context ctx) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        } catch (Exception e) {
            return false;
        }
    }
}
