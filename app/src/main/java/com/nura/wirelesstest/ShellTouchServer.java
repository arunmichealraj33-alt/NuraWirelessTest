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

    private static Object inputManagerInstance;
    private static Method injectMethod;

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
                            pw.println("PONG");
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
    }

    private static String performTap(int x, int y) {
        if (inputManagerInstance != null && injectMethod != null) {
            try {
                long downTime = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
                down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                Boolean ok1 = (Boolean) injectMethod.invoke(inputManagerInstance, down, 0);
                down.recycle();

                Thread.sleep(40);

                long upTime = SystemClock.uptimeMillis();
                MotionEvent up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0);
                up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                Boolean ok2 = (Boolean) injectMethod.invoke(inputManagerInstance, up, 0);
                up.recycle();

                if (Boolean.TRUE.equals(ok1) && Boolean.TRUE.equals(ok2)) {
                    return "OK_INPUTMGR";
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
