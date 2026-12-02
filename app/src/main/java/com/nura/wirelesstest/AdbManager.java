package com.nura.wirelesstest;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import androidx.annotation.NonNull;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class AdbManager extends AbsAdbConnectionManager {

    private static final String PREFS_NAME = "NURA_WIRELESS_PREFS";
    private static final String KEY_HAS_PAIRED = "has_paired_once";

    private static AdbManager instance;
    private final Context appContext;
    private PrivateKey mPrivateKey;
    private Certificate mCertificate;
    private AdbStream persistentShellStream;
    private OutputStream persistentShellOut;

    public interface LogListener {
        void onLogUpdated();
    }

    private static final List<String> LOGS = new CopyOnWriteArrayList<String>();
    private static volatile LogListener logListener;

    public static void setLogListener(LogListener listener) {
        logListener = listener;
    }

    public static void log(String msg) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LOGS.add("[" + time + "] " + msg);
        while (LOGS.size() > 60) {
            LOGS.remove(0);
        }
        LogListener l = logListener;
        if (l != null) {
            l.onLogUpdated();
        }
    }

    public static String getAllLogsText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LOGS.size(); i++) {
            sb.append(LOGS.get(i)).append("\n");
        }
        return sb.toString();
    }

    public static boolean isPairedOnce(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_HAS_PAIRED, false);
    }

    public static void setPairedOnce(Context ctx, boolean val) {
        if (ctx == null) return;
        SharedPreferences prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_HAS_PAIRED, val).apply();
        LogListener l = logListener;
        if (l != null) l.onLogUpdated();
    }

    public static synchronized AdbManager getInstance(Context ctx) throws Exception {
        if (instance == null) {
            instance = new AdbManager(ctx.getApplicationContext());
        }
        return instance;
    }

    private AdbManager(Context ctx) throws Exception {
        this.appContext = ctx;
        setApi(Build.VERSION.SDK_INT);
        loadOrCreateKeyPair();
    }

    private void loadOrCreateKeyPair() throws Exception {
        File keyFile = new File(appContext.getFilesDir(), "nura_adb_key.pk8");
        File certFile = new File(appContext.getFilesDir(), "nura_adb_cert.der");

        if (keyFile.exists() && certFile.exists()) {
            try {
                byte[] keyBytes = readAllBytes(keyFile);
                byte[] certBytes = readAllBytes(certFile);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                mPrivateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                mCertificate = cf.generateCertificate(new ByteArrayInputStream(certBytes));
                return;
            } catch (Exception ignored) {}
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, SecureRandom.getInstance("SHA1PRNG"));
        KeyPair kp = kpg.generateKeyPair();
        mPrivateKey = kp.getPrivate();

        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 24L * 60 * 60 * 1000);
        Date notAfter = new Date(now + 3650L * 24 * 60 * 60 * 1000);
        X500Name subject = new X500Name("CN=NuraWirelessTest");
        BigInteger serial = new BigInteger(64, new SecureRandom());

        JcaX509v3CertificateBuilder certBuilder = new JcaX509v3CertificateBuilder(
                subject, serial, notBefore, notAfter, subject, kp.getPublic()
        );
        BouncyCastleProvider bc = new BouncyCastleProvider();
        ContentSigner signer = new JcaContentSignerBuilder("SHA512withRSA").setProvider(bc).build(mPrivateKey);
        X509CertificateHolder holder = certBuilder.build(signer);
        mCertificate = new JcaX509CertificateConverter().setProvider(bc).getCertificate(holder);

        writeAllBytes(keyFile, mPrivateKey.getEncoded());
        writeAllBytes(certFile, mCertificate.getEncoded());
    }

    private byte[] readAllBytes(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        FileInputStream fis = new FileInputStream(f);
        int read = 0;
        while (read < buf.length) {
            int n = fis.read(buf, read, buf.length - read);
            if (n == -1) break;
            read += n;
        }
        fis.close();
        return buf;
    }

    private void writeAllBytes(File f, byte[] data) throws Exception {
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(data);
        fos.flush();
        fos.close();
    }

    @NonNull
    @Override
    protected PrivateKey getPrivateKey() {
        return mPrivateKey;
    }

    @NonNull
    @Override
    protected Certificate getCertificate() {
        return mCertificate;
    }

    @NonNull
    @Override
    protected String getDeviceName() {
        return "NuraWirelessTest";
    }

    private WifiManager.MulticastLock acquireMulticastLock() {
        try {
            WifiManager wm = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                WifiManager.MulticastLock lock = wm.createMulticastLock("nura_adb_mdns");
                lock.setReferenceCounted(false);
                lock.acquire();
                return lock;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void releaseMulticastLock(WifiManager.MulticastLock lock) {
        try {
            if (lock != null && lock.isHeld()) {
                lock.release();
            }
        } catch (Exception ignored) {}
    }

    public boolean pairDirect(String host, int port, String code) throws Exception {
        log("Pairing to " + host + ":" + port + " (Code: " + code + ")...");
        boolean ok = pair(host, port, code);
        if (ok) {
            setPairedOnce(appContext, true);
        }
        log(ok ? "✅ Pairing Success!" : "❌ Pairing returned false");
        return ok;
    }

    public boolean discoverAndPair(String code) throws Exception {
        log("Searching mDNS pairing port...");
        WifiManager.MulticastLock lock = acquireMulticastLock();
        final AtomicReference<String> hostRef = new AtomicReference<String>(null);
        final AtomicInteger portRef = new AtomicInteger(-1);
        final CountDownLatch latch = new CountDownLatch(1);

        final NsdManager nsd = (NsdManager) appContext.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) {
            releaseMulticastLock(lock);
            throw new Exception("NsdManager unavailable");
        }

        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String regType) {}

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                try {
                    nsd.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                        @Override
                        public void onResolveFailed(NsdServiceInfo info, int errorCode) {}

                        @Override
                        public void onServiceResolved(NsdServiceInfo resolved) {
                            InetAddress host = resolved.getHost();
                            int port = resolved.getPort();
                            if (host != null && port > 0) {
                                hostRef.set(host.getHostAddress());
                                portRef.set(port);
                                latch.countDown();
                            }
                        }
                    });
                } catch (Exception ignored) {}
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {}

            @Override
            public void onDiscoveryStopped(String serviceType) {}

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                latch.countDown();
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
        };

        nsd.discoverServices("_adb-tls-pairing._tcp.", NsdManager.PROTOCOL_DNS_SD, listener);
        try {
            latch.await(7, TimeUnit.SECONDS);
        } finally {
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (Exception ignored) {}
            releaseMulticastLock(lock);
        }

        String host = hostRef.get();
        int port = portRef.get();
        if (host == null || port <= 0) {
            throw new Exception("Pairing mDNS port not found. Keep Pairing Dialog open!");
        }
        return pairDirect(host, port, code);
    }

    public synchronized boolean connectDirect(String host, int port) throws Exception {
        log("Direct Connecting to " + host + ":" + port + "...");
        closePersistentShell();
        boolean ok = connect(host, port);
        if (ok && isConnected()) {
            setPairedOnce(appContext, true);
        }
        log(ok && isConnected() ? "✅ Wireless ADB CONNECTED!" : "❌ Direct connect failed");
        return ok && isConnected();
    }

    public synchronized boolean connectAutoTls() throws Exception {
        log("Connecting Wireless ADB (mDNS)...");
        closePersistentShell();
        WifiManager.MulticastLock lock = acquireMulticastLock();
        boolean ok = false;
        try {
            ok = connectTls(appContext, 10000);
            if (!ok) {
                ok = autoConnect(appContext, 10000);
            }
        } finally {
            releaseMulticastLock(lock);
        }
        if (ok && isConnected()) {
            setPairedOnce(appContext, true);
        }
        log(ok && isConnected() ? "✅ Wireless ADB CONNECTED!" : "❌ Not connected yet");
        return ok && isConnected();
    }

    public synchronized String runShellCommand(String cmd) throws Exception {
        if (!isConnected()) {
            connectAutoTls();
        }
        AdbStream stream = openStream("shell:");
        OutputStream out = stream.openOutputStream();
        InputStream in = stream.openInputStream();
        String fullCmd = cmd + "\nexit\n";
        out.write(fullCmd.getBytes("UTF-8"));
        out.flush();

        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            sb.append(new String(buf, 0, n, "UTF-8"));
        }
        try {
            stream.close();
        } catch (Exception ignored) {}
        return sb.toString().trim();
    }

    public synchronized void sendHardwareTap(int x, int y) throws Exception {
        if (!isConnected()) {
            connectAutoTls();
        }
        try {
            ensurePersistentShell();
            String cmd = "input tap " + x + " " + y + "\n";
            persistentShellOut.write(cmd.getBytes("UTF-8"));
            persistentShellOut.flush();
            log("👆 Shell Tap Sent: (" + x + ", " + y + ")");
        } catch (Exception e) {
            closePersistentShell();
            ensurePersistentShell();
            String cmd = "input tap " + x + " " + y + "\n";
            persistentShellOut.write(cmd.getBytes("UTF-8"));
            persistentShellOut.flush();
            log("👆 Shell Tap Sent (Retry): (" + x + ", " + y + ")");
        }
    }

    private void ensurePersistentShell() throws Exception {
        if (persistentShellStream == null || persistentShellOut == null) {
            persistentShellStream = openStream("shell:");
            persistentShellOut = persistentShellStream.openOutputStream();
        }
    }

    private void closePersistentShell() {
        try {
            if (persistentShellOut != null) persistentShellOut.close();
        } catch (Exception ignored) {}
        try {
            if (persistentShellStream != null) persistentShellStream.close();
        } catch (Exception ignored) {}
        persistentShellOut = null;
        persistentShellStream = null;
    }
}
