package com.nura.wirelesstest;

import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

public class ShellTouchServer {

    public static final int PORT = 28491;
    public static final String PONG_VERSION = "PONG_V2";

    private static Object inputManagerInstance;
    private static Method injectMethod;
    private static Method setDisplayIdMethod;

    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper();
        } catch (Throwable ignored) {}

        initInputManager();

        try {
            ServerSocket server = new ServerSocket(PORT, 5, InetAddress.getByName("127.0.0.1"));
            server.setReuseAddress(true);

            while (true) {
                Socket client = null;
                try {
                    client = server.accept();
                    BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), "UTF-8"));
                    PrintWriter pw = new PrintWriter(client.getOutputStream(), true);
                    String line = br.readLine();
                    if (line != null) {
                        line = line.trim();
                        if (line.equals("PING")) {
                            pw.println(PONG_VERSION);
                        } else if (line.startsWith("TAP ")) {
                            String[] parts = line.split("\\s+");
                            if (parts.length >= 3) {
                                int x = Integer.parseInt(parts[1]);
                                int y = Integer.parseInt(parts[2]);
                                String res = performTap(x, y);
                                pw.println(res);
                            } else {
                                pw.println("ERR_ARGS");
                            }
                        } else if (line.equals("EXIT")) {
                            pw.println("BYE");
                            client.close();
                            break;
                        } else {
                            pw.println("UNKNOWN");
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    try {
                        if (client != null) client.close();
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void initInputManager() {
        try {
            Class<?> imClass = Class.forName("android.hardware.input.InputManager");
            Method getInstance = imClass.getMethod("getInstance");
            inputManagerInstance = getInstance.invoke(null);
            injectMethod = imClass.getMethod("injectInputEvent", InputEvent.class, int.class);
        } catch (Throwable ignored) {
            inputManagerInstance = null;
            injectMethod = null;
        }
        try {
            setDisplayIdMethod = MotionEvent.class.getMethod("setDisplayId", int.class);
        } catch (Throwable ignored) {
            setDisplayIdMethod = null;
        }
    }

    private static MotionEvent buildFingerEvent(long downTime, long eventTime, int action, int x, int y) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
        props[0] = new MotionEvent.PointerProperties();
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;

        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
        coords[0] = new MotionEvent.PointerCoords();
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = 1.0f;
        coords[0].size = 1.0f;

        MotionEvent ev = MotionEvent.obtain(
                downTime,
                eventTime,
                action,
                1,
                props,
                coords,
                0,
                0,
                1.0f,
                1.0f,
                0,
                0,
                InputDevice.SOURCE_TOUCHSCREEN,
                0
        );
        if (setDisplayIdMethod != null && ev != null) {
            try {
                setDisplayIdMethod.invoke(ev, 0);
            } catch (Throwable ignored) {}
        }
        return ev;
    }

    private static String performTap(int x, int y) {
        if (inputManagerInstance != null && injectMethod != null) {
            try {
                long downTime = SystemClock.uptimeMillis();
                MotionEvent down = buildFingerEvent(downTime, downTime, MotionEvent.ACTION_DOWN, x, y);
                Boolean ok1 = (Boolean) injectMethod.invoke(inputManagerInstance, down, 2);
                down.recycle();

                Thread.sleep(60);

                long upTime = SystemClock.uptimeMillis();
                MotionEvent up = buildFingerEvent(downTime, upTime, MotionEvent.ACTION_UP, x, y);
                Boolean ok2 = (Boolean) injectMethod.invoke(inputManagerInstance, up, 2);
                up.recycle();

                if (Boolean.TRUE.equals(ok1) && Boolean.TRUE.equals(ok2)) {
                    return "OK_FINGER";
                }
            } catch (Throwable ignored) {}
        }

        try {
            Process p = Runtime.getRuntime().exec(new String[]{"input", "tap", String.valueOf(x), String.valueOf(y)});
            int exit = p.waitFor();
            if (exit == 0) return "OK_INPUT_CMD";
            return "ERR_EXIT_" + exit;
        } catch (Throwable e) {
            return "ERR_" + e.getMessage();
        }
    }
}
