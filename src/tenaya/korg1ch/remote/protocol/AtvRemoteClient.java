// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.cert.X509Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/**
 * Native Android TV Remote Protocol v2 client (:6467 pairing + :6466 remote).
 */
public final class AtvRemoteClient {
    private static final String TAG_IME = "AtvIME";

    public static final int DIR_START_LONG = 1;
    public static final int DIR_END_LONG = 2;
    public static final int DIR_SHORT = 3;

    public static final int ERR_CONN = 1;
    public static final int ERR_PIN_LEN = 2;
    public static final int ERR_PIN_MISMATCH = 3;
    public static final int ERR_TV_REJECTED = 4;
    public static final int ERR_PAIR_CLOSED = 5;

    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int HANDSHAKE_TIMEOUT_MS = 10000;
    private static final int PIN_WAIT_TIMEOUT_MS = 120000;
    // PING(1) | KEY(2) | IME(4) | POWER_STATE(8) | VOICE(16) | POWER(32) | VOLUME(64) | APP_LINK(512) = 639
    private static final int OUR_FEATURES_MASK = 639;
    private static final int DEFAULT_FEATURES_MASK = 622;

    public enum State {
        DISCONNECTED,
        CONNECTING,
        PAIRING,
        CONNECTED
    }

    public interface Listener {
        void onState(State state, String host, String label);
        void onPinRequired(String name, String host);
        void onPaired(String deviceId, String name, String host, String certFingerprint);
        void onError(int errorCode, String host, String detail);
        void onImeUpdate(String text, int start, int end, String label, boolean showRequested, boolean fieldChanged);
        void onTvState(Boolean awake, Boolean muted, Integer volume, Integer maxVolume);
        void onVoiceSession(boolean active, int sessionId);
    }

    private final AtvCertManager certs;
    private final Listener listener;
    private volatile ConnectivityManager connManager;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExec = Executors.newSingleThreadExecutor();
    private final ExecutorService sendExec = Executors.newSingleThreadExecutor();
    private final ExecutorService closeExec = Executors.newCachedThreadPool();

    private final AtomicInteger sessionGen = new AtomicInteger(0);
    private final Object writeLock = new Object();
    private final Object pairLock = new Object();

    private volatile State state = State.DISCONNECTED;
    private volatile String activeDeviceId;
    private volatile String activeHost;
    private volatile String activeName;
    private volatile int activePort = DiscoveryManager.DEFAULT_PORT;

    private volatile SSLSocket remoteSock;
    private volatile OutputStream remoteOut;

    private SSLSocket pairSock;
    private InputStream pairIn;
    private OutputStream pairOut;
    private X509Certificate pairServerCert;
    private String pairDeviceId;
    private String pairHost;
    private String pairName;
    private int pairPort;
    private int pairGen;

    private volatile int negotiatedFeatures = DEFAULT_FEATURES_MASK;
    private final Object imeLock = new Object();
    private int imeCounter = 1;
    private int imeFieldCounter = 0;
    private String imeText = "";
    private int imeSelStart = 0;
    private int imeSelEnd = 0;

    public AtvRemoteClient(AtvCertManager certs, Listener listener) {
        this.certs = certs;
        this.listener = listener;
    }

    public void setConnectivityManager(ConnectivityManager cm) {
        this.connManager = cm;
    }

    public State getState() {
        return state;
    }

    public boolean isConnected() {
        return state == State.CONNECTED && remoteSock != null && remoteOut != null;
    }

    public String getActiveHost() {
        return activeHost;
    }

    public void connect(final String deviceId, final String name, final String host, final int port) {
        final int gen = sessionGen.incrementAndGet();
        closeSocketsAsync();

        final String cleanHost = host == null ? "" : host.trim();
        if (cleanHost.isEmpty()) return;
        final String cleanName = (name == null || name.trim().isEmpty()) ? cleanHost : name.trim();
        final String cleanId = (deviceId != null && !deviceId.trim().isEmpty()) ? deviceId.trim() : ("ip:" + cleanHost);
        final int targetPort = port > 0 ? port : DiscoveryManager.DEFAULT_PORT;

        activeDeviceId = cleanId;
        activeName = cleanName;
        activeHost = cleanHost;
        activePort = targetPort;
        synchronized (imeLock) {
            imeCounter = 1;
            imeFieldCounter = 0;
            imeText = "";
            imeSelStart = 0;
            imeSelEnd = 0;
        }
        emitState(gen, State.CONNECTING, cleanHost, cleanName);

        ioExec.execute(() -> runRemoteSession(gen, cleanId, cleanName, cleanHost, targetPort));
    }

    public void disconnect() {
        final int gen = sessionGen.incrementAndGet();
        String prevHost = activeHost;
        String prevName = activeName;
        closeSocketsAsync();
        emitState(gen, State.DISCONNECTED, prevHost, prevName);
    }

    public void cancelPairing() {
        boolean hadPair;
        synchronized (pairLock) {
            hadPair = (pairSock != null);
        }
        if (hadPair) {
            disconnect();
        }
    }

    public void shutdown() {
        sessionGen.incrementAndGet();
        closeSocketsAsync();
        ioExec.shutdownNow();
        sendExec.shutdownNow();
        closeExec.shutdown();
    }

    private void runRemoteSession(int gen, String deviceId, String name, String host, int port) {
        if (!isCurrent(gen)) return;

        boolean configured = false;
        SSLSocket sock = null;
        try {
            X509Certificate[] srvCert = new X509Certificate[1];
            SSLContext sslCtx = certs.createSslContext(srvCert, deviceId, host);
            sock = openTlsSocket(sslCtx, host, port, HANDSHAKE_TIMEOUT_MS);
            if (!isCurrent(gen)) {
                quietClose(sock);
                return;
            }

            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();

            synchronized (writeLock) {
                if (!isCurrent(gen)) {
                    quietClose(sock);
                    return;
                }
                remoteSock = sock;
                remoteOut = out;
            }

            while (isCurrent(gen)) {
                ProtoCodec.Msg msg = ProtoCodec.readDelimited(in);

                if (msg.has(1)) {
                    ProtoCodec.Msg tvCfg = msg.getMsg(1);
                    Integer tvMask = tvCfg != null ? tvCfg.getInt(1) : null;
                    int feat = (tvMask != null && tvMask > 0)
                            ? ((tvMask & OUR_FEATURES_MASK) | 2) // always keep KEY bit
                            : DEFAULT_FEATURES_MASK;
                    negotiatedFeatures = feat;
                    sendConfigure(gen, out, feat);
                    if (!configured) {
                        configured = true;
                        sock.setSoTimeout(0);
                        sock.setKeepAlive(true);
                        if (srvCert[0] != null) {
                            certs.pinServerCert(deviceId, host, srvCert[0]);
                        }
                        emitState(gen, State.CONNECTED, host, name);
                    }
                }
                if (msg.has(2)) {
                    sendSetActive(gen, out, negotiatedFeatures);
                }
                if (msg.has(3)) {
                    Log.w(TAG_IME, "TV reported RemoteError (msg 3)");
                }
                if (msg.has(8)) {
                    ProtoCodec.Msg ping = msg.getMsg(8);
                    int val = (ping != null && ping.getInt(1) != null) ? ping.getInt(1) : 0;
                    sendPingResponse(gen, out, val);
                }
                if (msg.has(20)) {
                    handleImeMessage(gen, msg.getMsg(20), false);
                }
                if (msg.has(22)) {
                    handleImeMessage(gen, msg.getMsg(22), true);
                }
                if (msg.has(30)) {
                    ProtoCodec.Msg vb = msg.getMsg(30);
                    int sid = (vb != null && vb.getInt(1) != null) ? vb.getInt(1) : 1;
                    emitVoiceSession(gen, true, sid);
                }
                if (msg.has(32)) {
                    ProtoCodec.Msg ve = msg.getMsg(32);
                    int sid = (ve != null && ve.getInt(1) != null) ? ve.getInt(1) : 0;
                    emitVoiceSession(gen, false, sid);
                }
                if (msg.has(40)) {
                    ProtoCodec.Msg st = msg.getMsg(40);
                    if (st != null) {
                        Integer started = st.getInt(1);
                        // In Protobuf3, bool false (0) is omitted on the wire -> absent field 1 means standby
                        emitTvState(gen, started != null && started != 0, null, null, null);
                    }
                }
                if (msg.has(50)) {
                    ProtoCodec.Msg vol = msg.getMsg(50);
                    if (vol != null) {
                        Integer maxV = vol.getInt(6);
                        Integer curV = vol.getInt(7);
                        Integer muted = vol.getInt(8);
                        if (maxV != null || curV != null || muted != null) {
                            emitTvState(gen, null, muted != null ? (muted != 0) : null, curV, maxV);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            if (!isCurrent(gen)) {
                quietClose(sock);
                return;
            }
            clearRemoteRefs(sock);
            quietClose(sock);

            // Prevent infinite re-pairing loops when a paired TV drops TCP while waking from sleep:
            // fall back to :6467 pairing on SSLException (cert unknown/rejected) or unpaired TVs only.
            boolean shouldPair = !configured && (
                    e instanceof SSLException
                    || (e instanceof EOFException && !certs.hasPin(deviceId, host)));
            if (shouldPair) {
                runPairingSession(gen, deviceId, name, host, port + 1);
                return;
            }

            emitState(gen, State.DISCONNECTED, host, name);
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) msg = e.getClass().getSimpleName();
            emitError(gen, ERR_CONN, host, msg);
        } finally {
            clearRemoteRefs(sock);
            quietClose(sock);
        }
    }

    private void handleImeMessage(int gen, ProtoCodec.Msg imeMsg, boolean showRequested) throws IOException {
        if (imeMsg == null) return;

        Integer appCounter = null;
        if (!showRequested && imeMsg.has(1)) {
            ProtoCodec.Msg appInfo = imeMsg.getMsg(1);
            if (appInfo != null) {
                appCounter = appInfo.getInt(1);
            }
        }

        ProtoCodec.Msg tfs = imeMsg.getMsg(2);
        Integer fieldCounter = null;
        String text = null;
        Integer start = null;
        Integer end = null;
        String label = null;

        if (tfs != null) {
            fieldCounter = tfs.getInt(1);
            text = tfs.getString(2);
            if (text == null) text = "";
            start = tfs.getInt(3);
            end = tfs.getInt(4);
            label = tfs.getString(6);
        }

        boolean fieldChanged = false;
        final String outText;
        final int outStart;
        final int outEnd;
        final int logCounter;
        final int logField;

        synchronized (imeLock) {
            if (appCounter != null) {
                if (appCounter != imeCounter) fieldChanged = true;
                imeCounter = appCounter;
            }
            if (fieldCounter != null) {
                if (fieldCounter != imeFieldCounter) fieldChanged = true;
                imeFieldCounter = fieldCounter;
            }
            if (text != null) {
                imeText = text;
                int len = text.length();
                imeSelStart = clampIdx(start != null ? start : len, len);
                imeSelEnd = clampIdx(end != null ? end : imeSelStart, len);
            }
            outText = imeText;
            outStart = imeSelStart;
            outEnd = imeSelEnd;
            logCounter = imeCounter;
            logField = imeFieldCounter;
        }

        Log.d(TAG_IME, "RX " + (showRequested ? "ShowReq(22)" : "KeyInject(20)")
                + " ime=" + logCounter + " field=" + logField
                + " changed=" + fieldChanged
                + " len=" + outText.length()
                + " sel=[" + outStart + "," + outEnd + "]");

        if (listener != null) {
            final boolean changedFlag = fieldChanged;
            final String outLabel = label;
            ui.post(() -> {
                if (isCurrent(gen)) {
                    listener.onImeUpdate(outText, outStart, outEnd, outLabel, showRequested, changedFlag);
                }
            });
        }
    }

    private void runPairingSession(int gen, String deviceId, String name, String host, int pairingPort) {
        if (!isCurrent(gen)) return;
        emitState(gen, State.PAIRING, host, name);

        SSLSocket sock = null;
        try {
            X509Certificate[] srvCert = new X509Certificate[1];
            SSLContext sslCtx = certs.createSslContext(srvCert, null, null);
            sock = openTlsSocket(sslCtx, host, pairingPort, HANDSHAKE_TIMEOUT_MS);
            if (!isCurrent(gen)) {
                quietClose(sock);
                return;
            }

            InputStream in = sock.getInputStream();
            OutputStream out = sock.getOutputStream();

            ProtoCodec.Writer req = new ProtoCodec.Writer();
            req.writeStringField(1, "tenaya.korg1ch.remote");
            req.writeStringField(2, "Tenaya Remote");
            ProtoCodec.Writer m1 = new ProtoCodec.Writer();
            m1.writeVarintField(1, 2);
            m1.writeVarintField(2, 200);
            m1.writeMsgField(10, req);
            ProtoCodec.writeDelimited(out, m1.toByteArray());

            ProtoCodec.Msg r1 = ProtoCodec.readDelimited(in);
            checkStatusOk(r1, "PairingRequest");

            ProtoCodec.Writer enc = new ProtoCodec.Writer();
            enc.writeVarintField(1, 3);
            enc.writeVarintField(2, 6);
            ProtoCodec.Writer opt = new ProtoCodec.Writer();
            opt.writeMsgField(1, enc);
            opt.writeVarintField(3, 1);
            ProtoCodec.Writer m2 = new ProtoCodec.Writer();
            m2.writeVarintField(1, 2);
            m2.writeVarintField(2, 200);
            m2.writeMsgField(20, opt);
            ProtoCodec.writeDelimited(out, m2.toByteArray());

            ProtoCodec.Msg r2 = ProtoCodec.readDelimited(in);
            checkStatusOk(r2, "PairingOption");

            ProtoCodec.Writer enc2 = new ProtoCodec.Writer();
            enc2.writeVarintField(1, 3);
            enc2.writeVarintField(2, 6);
            ProtoCodec.Writer cfg = new ProtoCodec.Writer();
            cfg.writeMsgField(1, enc2);
            cfg.writeVarintField(2, 1);
            ProtoCodec.Writer m3 = new ProtoCodec.Writer();
            m3.writeVarintField(1, 2);
            m3.writeVarintField(2, 200);
            m3.writeMsgField(30, cfg);
            ProtoCodec.writeDelimited(out, m3.toByteArray());

            ProtoCodec.Msg r3 = ProtoCodec.readDelimited(in);
            checkStatusOk(r3, "PairingConfiguration");

            sock.setSoTimeout(PIN_WAIT_TIMEOUT_MS);

            synchronized (pairLock) {
                if (!isCurrent(gen)) {
                    quietClose(sock);
                    return;
                }
                pairSock = sock;
                pairIn = in;
                pairOut = out;
                pairServerCert = srvCert[0];
                pairDeviceId = deviceId;
                pairHost = host;
                pairName = name;
                pairPort = pairingPort - 1;
                pairGen = gen;
            }

            if (listener != null) {
                ui.post(() -> {
                    if (isCurrent(gen)) listener.onPinRequired(name, host);
                });
            }
        } catch (Throwable e) {
            quietClose(sock);
            if (!isCurrent(gen)) return;
            emitState(gen, State.DISCONNECTED, host, name);
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) msg = e.getClass().getSimpleName();
            emitError(gen, ERR_CONN, host, msg);
        }
    }

    public void submitPin(final String hexPin) {
        ioExec.execute(() -> {
            SSLSocket sock;
            InputStream in;
            OutputStream out;
            X509Certificate srvCert;
            String deviceId;
            String host;
            String name;
            int remotePort;
            int gen;

            synchronized (pairLock) {
                sock = pairSock;
                in = pairIn;
                out = pairOut;
                srvCert = pairServerCert;
                deviceId = pairDeviceId;
                host = pairHost;
                name = pairName;
                remotePort = pairPort;
                gen = pairGen;
            }

            if (sock == null || out == null || in == null || !isCurrent(gen)) {
                emitError(sessionGen.get(), ERR_PAIR_CLOSED, host, null);
                return;
            }

            byte[] secret;
            try {
                secret = certs.computePairingSecret(srvCert, hexPin);
            } catch (AtvCertManager.PinException pe) {
                int code = (pe.code == AtvCertManager.PinException.CODE_LENGTH)
                        ? ERR_PIN_LEN : ERR_PIN_MISMATCH;
                emitError(gen, code, host, pe.getMessage());
                return;
            } catch (Throwable e) {
                emitError(gen, ERR_CONN, host, e.getMessage());
                return;
            }

            try {
                sock.setSoTimeout(HANDSHAKE_TIMEOUT_MS);

                ProtoCodec.Writer sec = new ProtoCodec.Writer();
                sec.writeBytesField(1, secret);
                ProtoCodec.Writer m4 = new ProtoCodec.Writer();
                m4.writeVarintField(1, 2);
                m4.writeVarintField(2, 200);
                m4.writeMsgField(40, sec);
                ProtoCodec.writeDelimited(out, m4.toByteArray());

                ProtoCodec.Msg r4 = ProtoCodec.readDelimited(in);
                Integer st = r4.getInt(2);
                if (st == null || st != 200) {
                    clearPairAndCloseAsync();
                    emitState(gen, State.DISCONNECTED, host, name);
                    emitError(gen, ERR_TV_REJECTED, host, "status=" + st);
                    return;
                }

                final String fp = (srvCert != null)
                        ? certs.pinServerCert(deviceId, host, srvCert) : null;
                clearPairAndCloseAsync();

                if (!isCurrent(gen)) return;
                if (listener != null) {
                    ui.post(() -> listener.onPaired(deviceId, name, host, fp));
                }

                connect(deviceId, name, host, remotePort);
            } catch (Throwable e) {
                clearPairAndCloseAsync();
                if (!isCurrent(gen)) return;
                emitState(gen, State.DISCONNECTED, host, name);
                emitError(gen, ERR_PAIR_CLOSED, host, e.getMessage());
            }
        });
    }

    public void sendKey(final int keyCode) {
        sendKey(keyCode, DIR_SHORT);
    }

    public void sendKey(final int keyCode, final int direction) {
        if (!isConnected()) return;
        final int gen = sessionGen.get();
        // Keep tracked stock-ATV IME cursor in sync with local Backspace / Enter keys
        if (direction != DIR_END_LONG) {
            if (keyCode == 67) { // KEYCODE_DEL
                synchronized (imeLock) {
                    if (imeSelEnd > imeSelStart) {
                        imeText = imeText.substring(0, imeSelStart) + imeText.substring(imeSelEnd);
                        imeSelEnd = imeSelStart;
                    } else if (imeSelStart > 0 && imeSelStart <= imeText.length()) {
                        imeText = imeText.substring(0, imeSelStart - 1) + imeText.substring(imeSelStart);
                        imeSelStart--;
                        imeSelEnd = imeSelStart;
                    }
                }
            } else if (keyCode == 66 || keyCode == 160) { // KEYCODE_ENTER / NUMPAD_ENTER
                synchronized (imeLock) {
                    imeText = "";
                    imeSelStart = 0;
                    imeSelEnd = 0;
                }
            }
        }
        sendExec.execute(() -> {
            ProtoCodec.Writer ki = new ProtoCodec.Writer();
            ki.writeVarintField(1, keyCode);
            ki.writeVarintField(2, direction);
            ProtoCodec.Writer msg = new ProtoCodec.Writer();
            msg.writeMsgField(10, ki);
            writeRemoteFrame(gen, msg.toByteArray());
        });
    }

    /** Launches a URL or deep link on the TV via RemoteAppLinkLaunchRequest (msg 90). */
    public void sendAppLink(final String link) {
        if (!isConnected() || link == null || link.trim().isEmpty()) return;
        final String clean = link.trim();
        final int gen = sessionGen.get();
        sendExec.execute(() -> {
            ProtoCodec.Writer req = new ProtoCodec.Writer();
            req.writeStringField(1, clean);
            ProtoCodec.Writer msg = new ProtoCodec.Writer();
            msg.writeMsgField(90, req);
            writeRemoteFrame(gen, msg.toByteArray());
        });
    }

    /** Streams a raw 16-bit 8 kHz mono PCM audio chunk to the TV via RemoteVoicePayload (msg 31). */
    public void sendVoicePayload(final int sessionId, final byte[] pcmSamples, final int length) {
        if (!isConnected() || pcmSamples == null || length <= 0) return;
        final byte[] copy = new byte[length];
        System.arraycopy(pcmSamples, 0, copy, 0, length);
        final int gen = sessionGen.get();
        sendExec.execute(() -> {
            ProtoCodec.Writer vp = new ProtoCodec.Writer();
            vp.writeVarintField(1, sessionId);
            vp.writeBytesField(2, copy);
            ProtoCodec.Writer msg = new ProtoCodec.Writer();
            msg.writeMsgField(31, vp);
            writeRemoteFrame(gen, msg.toByteArray());
        });
    }

    /** Ends an active native TV voice session via RemoteVoiceEnd (msg 32). */
    public void sendVoiceEnd(final int sessionId) {
        if (!isConnected()) return;
        final int gen = sessionGen.get();
        sendExec.execute(() -> {
            ProtoCodec.Writer ve = new ProtoCodec.Writer();
            ve.writeVarintField(1, sessionId);
            ProtoCodec.Writer msg = new ProtoCodec.Writer();
            msg.writeMsgField(32, ve);
            writeRemoteFrame(gen, msg.toByteArray());
        });
    }

    public void sendText(final String text) {
        if (!isConnected() || text == null || text.isEmpty()) return;
        int start;
        int end;
        synchronized (imeLock) {
            start = imeSelStart;
            end = imeSelEnd;
        }
        sendImeEdit(start, end, text);
    }

    public void sendImeEdit(final int start, final int end, final String replacement) {
        if (!isConnected()) return;
        final String safeRep = replacement == null ? "" : replacement;
        final int safeStart = Math.max(0, start);
        final int safeEnd = Math.max(safeStart, end);
        final int gen = sessionGen.get();

        sendExec.execute(() -> {
            int curIme;
            int curField;
            synchronized (imeLock) {
                curIme = imeCounter;
                curField = imeFieldCounter;
                int s = clampIdx(safeStart, imeText.length());
                int e = clampIdx(safeEnd, imeText.length());
                if (e < s) e = s;
                imeText = imeText.substring(0, s) + safeRep + imeText.substring(e);
                imeSelStart = s + safeRep.length();
                imeSelEnd = imeSelStart;
            }

            Log.d(TAG_IME, "TX BatchEdit(21) ime=" + curIme + " field=" + curField
                    + " range=[" + safeStart + "," + safeEnd + "] repLen=" + safeRep.length());

            ProtoCodec.Writer imeObj = new ProtoCodec.Writer();
            imeObj.writeVarintField(1, safeStart);
            imeObj.writeVarintField(2, safeEnd);
            imeObj.writeStringField(3, safeRep);

            ProtoCodec.Writer edit = new ProtoCodec.Writer();
            edit.writeVarintField(1, 1);
            edit.writeMsgField(2, imeObj);

            ProtoCodec.Writer batch = new ProtoCodec.Writer();
            batch.writeVarintField(1, curIme);
            batch.writeVarintField(2, curField);
            batch.writeMsgField(3, edit);

            ProtoCodec.Writer msg = new ProtoCodec.Writer();
            msg.writeMsgField(21, batch);
            writeRemoteFrame(gen, msg.toByteArray());
        });
    }

    private void sendConfigure(int gen, OutputStream out, int featuresMask) throws IOException {
        ProtoCodec.Writer info = new ProtoCodec.Writer();
        info.writeStringField(1, Build.MODEL != null ? Build.MODEL : "Android");
        info.writeStringField(2, Build.MANUFACTURER != null ? Build.MANUFACTURER : "Generic");
        info.writeVarintField(3, 1);
        info.writeStringField(4, "1");
        info.writeStringField(5, "tenaya.korg1ch.remote");
        info.writeStringField(6, "1.4");

        ProtoCodec.Writer cfg = new ProtoCodec.Writer();
        cfg.writeVarintField(1, featuresMask);
        cfg.writeMsgField(2, info);

        ProtoCodec.Writer msg = new ProtoCodec.Writer();
        msg.writeMsgField(1, cfg);
        writeLocked(gen, out, msg.toByteArray());
    }

    private void sendSetActive(int gen, OutputStream out, int featuresMask) throws IOException {
        ProtoCodec.Writer act = new ProtoCodec.Writer();
        act.writeVarintField(1, featuresMask);
        ProtoCodec.Writer msg = new ProtoCodec.Writer();
        msg.writeMsgField(2, act);
        writeLocked(gen, out, msg.toByteArray());
    }

    private void sendPingResponse(int gen, OutputStream out, int val) throws IOException {
        ProtoCodec.Writer pr = new ProtoCodec.Writer();
        pr.writeVarintField(1, val);
        ProtoCodec.Writer msg = new ProtoCodec.Writer();
        msg.writeMsgField(9, pr);
        writeLocked(gen, out, msg.toByteArray());
    }

    private void writeLocked(int gen, OutputStream out, byte[] payload) throws IOException {
        synchronized (writeLock) {
            if (!isCurrent(gen) || remoteOut != out) {
                throw new IOException("Session closed");
            }
            ProtoCodec.writeDelimited(out, payload);
        }
    }

    private void writeRemoteFrame(int gen, byte[] payload) {
        synchronized (writeLock) {
            if (!isCurrent(gen) || remoteOut == null) return;
            try {
                ProtoCodec.writeDelimited(remoteOut, payload);
            } catch (IOException e) {
                SSLSocket dead = remoteSock;
                remoteSock = null;
                remoteOut = null;
                if (dead != null) closeExec.execute(() -> quietClose(dead));
                emitState(gen, State.DISCONNECTED, activeHost, activeName);
            }
        }
    }

    private SSLSocket openTlsSocket(SSLContext ctx, String host, int port, int readTimeoutMs) throws IOException {
        Socket raw = new Socket();
        bindToWifiIfLocal(raw, host);
        raw.setTcpNoDelay(true);
        try { raw.setTrafficClass(0x10); } catch (Throwable ignored) {}
        raw.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        SSLSocket ssl = (SSLSocket) ctx.getSocketFactory().createSocket(raw, host, port, true);
        ssl.setTcpNoDelay(true);
        ssl.setSoTimeout(readTimeoutMs);
        ssl.startHandshake();
        return ssl;
    }

    @SuppressWarnings("deprecation")
    private void bindToWifiIfLocal(Socket sock, String host) {
        if (connManager == null || host == null) return;
        if (!(host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172."))) {
            return;
        }
        try {
            Network[] nets = connManager.getAllNetworks();
            if (nets == null) return;
            for (Network n : nets) {
                NetworkCapabilities caps = connManager.getNetworkCapabilities(n);
                if (caps != null
                        && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                        && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    n.bindSocket(sock);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void checkStatusOk(ProtoCodec.Msg msg, String step) throws IOException {
        Integer st = msg.getInt(2);
        if (st == null || st != 200) {
            throw new IOException(step + " failed (status=" + st + ")");
        }
    }

    private static int clampIdx(int val, int max) {
        if (val < 0) return 0;
        return Math.min(val, max);
    }

    private boolean isCurrent(int gen) {
        return sessionGen.get() == gen;
    }

    private void clearRemoteRefs(SSLSocket target) {
        synchronized (writeLock) {
            if (remoteSock == target) {
                remoteSock = null;
                remoteOut = null;
            }
        }
    }

    private void clearPairAndCloseAsync() {
        final SSLSocket ps;
        synchronized (pairLock) {
            ps = pairSock;
            pairSock = null;
            pairIn = null;
            pairOut = null;
            pairServerCert = null;
        }
        if (ps != null) {
            closeExec.execute(() -> quietClose(ps));
        }
    }

    private void closeSocketsAsync() {
        final SSLSocket rs;
        final SSLSocket ps;
        synchronized (writeLock) {
            rs = remoteSock;
            remoteSock = null;
            remoteOut = null;
        }
        synchronized (pairLock) {
            ps = pairSock;
            pairSock = null;
            pairIn = null;
            pairOut = null;
            pairServerCert = null;
        }
        if (rs != null || ps != null) {
            closeExec.execute(() -> {
                quietClose(rs);
                quietClose(ps);
            });
        }
    }

    private static void quietClose(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {}
    }

    private void emitState(int gen, State next, String host, String label) {
        if (!isCurrent(gen)) return;
        this.state = next;
        if (listener != null) {
            ui.post(() -> {
                if (isCurrent(gen)) listener.onState(next, host, label);
            });
        }
    }

    private void emitError(int gen, int code, String host, String detail) {
        if (listener != null) {
            ui.post(() -> {
                if (isCurrent(gen) || code == ERR_PAIR_CLOSED) {
                    listener.onError(code, host, detail);
                }
            });
        }
    }

    private void emitTvState(int gen, Boolean awake, Boolean muted, Integer volume, Integer maxVolume) {
        if (listener != null) {
            ui.post(() -> {
                if (isCurrent(gen)) listener.onTvState(awake, muted, volume, maxVolume);
            });
        }
    }

    private void emitVoiceSession(int gen, boolean active, int sessionId) {
        if (listener != null) {
            ui.post(() -> {
                if (isCurrent(gen)) listener.onVoiceSession(active, sessionId);
            });
        }
    }
}