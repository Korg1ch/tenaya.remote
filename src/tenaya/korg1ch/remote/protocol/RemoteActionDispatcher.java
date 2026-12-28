// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

import java.util.List;
import java.util.Locale;

/**
 * Lightweight, auto-idling headless command dispatcher shared by Android Device Controls,
 * Media Notification actions, Broadcast/Deep-Link automation (Tasker, MacroDroid, NFC, Routines).
 * Connects on demand using persisted mTLS credentials, reuses the socket across rapid bursts
 * (such as Device Controls volume slider drags), and disconnects automatically after idle timeout.
 */
public final class RemoteActionDispatcher {
    private static final long IDLE_CLOSE_MS = 8000L;
    private static volatile RemoteActionDispatcher instance;

    public interface VolumeCallback {
        void onState(boolean connected, boolean awake, boolean muted, int volume, int maxVolume);
    }

    private final Context appCtx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    private AtvCertManager certs;
    private AtvRemoteClient client;
    private String connectedDeviceId;
    private String connectedHost;
    private boolean tvAwake = true;
    private boolean tvMuted = false;
    private int tvVolume = 8;
    private int tvMaxVolume = 15;
    private Runnable pendingAction;
    private VolumeCallback stateCallback;

    private final Runnable idleCloseTask = new Runnable() {
        @Override
        public void run() {
            synchronized (lock) {
                pendingAction = null;
                if (client != null) {
                    client.disconnect();
                }
            }
        }
    };

    private RemoteActionDispatcher(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public static RemoteActionDispatcher get(Context ctx) {
        if (instance == null) {
            synchronized (RemoteActionDispatcher.class) {
                if (instance == null) {
                    instance = new RemoteActionDispatcher(ctx);
                }
            }
        }
        return instance;
    }

    public void setStateCallback(VolumeCallback cb) {
        synchronized (lock) {
            this.stateCallback = cb;
        }
    }

    public int getLastVolume() { return tvVolume; }
    public int getLastMaxVolume() { return Math.max(1, tvMaxVolume); }
    public boolean isLastMuted() { return tvMuted; }
    public boolean isLastAwake() { return tvAwake; }

    /** Syncs live volume/mute/power state reported by MainActivity into Device Controls cache. */
    public void syncLiveState(Boolean awake, Boolean muted, Integer volume, Integer maxVolume) {
        if (awake != null) tvAwake = awake;
        if (muted != null) tvMuted = muted;
        if (maxVolume != null && maxVolume > 0) tvMaxVolume = maxVolume;
        if (volume != null && volume >= 0) tvVolume = Math.min(getLastMaxVolume(), volume);
    }

    /** Resolves a named automation command (play_pause, mute, vol_up, wake, link, text, etc.). */
    public void executeCommand(String deviceIdOrHost, String cmd, String textOrUrl, int rawKeyCode) {
        if (cmd == null) return;
        final String clean = cmd.trim().toLowerCase(Locale.US);
        DiscoveryManager.Device target = resolveTarget(deviceIdOrHost);
        if (target == null) return;

        // Wake-on-LAN shortcut for wake/power commands
        if (clean.equals("wake") || clean.equals("wol")) {
            if (target.mac != null) {
                ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
                WakeOnLan.sendAsync(cm, target.mac, target.host);
            }
            sendWhenReady(target, c -> {
                c.sendKey(KeyEvent.KEYCODE_WAKEUP, AtvRemoteClient.DIR_SHORT);
                main.postDelayed(() -> c.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_SHORT), 120L);
            });
            return;
        }

        if (clean.equals("power")) {
            if (target.mac != null && (client == null || !client.isConnected())) {
                ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
                WakeOnLan.sendAsync(cm, target.mac, target.host);
            }
            sendWhenReady(target, c -> c.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_SHORT));
            return;
        }

        if (clean.equals("text") && textOrUrl != null && !textOrUrl.isEmpty()) {
            sendWhenReady(target, c -> c.sendText(textOrUrl));
            return;
        }

        if ((clean.equals("link") || clean.equals("open") || clean.equals("url"))
                && textOrUrl != null && !textOrUrl.isEmpty()) {
            sendWhenReady(target, c -> c.sendAppLink(textOrUrl));
            return;
        }

        if (clean.equals("key") && rawKeyCode > 0) {
            sendWhenReady(target, c -> c.sendKey(rawKeyCode, AtvRemoteClient.DIR_SHORT));
            return;
        }

        final int keyCode = mapCommandToKeyCode(clean);
        if (keyCode > 0) {
            sendWhenReady(target, c -> c.sendKey(keyCode, AtvRemoteClient.DIR_SHORT));
        }
    }

    /** Steps volume up or down by delta ticks (used by Android Device Controls volume slider). */
    public void adjustVolumeTo(String deviceIdOrHost, int targetLevel) {
        DiscoveryManager.Device target = resolveTarget(deviceIdOrHost);
        if (target == null) return;
        int clamped = Math.max(0, Math.min(getLastMaxVolume(), targetLevel));
        int delta = clamped - tvVolume;
        tvVolume = clamped;
        if (delta == 0) return;

        final int key = delta > 0 ? KeyEvent.KEYCODE_VOLUME_UP : KeyEvent.KEYCODE_VOLUME_DOWN;
        final int steps = Math.min(10, Math.abs(delta));
        sendWhenReady(target, c -> {
            for (int i = 0; i < steps; i++) {
                final int idx = i;
                main.postDelayed(() -> {
                    if (c.isConnected()) c.sendKey(key, AtvRemoteClient.DIR_SHORT);
                }, idx * 45L);
            }
        });
    }

    public static int mapCommandToKeyCode(String cmd) {
        switch (cmd) {
            case "play_pause":
            case "pause":
            case "play":
                return KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            case "next":
                return KeyEvent.KEYCODE_MEDIA_NEXT;
            case "prev":
            case "previous":
                return KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            case "rewind":
                return KeyEvent.KEYCODE_MEDIA_REWIND;
            case "ff":
            case "fast_forward":
                return KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            case "vol_up":
            case "volume_up":
                return KeyEvent.KEYCODE_VOLUME_UP;
            case "vol_down":
            case "volume_down":
                return KeyEvent.KEYCODE_VOLUME_DOWN;
            case "mute":
                return KeyEvent.KEYCODE_VOLUME_MUTE;
            case "home":
                return KeyEvent.KEYCODE_HOME;
            case "back":
                return KeyEvent.KEYCODE_BACK;
            case "ok":
            case "select":
            case "center":
                return KeyEvent.KEYCODE_DPAD_CENTER;
            case "up":
                return KeyEvent.KEYCODE_DPAD_UP;
            case "down":
                return KeyEvent.KEYCODE_DPAD_DOWN;
            case "left":
                return KeyEvent.KEYCODE_DPAD_LEFT;
            case "right":
                return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "menu":
                return KeyEvent.KEYCODE_MENU;
            case "search":
            case "assist":
                return KeyEvent.KEYCODE_SEARCH;
            case "enter":
                return KeyEvent.KEYCODE_ENTER;
            default:
                return -1;
        }
    }

    private interface ClientAction {
        void run(AtvRemoteClient c);
    }

    private void sendWhenReady(final DiscoveryManager.Device target, final ClientAction action) {
        main.removeCallbacks(idleCloseTask);
        synchronized (lock) {
            if (!ensureClientLocked()) return;
            if (client.isConnected() && target.id.equals(connectedDeviceId)) {
                action.run(client);
                main.postDelayed(idleCloseTask, IDLE_CLOSE_MS);
                return;
            }
            connectedDeviceId = target.id;
            connectedHost = target.host;
            pendingAction = () -> {
                if (client != null && client.isConnected()) {
                    action.run(client);
                }
            };
            client.connect(target.id, target.name, target.host, target.port);
            main.postDelayed(idleCloseTask, IDLE_CLOSE_MS + 4000L);
        }
    }

    private boolean ensureClientLocked() {
        if (client != null) return true;
        try {
            if (certs == null) {
                certs = new AtvCertManager(appCtx);
            }
            client = new AtvRemoteClient(certs, new AtvRemoteClient.Listener() {
                @Override
                public void onState(AtvRemoteClient.State state, String host, String label) {
                    if (state == AtvRemoteClient.State.CONNECTED) {
                        Runnable toRun;
                        VolumeCallback cb;
                        synchronized (lock) {
                            toRun = pendingAction;
                            pendingAction = null;
                            cb = stateCallback;
                        }
                        if (toRun != null) toRun.run();
                        if (cb != null) cb.onState(true, tvAwake, tvMuted, tvVolume, tvMaxVolume);
                        main.removeCallbacks(idleCloseTask);
                        main.postDelayed(idleCloseTask, IDLE_CLOSE_MS);
                    } else if (state == AtvRemoteClient.State.PAIRING) {
                        // Headless dispatcher cannot show PIN dialog; abort cleanly
                        client.disconnect();
                    }
                }

                @Override public void onPinRequired(String name, String host) {}
                @Override public void onPaired(String id, String name, String host, String fp) {}
                @Override public void onError(int errorCode, String host, String detail) {}
                @Override public void onImeUpdate(String t, int s, int e, String l, boolean sh, boolean fc) {}

                @Override
                public void onTvState(Boolean awake, Boolean muted, Integer volume, Integer maxVolume) {
                    syncLiveState(awake, muted, volume, maxVolume);
                    VolumeCallback cb;
                    synchronized (lock) { cb = stateCallback; }
                    if (cb != null) cb.onState(true, tvAwake, tvMuted, tvVolume, tvMaxVolume);
                }

                @Override
                public void onVoiceSession(boolean active, int sessionId) {}
            });
            client.setConnectivityManager((ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public DiscoveryManager.Device resolveTarget(String deviceIdOrHost) {
        DiscoveryManager dm = new DiscoveryManager(appCtx, null);
        if (deviceIdOrHost != null && !deviceIdOrHost.trim().isEmpty()) {
            DiscoveryManager.Device byId = dm.findById(deviceIdOrHost);
            if (byId != null) return byId;
            DiscoveryManager.Device byHost = dm.findByHost(deviceIdOrHost);
            if (byHost != null) return byHost;
        }
        String lastId = dm.getLastDeviceId();
        if (lastId != null) {
            DiscoveryManager.Device d = dm.findById(lastId);
            if (d != null) return d;
        }
        String lastHost = dm.getLastHost();
        if (lastHost != null) {
            DiscoveryManager.Device d = dm.findByHost(lastHost);
            if (d != null) return d;
        }
        List<DiscoveryManager.Device> all = dm.getDevices();
        for (DiscoveryManager.Device d : all) {
            if (d.paired) return d;
        }
        return all.isEmpty() ? null : all.get(0);
    }
}
