// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import tenaya.korg1ch.remote.haptic.HapticHelper;
import tenaya.korg1ch.remote.protocol.AtvCertManager;
import tenaya.korg1ch.remote.protocol.AtvRemoteClient;
import tenaya.korg1ch.remote.protocol.DiscoveryManager;
import tenaya.korg1ch.remote.protocol.RemoteActionDispatcher;
import tenaya.korg1ch.remote.protocol.VoiceStreamer;
import tenaya.korg1ch.remote.protocol.WakeOnLan;
import tenaya.korg1ch.remote.ui.DynamicTheme;
import tenaya.korg1ch.remote.ui.GamepadView;
import tenaya.korg1ch.remote.ui.LiveRemoteEditText;
import tenaya.korg1ch.remote.ui.M3SliderView;
import tenaya.korg1ch.remote.ui.M3SwitchView;
import tenaya.korg1ch.remote.ui.TouchpadView;
import tenaya.korg1ch.remote.ui.UiDrawables;
import tenaya.korg1ch.remote.ui.VectorIcons;

/**
 * Main remote control Activity featuring:
 * - Material 3 Expressive UI with dynamic wallpaper-derived tonal palette (Android 12+)
 * - 360-degree inertial swipe touchpad and 8-way analog D-pad
 * - Zero-latency live InputConnection keyboard bridge (never echoes text locally)
 * - 3-tier adaptive tactile choreography engine with 10-step perceptual strength control
 * - Multilingual voice input (RU / Auto / EN) and automatic network/VPN reconnection
 */
public final class MainActivity extends Activity implements
        DiscoveryManager.Listener,
        AtvRemoteClient.Listener {

    private static final int REQ_VOICE = 1001;
    private static final int REQ_NOTIF_PERM = 1002;
    private static final int REQ_AUDIO_PERM = 1003;
    private static final String ACTION_KEYBOARD = "tenaya.korg1ch.remote.ACTION_KEYBOARD";
    private static final String ACTION_VOICE = "tenaya.korg1ch.remote.ACTION_VOICE";
    private static final String ACTION_WAKE = "tenaya.korg1ch.remote.ACTION_WAKE";
    private static final Typeface TF_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final String PREF_UI = "tv_ui_prefs";
    private static final String KEY_DPAD = "dpad_mode";
    private static final String KEY_GAMEPAD = "gamepad_mode";
    private static final String KEY_SENS = "sensitivity_5";
    private static final String KEY_TAIL = "scroll_tail_5";
    private static final String KEY_HAPTIC = "haptic";
    private static final String KEY_HAPTIC_LEVEL = "haptic_level_10"; // 0..9
    private static final String KEY_VOICE_LANG = "voice_lang_v2"; // 0=Auto, 1=RU, 2=EN
    private static final String KEY_THEME_MODE = "theme_mode"; // 0=Auto, 1=Light, 2=Dark
    private static final String KEY_NOTIF_REMOTE = "notif_remote";
    private static final String KEY_KEEP_SCREEN = "keep_screen_on";
    private static final String KEY_TV_VOICE_PCM = "tv_voice_pcm";

    private static final int VOICE_AUTO = 0;
    private static final int VOICE_RU = 1;
    private static final int VOICE_EN = 2;

    private DynamicTheme theme;
    private HapticHelper haptic;
    private AtvCertManager certManager;
    private DiscoveryManager discovery;
    private AtvRemoteClient client;
    private SharedPreferences uiPrefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private ConnectivityManager connManager;
    private ConnectivityManager.NetworkCallback netCallback;
    private Network lastActiveNetwork;
    private Boolean lastVpnActive;
    private boolean userDisconnected = false;
    private boolean isForeground = false;
    private int reconnectAttempts = 0;
    private long wolGraceUntilMs = 0L;
    private long lastWolSentMs = 0L;
    private Toast activeToast;
    private final Runnable networkChangeTask = () -> {
        if (!isForeground || userDisconnected) return;
        if (discovery != null) {
            discovery.stop();
            discovery.start();
        }
        if (client.getState() == AtvRemoteClient.State.DISCONNECTED) {
            reconnectAttempts = 0;
            scheduleReconnect(700L);
        }
    };
    private final Runnable hapPreviewTask = () -> {
        if (haptic != null && haptic.isEnabled()) haptic.okForceClick();
    };

    private TouchpadView touchpad;
    private LinearLayout splitPillWrap;
    private LinearLayout splitLeft;
    private FrameLayout splitRight;
    private GradientDrawable splitLeftBg;
    private GradientDrawable splitRightBg;
    private int splitBgColor;
    private TextView deviceLabel;
    private VectorIcons.IconView tvIconView;
    private VectorIcons.IconView chevronIcon;
    private VectorIcons.IconView powerIconView;
    private VectorIcons.IconView muteIconView;

    private LinearLayout navControlsWrap;
    private GamepadView gamepadView;
    private LinearLayout liveKbWrap;
    private LiveRemoteEditText liveKbInput;

    private boolean keyboardMode = false;
    private boolean gamepadMode = false;
    private boolean tvAwake = true;
    private boolean tvMuted = false;
    private int tvVolume = -1;
    private int tvMaxVolume = -1;
    private boolean notifRemoteEnabled = false;
    private boolean keepScreenOn = false;
    private boolean tvVoicePcmEnabled = false;
    private boolean awaitingTvVoiceBegin = false;
    private int voiceLangMode = VOICE_RU;
    private int themeMode = DynamicTheme.MODE_AUTO;
    private TvMediaNotification mediaNotif;
    private final VoiceStreamer voiceStreamer = new VoiceStreamer();
    private final Runnable tvVoiceFallbackTask = () -> {
        if (awaitingTvVoiceBegin) {
            awaitingTvVoiceBegin = false;
            launchPhoneSpeechRecognizer();
        }
    };

    private String selectedDeviceId;
    private String selectedHost;
    private String selectedName;
    private int selectedPort = DiscoveryManager.DEFAULT_PORT;
    private List<DiscoveryManager.Device> knownDevices = new ArrayList<>();

    private String pendingIntentAction;
    private String pendingSharePayload;

    private UpdateManager updater;
    private GradientDrawable settingsBtnBg;
    private VectorIcons.IconView settingsIconView;
    private boolean pendingInstallAfterPerm = false;
    private Dialog pinDialog;
    private TextView pinPositiveBtn;
    private EditText pinInput;
    private Dialog devicesSheet;
    private LinearLayout devicesSheetList;
    private Dialog settingsSheet;
    private Dialog manualDialog;
    private PopupWindow menuPopup;

    private final Runnable reconnectTask = new Runnable() {
        @Override
        public void run() {
            if (!isForeground || userDisconnected) return;
            if (client.getState() != AtvRemoteClient.State.DISCONNECTED) return;

            if (discovery != null) {
                discovery.stop();
                discovery.start();
            }

            if (tryReconnectPreferred()) {
                reconnectAttempts++;
                boolean inWolGrace = SystemClock.uptimeMillis() < wolGraceUntilMs;
                if (inWolGrace || reconnectAttempts < 6) {
                    long delay = inWolGrace ? 2200L : Math.min(6000L, 1500L * reconnectAttempts);
                    uiHandler.postDelayed(this, delay);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        uiPrefs = getSharedPreferences(PREF_UI, MODE_PRIVATE);
        themeMode = uiPrefs.getInt(KEY_THEME_MODE, DynamicTheme.MODE_AUTO);
        theme = new DynamicTheme(this, themeMode);
        haptic = new HapticHelper(this);
        haptic.setEnabled(uiPrefs.getBoolean(KEY_HAPTIC, true));
        haptic.setLevel(uiPrefs.getInt(KEY_HAPTIC_LEVEL, HapticHelper.DEFAULT_LEVEL));
        voiceLangMode = uiPrefs.getInt(KEY_VOICE_LANG, VOICE_RU);
        notifRemoteEnabled = uiPrefs.getBoolean(KEY_NOTIF_REMOTE, false);
        keepScreenOn = uiPrefs.getBoolean(KEY_KEEP_SCREEN, false);
        tvVoicePcmEnabled = uiPrefs.getBoolean(KEY_TV_VOICE_PCM, false);
        mediaNotif = new TvMediaNotification(this);

        certManager = new AtvCertManager(this);
        discovery = new DiscoveryManager(this, this);
        client = new AtvRemoteClient(certManager, this);
        client.setConnectivityManager((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE));
        knownDevices = discovery.getDevices();

        View rootView = buildRootUi();
        setContentView(rootView);
        configureSystemBars();

        touchpad.setDpadMode(uiPrefs.getBoolean(KEY_DPAD, false));
        touchpad.setSensitivity(uiPrefs.getInt(KEY_SENS, TouchpadView.DEFAULT_SENS));
        touchpad.setScrollTail(uiPrefs.getInt(KEY_TAIL, TouchpadView.DEFAULT_TAIL));
        if (uiPrefs.getBoolean(KEY_GAMEPAD, false)) {
            setGamepadMode(true, false);
        }

        // Defer network registration, reconnect & daily update check until after first frame (fast TTFF)
        rootView.post(() -> {
            registerNetworkWatcher();
            tryReconnectPreferred();
            handleIncomingIntent(getIntent());
            updater = new UpdateManager(this);
            updater.checkIfDue((avail, ver, err) -> updateSettingsBadge());
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String act = intent.getAction();
        if (Intent.ACTION_SEND.equals(act) && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.trim().isEmpty()) {
                pendingSharePayload = shared.trim();
                dispatchPendingActionsIfConnected();
                return;
            }
        }
        String feature = intent.getStringExtra("feature");
        if (ACTION_KEYBOARD.equals(act) || "keyboard".equalsIgnoreCase(feature)) {
            pendingIntentAction = ACTION_KEYBOARD;
            dispatchPendingActionsIfConnected();
        } else if (ACTION_VOICE.equals(act) || "voice".equalsIgnoreCase(feature)) {
            pendingIntentAction = ACTION_VOICE;
            dispatchPendingActionsIfConnected();
        } else if (ACTION_WAKE.equals(act) || "wake tv".equalsIgnoreCase(feature) || "wake".equalsIgnoreCase(feature)) {
            triggerPowerOrWake();
        }
    }

    private void dispatchPendingActionsIfConnected() {
        if (client == null || !client.isConnected()) return;
        if (pendingSharePayload != null) {
            String payload = pendingSharePayload;
            pendingSharePayload = null;
            if (looksLikeUrl(payload)) {
                client.sendAppLink(payload);
                haptic.confirm();
                showToast(R.string.toast_opened_link);
            } else {
                client.sendText(payload);
                haptic.confirm();
                showToast(getString(R.string.toast_sent, payload));
            }
        }
        if (pendingIntentAction != null) {
            String act = pendingIntentAction;
            pendingIntentAction = null;
            if (ACTION_KEYBOARD.equals(act)) {
                haptic.keyboardOpen(true);
                setKeyboardMode(true);
            } else if (ACTION_VOICE.equals(act)) {
                haptic.voiceAwake();
                startVoiceInput();
            }
        }
    }

    private static boolean looksLikeUrl(String text) {
        String lower = text.toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("market://") || lower.startsWith("vnd.youtube:");
    }

    @Override
    protected void onStart() {
        super.onStart();
        isForeground = true;
        if (discovery != null) discovery.start();
        if (!userDisconnected && client.getState() == AtvRemoteClient.State.DISCONNECTED) {
            reconnectAttempts = 0;
            scheduleReconnect(250L);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isForeground = true;
        if (pendingInstallAfterPerm && updater != null && updater.isCachedReady()) {
            if (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls()) {
                pendingInstallAfterPerm = false;
                updater.installCachedApk(this);
            }
        }
        if (!userDisconnected && client.getState() == AtvRemoteClient.State.DISCONNECTED) {
            reconnectAttempts = 0;
            scheduleReconnect(150L);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        isForeground = false;
        uiHandler.removeCallbacks(reconnectTask);
        if (gamepadView != null) gamepadView.releaseAllHeld();
        if (discovery != null) discovery.stop();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (keyboardMode) {
            setKeyboardMode(false);
            return;
        }
        if (gamepadMode) {
            haptic.modeSwitch(false);
            setGamepadMode(false, true);
            uiPrefs.edit().putBoolean(KEY_GAMEPAD, false).apply();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        unregisterNetworkWatcher();
        uiHandler.removeCallbacksAndMessages(null);
        dismissSafe(pinDialog);
        dismissSafe(devicesSheet);
        dismissSafe(settingsSheet);
        dismissSafe(manualDialog);
        if (menuPopup != null && menuPopup.isShowing()) {
            menuPopup.dismiss();
        }
        if (discovery != null) discovery.stop();
        if (gamepadView != null) gamepadView.releaseAllHeld();
        voiceStreamer.stop(false);
        if (client != null) client.shutdown();
        if (updater != null) updater.shutdown();
        if (haptic != null) haptic.release();
        if (activeToast != null) {
            try { activeToast.cancel(); } catch (Throwable ignored) {}
            activeToast = null;
        }
        if (mediaNotif != null && !notifRemoteEnabled) mediaNotif.dismiss();
        super.onDestroy();
    }

    private void registerNetworkWatcher() {
        try {
            connManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connManager == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    if (network != null && !network.equals(lastActiveNetwork)) {
                        lastActiveNetwork = network;
                        onNetworkChanged();
                    }
                }

                @Override
                public void onLost(Network network) {
                    if (network != null && network.equals(lastActiveNetwork)) {
                        lastActiveNetwork = null;
                        onNetworkChanged();
                    }
                }

                @Override
                public void onCapabilitiesChanged(Network network, android.net.NetworkCapabilities caps) {
                    if (caps == null) return;
                    boolean vpn = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
                    boolean netChanged = (network != null && !network.equals(lastActiveNetwork)
                            && !vpn && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI));
                    boolean vpnChanged = (lastVpnActive != null && lastVpnActive != vpn);
                    lastVpnActive = vpn;
                    if (netChanged) lastActiveNetwork = network;
                    if (netChanged || vpnChanged) {
                        onNetworkChanged();
                    }
                }
            };
            connManager.registerNetworkCallback(new NetworkRequest.Builder().build(), netCallback);
        } catch (Throwable ignored) {}
    }

    private void unregisterNetworkWatcher() {
        if (connManager != null && netCallback != null) {
            try {
                connManager.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) {}
            netCallback = null;
        }
    }

    private void onNetworkChanged() {
        uiHandler.removeCallbacks(networkChangeTask);
        uiHandler.postDelayed(networkChangeTask, 450L);
    }

    private void scheduleReconnect(long delayMs) {
        uiHandler.removeCallbacks(reconnectTask);
        if (!isForeground || userDisconnected) return;
        uiHandler.postDelayed(reconnectTask, delayMs);
    }

    private boolean tryReconnectPreferred() {
        if (userDisconnected || client.getState() != AtvRemoteClient.State.DISCONNECTED) return false;

        // 1. Match selected device by stable hardware ID (survives DHCP IP changes & duplicate names)
        if (selectedDeviceId != null) {
            for (DiscoveryManager.Device d : knownDevices) {
                if (selectedDeviceId.equals(d.id)) {
                    connectToDevice(d);
                    return true;
                }
            }
        }
        // 2. Match last connected device by stable hardware ID
        String lastId = discovery.getLastDeviceId();
        if (lastId != null) {
            for (DiscoveryManager.Device d : knownDevices) {
                if (lastId.equals(d.id)) {
                    connectToDevice(d);
                    return true;
                }
            }
        }
        // 3. Reconnect directly to last known IP if still stored
        if (selectedHost != null && !selectedHost.isEmpty()) {
            client.connect(selectedDeviceId, selectedName != null ? selectedName : selectedHost, selectedHost, selectedPort);
            return true;
        }
        String lastHost = discovery.getLastHost();
        if (lastHost != null) {
            for (DiscoveryManager.Device d : knownDevices) {
                if (d.paired && lastHost.equals(d.host)) {
                    connectToDevice(d);
                    return true;
                }
            }
        }
        // 4. Fallback to any paired discovered device
        for (DiscoveryManager.Device d : knownDevices) {
            if (d.paired && d.discovered) {
                connectToDevice(d);
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private void configureSystemBars() {
        Window w = getWindow();
        if (w == null) return;
        if (keepScreenOn) {
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        w.setBackgroundDrawable(new ColorDrawable(theme.bg));
        View decor = w.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(theme.isLight ? mask : 0, mask);
            }
            if (Build.VERSION.SDK_INT < 35) {
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(Color.TRANSPARENT);
            }
            decor.requestApplyInsets();
        } else {
            w.setStatusBarColor(theme.bg);
            w.setNavigationBarColor(theme.bg);
            if (Build.VERSION.SDK_INT >= 23) {
                int flags = decor.getSystemUiVisibility();
                if (theme.isLight) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= 26) {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                } else {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= 26) {
                        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                }
                decor.setSystemUiVisibility(flags);
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebuildUiPreservingState();
    }

    /** Applies a new theme mode instantaneously without dropping the active TV connection. */
    private void applyThemeMode(int nextMode) {
        themeMode = nextMode;
        uiPrefs.edit().putInt(KEY_THEME_MODE, nextMode).apply();
        rebuildUiPreservingState();
    }

    private void rebuildUiPreservingState() {
        boolean curDpad = touchpad != null && touchpad.isDpadMode();
        int curSens = touchpad != null ? touchpad.getSensitivity() : uiPrefs.getInt(KEY_SENS, TouchpadView.DEFAULT_SENS);
        int curTail = touchpad != null ? touchpad.getScrollTail() : uiPrefs.getInt(KEY_TAIL, TouchpadView.DEFAULT_TAIL);
        boolean curKb = keyboardMode;
        boolean curGp = gamepadMode;

        if (gamepadView != null) gamepadView.releaseAllHeld();
        dismissSafe(settingsSheet);
        dismissSafe(devicesSheet);
        if (menuPopup != null && menuPopup.isShowing()) menuPopup.dismiss();

        theme = new DynamicTheme(this, themeMode);
        keyboardMode = false;
        gamepadMode = false;
        setContentView(buildRootUi());
        configureSystemBars();

        touchpad.setDpadMode(curDpad);
        touchpad.setSensitivity(curSens);
        touchpad.setScrollTail(curTail);
        updateHeaderStatus(client.getState(), selectedHost, selectedName);
        updateTvStatusIcons();
        if (curGp) setGamepadMode(true, false);
        else if (curKb) setKeyboardMode(true);
    }

    private View buildRootUi() {
        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final float swDp = dm.widthPixels / dm.density;
        final float shDp = dm.heightPixels / dm.density;
        // Material 3 Adaptive Window Size Classes:
        // - Compact (<600dp portrait): single-column phone handset layout (strict 24dp grid alignment)
        // - Medium / Expanded (>=600dp tablets & unfolded foldables in portrait or landscape, or phone landscape >=540dp):
        //   full-width two-pane two-hand ergonomic layout (Touchpad on left edge, Controls on right edge)
        final boolean twoPane = (swDp >= 600f) || ((swDp > shDp) && (swDp >= 540f));
        final boolean shortLandscape = twoPane && (shDp < 460f);
        final boolean tallTwoPane = twoPane && (shDp >= 620f);
        final float vScale = twoPane
                ? (tallTwoPane ? 1.0f : Math.max(0.76f, Math.min(1f, shDp / 430f)))
                : Math.max(0.80f, Math.min(1f, shDp / 680f));

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(theme.bg);

        final int basePadTop = dp(shortLandscape ? 4 : Math.round(8 * vScale));
        final int basePadBottom = dp(shortLandscape ? 6 : Math.round(12 * vScale));
        root.setPadding(0, basePadTop, 0, basePadBottom);

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom, left, right;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sb = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                top = sb.top;
                bottom = sb.bottom;
                left = sb.left;
                right = sb.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, basePadTop + top, right, basePadBottom + bottom);
            return insets;
        });

        // 1. Full-width 3-element Top Bar: [Settings]   [Split Pill: TV Name | Chevron]   [Power]
        int topEdgePad = dp(twoPane ? 24 : 12);
        root.addView(buildTopBar(), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(shortLandscape ? 44 : 48),
                topEdgePad, dp(shortLandscape ? 2 : Math.round(6 * vScale)), topEdgePad, 0));

        // 2. Live Keyboard Mode Container (capped at readable 680dp width on large screens)
        liveKbWrap = buildLiveKeyboardPanel();
        liveKbWrap.setVisibility(View.GONE);
        int kbWidth = twoPane ? Math.min(dm.widthPixels, dp(680)) : ViewGroup.LayoutParams.MATCH_PARENT;
        root.addView(liveKbWrap, new LinearLayout.LayoutParams(kbWidth, 0, 1f));

        // 3. Shared Controls (Menu + Keyboard Pill, Touchpad, Media, Primary Nav, Volume)
        LinearLayout openKbWrap = new LinearLayout(this);
        openKbWrap.setOrientation(LinearLayout.HORIZONTAL);
        openKbWrap.setGravity(Gravity.CENTER);

        int kbRowH = dp(shortLandscape ? 36 : 40);
        FrameLayout menuBtn = new FrameLayout(this);
        menuBtn.setContentDescription(getString(R.string.btn_menu));
        GradientDrawable menuBg = roundRectWithStroke(theme.surface, theme.cardStroke, kbRowH / 2f);
        menuBtn.setBackground(menuBg);
        VectorIcons.IconView menuIv = new VectorIcons.IconView(this, VectorIcons.MENU, theme.text);
        menuBtn.addView(menuIv, new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        UiDrawables.attachExpressivePress(menuBtn, menuBg, kbRowH / 2f, dp(11), 0.90f, haptic::buttonDown);
        menuBtn.setOnClickListener(v -> {
            haptic.menuOpen();
            sendRemoteKey(KeyEvent.KEYCODE_MENU);
        });

        View openKbPill = makeOutlinedPill(VectorIcons.KEYBOARD, getString(R.string.btn_open_keyboard), () -> {
            if (!ensureConnected()) return;
            haptic.keyboardOpen(true);
            setKeyboardMode(true);
        }, false);

        View menuSpacer = new View(this);
        menuSpacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        openKbWrap.addView(menuBtn, lp(kbRowH, kbRowH, 0, 0, dp(10), 0));
        openKbWrap.addView(openKbPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, kbRowH));
        openKbWrap.addView(menuSpacer, lp(kbRowH, kbRowH, dp(10), 0, 0, 0));

        touchpad = new TouchpadView(this, theme, haptic, (keyCode, dir) -> {
            if (!ensureConnected()) return;
            client.sendKey(keyCode, dir);
        });

        int sidePad = dp(twoPane ? 4 : 24);
        int mediaH = dp(Math.round(52 * vScale));
        int navSideW = dp(Math.round(80 * vScale));
        int navSideH = dp(Math.round(74 * vScale));
        int homeW = dp(Math.round(124 * vScale));
        int homeH = dp(Math.round(86 * vScale));
        int volH = dp(Math.round(54 * vScale));
        int muteW = dp(Math.round(72 * vScale));
        int rowGap = dp(shortLandscape ? 11 : Math.round(16 * vScale));

        // Material 3 Expressive Media Transport Pill
        LinearLayout mediaRow = new LinearLayout(this);
        mediaRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaRow.setGravity(Gravity.CENTER_VERTICAL);
        mediaRow.setPadding(sidePad, 0, sidePad, 0);

        View btnPrev = makeMediaSkipButton(VectorIcons.MEDIA_PREV, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_REWIND, true);
        btnPrev.setContentDescription(getString(R.string.cd_media_prev));
        View btnPlayPause = makeMediaPlayPauseButton();
        btnPlayPause.setContentDescription(getString(R.string.cd_media_play));
        View btnNext = makeMediaSkipButton(VectorIcons.MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, false);
        btnNext.setContentDescription(getString(R.string.cd_media_next));

        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(0, mediaH, 1f);
        prevLp.rightMargin = dp(4);
        mediaRow.addView(btnPrev, prevLp);

        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(0, mediaH, 1.15f);
        playLp.rightMargin = dp(4);
        mediaRow.addView(btnPlayPause, playLp);
        mediaRow.addView(btnNext, new LinearLayout.LayoutParams(0, mediaH, 1f));

        // Primary Navigation Row: [Back]  [Home]  [Mic]
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);
        navRow.setPadding(sidePad, 0, sidePad, 0);

        View btnBack = makeControlButton(VectorIcons.BACK, theme.surface, theme.cardStroke, theme.text,
                dp(26), navSideH / 2, haptic::backStep, () -> sendRemoteKey(KeyEvent.KEYCODE_BACK), null, null);
        btnBack.setContentDescription(getString(R.string.cd_back));
        View btnHome = makeControlButton(VectorIcons.HOME, theme.surface, theme.cardStroke, theme.text,
                dp(30), homeH / 2, haptic::homeAnchor, () -> sendRemoteKey(KeyEvent.KEYCODE_HOME), null, null);
        btnHome.setContentDescription(getString(R.string.cd_home));
        View btnMic = makeControlButton(VectorIcons.MIC, theme.accent, 0, theme.onAccent,
                dp(26), navSideH / 2, haptic::voiceAwake, this::startVoiceInput,
                () -> haptic.keyboardOpen(true),
                () -> {
                    if (!ensureConnected()) return;
                    setKeyboardMode(true);
                });
        btnMic.setContentDescription(getString(R.string.cd_mic));

        navRow.addView(btnBack, new LinearLayout.LayoutParams(navSideW, navSideH));
        navRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        navRow.addView(btnHome, new LinearLayout.LayoutParams(homeW, homeH));
        navRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        navRow.addView(btnMic, new LinearLayout.LayoutParams(navSideW, navSideH));

        // Volume Row: [Mute]  [Vol- | 4dp | Vol+]
        LinearLayout volRow = new LinearLayout(this);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        volRow.setPadding(sidePad, 0, sidePad, 0);

        View btnMute = makeControlButton(VectorIcons.MUTE, theme.surface, theme.cardStroke, theme.text,
                dp(24), volH / 2, haptic::muteLatch, () -> sendRemoteKey(KeyEvent.KEYCODE_VOLUME_MUTE), null, null);
        btnMute.setContentDescription(getString(R.string.cd_mute));
        if (btnMute instanceof FrameLayout && ((FrameLayout) btnMute).getChildCount() > 0) {
            View child = ((FrameLayout) btnMute).getChildAt(0);
            if (child instanceof VectorIcons.IconView) {
                muteIconView = (VectorIcons.IconView) child;
            }
        }

        View btnVolDown = makeSplitVolumeButton(VectorIcons.VOL_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN, true);
        btnVolDown.setContentDescription(getString(R.string.cd_vol_down));
        View btnVolUp = makeSplitVolumeButton(VectorIcons.VOL_UP, KeyEvent.KEYCODE_VOLUME_UP, false);
        btnVolUp.setContentDescription(getString(R.string.cd_vol_up));

        volRow.addView(btnMute, lp(muteW, volH, 0, 0, dp(twoPane ? 12 : 20), 0));
        LinearLayout.LayoutParams vDownLp = new LinearLayout.LayoutParams(0, volH, 1f);
        vDownLp.rightMargin = dp(4);
        volRow.addView(btnVolDown, vDownLp);
        volRow.addView(btnVolUp, new LinearLayout.LayoutParams(0, volH, 1f));

        // 4. Assemble Compact (1-column) vs Two-Pane (side-by-side two-hand grip for tablets, foldables & landscape)
        navControlsWrap = new LinearLayout(this);
        if (twoPane) {
            navControlsWrap.setOrientation(LinearLayout.HORIZONTAL);
            navControlsWrap.setPadding(dp(24), dp(shortLandscape ? 6 : 12), dp(24), dp(shortLandscape ? 4 : 16));

            LinearLayout leftPane = new LinearLayout(this);
            leftPane.setOrientation(LinearLayout.VERTICAL);
            leftPane.addView(openKbWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, dp(shortLandscape ? 8 : 12)));
            LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            padLp.bottomMargin = dp(4);
            leftPane.addView(touchpad, padLp);

            LinearLayout rightPane = new LinearLayout(this);
            rightPane.setOrientation(LinearLayout.VERTICAL);
            rightPane.setGravity(Gravity.CENTER_VERTICAL);
            rightPane.setPadding(dp(20), tallTwoPane ? dp(40) : 0, 0, 0);
            rightPane.addView(mediaRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, rowGap));
            rightPane.addView(navRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, rowGap));
            rightPane.addView(volRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, dp(4)));

            navControlsWrap.addView(leftPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f));
            navControlsWrap.addView(rightPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            navControlsWrap.setOrientation(LinearLayout.VERTICAL);
            navControlsWrap.addView(openKbWrap, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(16), dp(Math.round(14 * vScale)), dp(16), dp(Math.round(12 * vScale))));

            LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            padLp.leftMargin = dp(24);
            padLp.rightMargin = dp(24);
            padLp.bottomMargin = dp(Math.round(18 * vScale));
            touchpad.setMinimumHeight(dp(150));
            navControlsWrap.addView(touchpad, padLp);

            navControlsWrap.addView(mediaRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, rowGap));
            navControlsWrap.addView(navRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, rowGap));
            navControlsWrap.addView(volRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, dp(Math.round(8 * vScale))));
        }

        root.addView(navControlsWrap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 5. Full-screen Multi-Touch Digital Gamepad Mode (hidden by default)
        gamepadView = new GamepadView(this, theme, haptic, (keyCode, dir) -> {
            if (!ensureConnected()) return;
            client.sendKey(keyCode, dir);
        });
        gamepadView.setVisibility(View.GONE);
        root.addView(gamepadView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
    }

    private void updateSettingsBadge() {
        if (settingsBtnBg == null || settingsIconView == null || theme == null) return;
        boolean hasUpd = (updater != null && updater.isUpdateAvailable());
        settingsBtnBg.setColor(hasUpd ? theme.accent2 : theme.surface);
        settingsIconView.setColor(hasUpd ? theme.onAccent2 : theme.text);
    }

    private View buildTopBar() {
        FrameLayout bar = new FrameLayout(this);

        FrameLayout settingsBtn = new FrameLayout(this);
        settingsBtnBg = roundRect(theme.surface, dp(24));
        settingsBtn.setBackground(settingsBtnBg);
        UiDrawables.attachExpressivePress(settingsBtn, settingsBtnBg, dp(24), dp(14), 0.90f, haptic::buttonDown);
        settingsIconView = new VectorIcons.IconView(this, VectorIcons.SETTINGS, theme.text);
        settingsBtn.addView(settingsIconView, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        settingsBtn.setOnClickListener(v -> {
            haptic.click();
            showTouchpadSettingsSheet();
        });
        settingsBtn.setContentDescription(getString(R.string.cd_settings));
        updateSettingsBadge();
        bar.addView(settingsBtn, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START | Gravity.CENTER_VERTICAL));

        splitPillWrap = new LinearLayout(this);
        splitPillWrap.setOrientation(LinearLayout.HORIZONTAL);
        splitPillWrap.setGravity(Gravity.CENTER_VERTICAL);

        splitLeft = new LinearLayout(this);
        splitLeft.setOrientation(LinearLayout.HORIZONTAL);
        splitLeft.setGravity(Gravity.CENTER_VERTICAL);
        splitBgColor = theme.surface;
        splitLeftBg = roundRectRadii(splitBgColor, dp(20), dp(4), dp(4), dp(20));
        splitLeft.setBackground(splitLeftBg);
        splitLeft.setPadding(dp(16), 0, dp(16), 0);
        splitLeft.setMinimumWidth(dp(154));
        UiDrawables.attachPressScale(splitLeft, 0.95f, haptic::buttonDown);
        splitLeft.setOnClickListener(v -> {
            haptic.click();
            showDevicePickerSheet();
        });

        tvIconView = new VectorIcons.IconView(this, VectorIcons.TV, theme.text);
        splitLeft.addView(tvIconView, lp(dp(20), dp(20), 0, 0, dp(12), 0));

        deviceLabel = new TextView(this);
        deviceLabel.setText(R.string.choose_tv);
        deviceLabel.setTextColor(theme.text);
        deviceLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        deviceLabel.setTypeface(TF_MEDIUM);
        deviceLabel.setSingleLine(true);
        deviceLabel.setEllipsize(TextUtils.TruncateAt.END);
        deviceLabel.setMaxWidth(dp(120));
        deviceLabel.setGravity(Gravity.CENTER);
        splitLeft.addView(deviceLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        splitRight = new FrameLayout(this);
        splitRight.setContentDescription(getString(R.string.cd_more_options));
        splitRightBg = roundRectRadii(splitBgColor, dp(4), dp(20), dp(20), dp(4));
        splitRight.setBackground(splitRightBg);
        UiDrawables.attachPressScale(splitRight, 0.91f, haptic::buttonDown);
        chevronIcon = new VectorIcons.IconView(this, VectorIcons.CHEVRON_DOWN, theme.text);
        splitRight.addView(chevronIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        splitRight.setOnClickListener(v -> {
            haptic.menuOpen();
            showOptionsMenu(splitPillWrap);
        });

        splitPillWrap.addView(splitLeft, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), 0, 0, dp(2), 0));
        splitPillWrap.addView(splitRight, new LinearLayout.LayoutParams(dp(48), dp(40)));

        bar.addView(splitPillWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), Gravity.CENTER));

        View powerBtn = makeTopPowerButton();
        powerBtn.setContentDescription(getString(R.string.cd_power));
        bar.addView(powerBtn, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.CENTER_VERTICAL));

        return bar;
    }

    private LinearLayout buildLiveKeyboardPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        // Zero-latency InputConnection EditText: streams every keystroke directly to TV
        liveKbInput = new LiveRemoteEditText(this, client, haptic);
        liveKbInput.setHint(R.string.kb_live_hint);
        liveKbInput.setHintTextColor(theme.muted);
        liveKbInput.setTextColor(Color.TRANSPARENT);
        liveKbInput.setCursorVisible(false);
        liveKbInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
        liveKbInput.setLineSpacing(dp(4), 1.0f);
        liveKbInput.setBackground(null);
        liveKbInput.setGravity(Gravity.TOP | Gravity.START);
        liveKbInput.setPadding(dp(24), dp(26), dp(24), dp(12));
        liveKbInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        liveKbInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);

        panel.addView(liveKbInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Anchored action bar right above soft keyboard: [ Switch to navigation ]  [ Paste ]
        LinearLayout kbBar = new LinearLayout(this);
        kbBar.setOrientation(LinearLayout.HORIZONTAL);
        kbBar.setGravity(Gravity.CENTER);

        View switchPill = makeOutlinedPill(VectorIcons.REMOTE, getString(R.string.btn_switch_navigation), () -> {
            haptic.keyboardOpen(false);
            setKeyboardMode(false);
        }, false);

        LinearLayout pastePill = new LinearLayout(this);
        pastePill.setOrientation(LinearLayout.HORIZONTAL);
        pastePill.setGravity(Gravity.CENTER);
        GradientDrawable pasteBg = roundRectWithStroke(theme.surfaceHi, theme.outline, dp(20));
        pastePill.setBackground(pasteBg);
        pastePill.setPadding(dp(16), 0, dp(18), 0);
        UiDrawables.attachExpressivePress(pastePill, pasteBg, dp(20), dp(12), 0.94f, haptic::buttonDown);

        VectorIcons.IconView pasteIc = new VectorIcons.IconView(this, VectorIcons.PASTE, theme.accentSoft);
        pastePill.addView(pasteIc, lp(dp(18), dp(18), 0, 0, dp(8), 0));

        TextView pasteTv = new TextView(this);
        pasteTv.setText(R.string.btn_paste);
        pasteTv.setTextColor(theme.text);
        pasteTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        pasteTv.setTypeface(TF_MEDIUM);
        pastePill.addView(pasteTv);

        pastePill.setOnClickListener(v -> pasteClipboardToTv());

        kbBar.addView(switchPill, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), 0, 0, dp(10), 0));
        kbBar.addView(pastePill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        panel.addView(kbBar, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(16), dp(8), dp(16), dp(16)));

        return panel;
    }

    private View makeOutlinedPill(int iconKind, String label, Runnable onClick, boolean defaultClickHaptic) {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        GradientDrawable pillBg = roundRectWithStroke(Color.TRANSPARENT, theme.outline, dp(20));
        pill.setBackground(pillBg);
        pill.setPadding(dp(18), 0, dp(20), 0);
        UiDrawables.attachExpressivePress(pill, pillBg, dp(20), dp(12), 0.94f, haptic::buttonDown);

        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, theme.accentSoft);
        pill.addView(iv, lp(dp(18), dp(18), 0, 0, dp(10), 0));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(theme.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(TF_MEDIUM);
        pill.addView(tv);

        pill.setOnClickListener(v -> {
            if (defaultClickHaptic) haptic.click();
            onClick.run();
        });
        return pill;
    }

    private void setGamepadMode(boolean enabled, boolean animate) {
        if (this.gamepadMode == enabled) return;
        if (enabled && keyboardMode) {
            setKeyboardMode(false);
        }
        if (!enabled && gamepadView != null) {
            gamepadView.releaseAllHeld();
        }
        this.gamepadMode = enabled;
        if (animate) {
            if (enabled) {
                UiDrawables.crossfadePanels(navControlsWrap, gamepadView, true);
            } else {
                UiDrawables.crossfadePanels(gamepadView, navControlsWrap, false);
            }
        } else {
            navControlsWrap.setVisibility(enabled ? View.GONE : View.VISIBLE);
            gamepadView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
    }

    private void setKeyboardMode(boolean enabled) {
        if (this.keyboardMode == enabled) return;
        if (enabled && gamepadMode) {
            setGamepadMode(false, false);
        }
        this.keyboardMode = enabled;

        if (enabled) {
            UiDrawables.crossfadePanels(navControlsWrap, liveKbWrap, true);
            liveKbInput.resetComposing();
            liveKbInput.setText("");
            liveKbInput.requestFocus();
            uiHandler.postDelayed(() -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null && keyboardMode) {
                    imm.showSoftInput(liveKbInput, InputMethodManager.SHOW_IMPLICIT);
                }
            }, 60L);
        } else {
            liveKbInput.resetComposing();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(liveKbInput.getWindowToken(), 0);
            }
            liveKbInput.clearFocus();
            UiDrawables.crossfadePanels(liveKbWrap, navControlsWrap, false);
        }
    }

    private void pasteClipboardToTv() {
        if (!ensureConnected()) return;
        String clipText = null;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence cs = clip.getItemAt(0).coerceToText(this);
                    if (cs != null) {
                        String raw = cs.toString().trim();
                        if (!raw.isEmpty()) clipText = raw;
                    }
                }
            }
        } catch (Throwable ignored) {}

        if (clipText == null) {
            haptic.reject();
            showToast(R.string.toast_clip_empty);
            return;
        }
        haptic.confirm();
        client.sendText(normalizeNfc(clipText));
        showToast(getString(R.string.toast_sent, clipPreview(clipText)));
    }

    private static String normalizeNfc(String s) {
        return Normalizer.isNormalized(s, Normalizer.Form.NFC)
                ? s : Normalizer.normalize(s, Normalizer.Form.NFC);
    }

    private void showToast(int resId) {
        showToast(getString(resId));
    }

    private void showToast(CharSequence msg) {
        if (activeToast != null) {
            try { activeToast.cancel(); } catch (Throwable ignored) {}
        }
        activeToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
        activeToast.show();
    }

    private static String clipPreview(String raw) {
        String single = raw.replace('\n', ' ').replace('\r', ' ').trim();
        return single.length() > 26 ? single.substring(0, 25) + "…" : single;
    }

    private View makeTopCircleButton(int iconKind, Runnable onClick, Runnable onLongClick) {
        FrameLayout outer = new FrameLayout(this);
        FrameLayout inner = new FrameLayout(this);
        GradientDrawable bg = roundRectWithStroke(theme.surface, theme.cardStroke, dp(20));
        inner.setBackground(bg);
        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, theme.text);
        inner.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        outer.addView(inner, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        UiDrawables.attachExpressivePress(outer, bg, dp(20), dp(12), 0.90f, haptic::buttonDown);

        outer.setOnClickListener(v -> {
            haptic.click();
            if (onClick != null) onClick.run();
        });
        if (onLongClick != null) {
            outer.setOnLongClickListener(v -> {
                haptic.heavy();
                onLongClick.run();
                return true;
            });
        }
        return outer;
    }

    private View makeTopPowerButton() {
        FrameLayout outer = new FrameLayout(this);
        outer.setClickable(true);
        FrameLayout inner = new FrameLayout(this);
        GradientDrawable bg = roundRectWithStroke(theme.surface, theme.cardStroke, dp(20));
        inner.setBackground(bg);
        powerIconView = new VectorIcons.IconView(this, VectorIcons.POWER, theme.text);
        inner.addView(powerIconView, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        outer.addView(inner, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));

        final boolean[] longFired = {false};
        final long[] chargeStartedAtMs = {0L};
        final Runnable hintTask = () -> {
            if (!longFired[0]) haptic.longPressHint();
        };
        final Runnable longTask = () -> {
            longFired[0] = true;
            if (!ensureConnected()) return;
            chargeStartedAtMs[0] = SystemClock.uptimeMillis();
            haptic.powerMenuCharge();
            client.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_START_LONG);
        };

        outer.setOnClickListener(v -> {
            haptic.powerTap();
            triggerPowerOrWake();
        });
        outer.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                longFired[0] = false;
                haptic.buttonDown();
                UiDrawables.animateExpressivePress(inner, bg, dp(20), dp(12), 0.89f, true);
                uiHandler.postDelayed(hintTask, 135L);
                uiHandler.postDelayed(longTask, 280L);
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                UiDrawables.animateExpressivePress(inner, bg, dp(20), dp(12), 0.89f, false);
                uiHandler.removeCallbacks(hintTask);
                uiHandler.removeCallbacks(longTask);
                if (longFired[0]) {
                    // Do not cancel an in-flight SLOW_RISE -> THUD powerMenuCharge() composition
                    if (SystemClock.uptimeMillis() - chargeStartedAtMs[0] >= 450L) {
                        haptic.buttonRelease();
                    }
                    if (client.isConnected()) {
                        client.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_END_LONG);
                    }
                } else if (act == MotionEvent.ACTION_UP && UiDrawables.isTouchInside(v, ev)) {
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        return outer;
    }

    /**
     * Sends Power when awake, Wakeup (with guarded Power fallback if still standby) when
     * connected in standby, or a Wake-on-LAN Magic Packet + 30 s grace window when offline.
     */
    private void triggerPowerOrWake() {
        if (client != null && client.isConnected()) {
            if (!tvAwake) {
                client.sendKey(KeyEvent.KEYCODE_WAKEUP, AtvRemoteClient.DIR_SHORT);
                uiHandler.postDelayed(() -> {
                    if (!tvAwake && client.isConnected()) {
                        client.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_SHORT);
                    }
                }, 500L);
            } else {
                client.sendKey(KeyEvent.KEYCODE_POWER, AtvRemoteClient.DIR_SHORT);
            }
            return;
        }
        DiscoveryManager.Device target = resolveWakeTarget();
        if (target != null && target.mac != null) {
            long now = SystemClock.uptimeMillis();
            userDisconnected = false;
            wolGraceUntilMs = now + 30_000L;
            if (now - lastWolSentMs >= 1500L) {
                lastWolSentMs = now;
                WakeOnLan.sendAsync(connManager, target.mac, target.host);
                showToast(getString(R.string.toast_waking, target.name));
            }
            updateHeaderStatus(client.getState(), selectedHost, selectedName);
            reconnectAttempts = 0;
            scheduleReconnect(1200L);
            return;
        }
        ensureConnected();
    }

    private DiscoveryManager.Device resolveWakeTarget() {
        if (selectedDeviceId != null) {
            DiscoveryManager.Device d = discovery.findById(selectedDeviceId);
            if (d != null && d.mac != null) return d;
        }
        String lastId = discovery.getLastDeviceId();
        if (lastId != null) {
            DiscoveryManager.Device d = discovery.findById(lastId);
            if (d != null && d.mac != null) return d;
        }
        for (DiscoveryManager.Device d : knownDevices) {
            if (d.paired && d.mac != null) return d;
        }
        for (DiscoveryManager.Device d : knownDevices) {
            if (d.mac != null) return d;
        }
        return null;
    }

    private View makeControlButton(int iconKind, int bgColor, int strokeColor, int iconColor,
                                   int iconSizePx, int radiusPx,
                                   Runnable tapHaptic, Runnable onClick,
                                   Runnable longHaptic, Runnable onLongClick) {
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        GradientDrawable bg = strokeColor != 0
                ? roundRectWithStroke(bgColor, strokeColor, radiusPx)
                : roundRect(bgColor, radiusPx);
        box.setBackground(bg);
        final float pressedR = Math.max(dp(12), radiusPx * 0.54f);
        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, iconColor);
        box.addView(iv, new FrameLayout.LayoutParams(iconSizePx, iconSizePx, Gravity.CENTER));

        final boolean[] longFired = {false};
        final Runnable hintTask = () -> {
            if (!longFired[0]) haptic.longPressHint();
        };
        final Runnable longTask = () -> {
            if (onLongClick == null) return;
            longFired[0] = true;
            if (longHaptic != null) longHaptic.run(); else haptic.heavy();
            onLongClick.run();
        };
        box.setOnClickListener(v -> {
            if (tapHaptic != null) tapHaptic.run(); else haptic.click();
            if (onClick != null) onClick.run();
        });
        if (onLongClick != null) {
            box.setLongClickable(true);
            box.setOnLongClickListener(v -> {
                if (longHaptic != null) longHaptic.run(); else haptic.heavy();
                onLongClick.run();
                return true;
            });
        }
        box.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                longFired[0] = false;
                haptic.buttonDown();
                UiDrawables.animateExpressivePress(v, bg, radiusPx, pressedR, 0.93f, true);
                if (onLongClick != null) {
                    uiHandler.postDelayed(hintTask, 135L);
                    uiHandler.postDelayed(longTask, 280L);
                }
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                UiDrawables.animateExpressivePress(v, bg, radiusPx, pressedR, 0.93f, false);
                uiHandler.removeCallbacks(hintTask);
                uiHandler.removeCallbacks(longTask);
                if (longFired[0]) {
                    haptic.buttonRelease();
                } else if (act == MotionEvent.ACTION_UP && UiDrawables.isTouchInside(v, ev)) {
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        return box;
    }

    private View makeMediaPlayPauseButton() {
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        final float restR = dp(8);
        final float pressR = dp(18);
        GradientDrawable bg = roundRectWithStroke(theme.surface, theme.cardStroke, restR);
        box.setBackground(bg);
        VectorIcons.IconView iv = new VectorIcons.IconView(this, VectorIcons.MEDIA_PLAY_PAUSE, theme.text);
        box.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        box.setOnClickListener(v -> {
            haptic.mediaPlayToggle();
            sendRemoteKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        });
        box.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                haptic.buttonDown();
                UiDrawables.animateExpressivePress(v, bg, restR, pressR, 0.93f, true);
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                UiDrawables.animateExpressivePress(v, bg, restR, pressR, 0.93f, false);
                if (act == MotionEvent.ACTION_UP && UiDrawables.isTouchInside(v, ev)) {
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        return box;
    }

    private View makeMediaSkipButton(int iconKind, final int tapKeyCode, final int holdKeyCode, boolean isLeft) {
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        final boolean forward = !isLeft;
        final float outerR = dp(26);
        final float innerR = dp(8);
        final float pressInnerR = dp(18);
        GradientDrawable bg = isLeft
                ? roundRectRadiiWithStroke(theme.surface, theme.cardStroke, outerR, innerR, innerR, outerR)
                : roundRectRadiiWithStroke(theme.surface, theme.cardStroke, innerR, outerR, outerR, innerR);
        box.setBackground(bg);

        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, theme.text);
        box.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));

        final boolean[] holdFired = {false};
        final Runnable seekRepeater = new Runnable() {
            @Override
            public void run() {
                if (!client.isConnected()) return;
                holdFired[0] = true;
                haptic.mediaSkip(forward, true);
                client.sendKey(holdKeyCode, AtvRemoteClient.DIR_SHORT);
                uiHandler.postDelayed(this, 160L);
            }
        };

        box.setOnClickListener(v -> {
            haptic.mediaSkip(forward, false);
            sendRemoteKey(tapKeyCode);
        });
        box.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                holdFired[0] = false;
                haptic.buttonDown();
                UiDrawables.animateSplitPress(v, bg, isLeft, outerR, innerR, pressInnerR, 0.94f, true);
                uiHandler.postDelayed(seekRepeater, 280L);
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                UiDrawables.animateSplitPress(v, bg, isLeft, outerR, innerR, pressInnerR, 0.94f, false);
                uiHandler.removeCallbacks(seekRepeater);
                if (holdFired[0]) {
                    haptic.buttonRelease();
                } else if (act == MotionEvent.ACTION_UP && UiDrawables.isTouchInside(v, ev)) {
                    v.performClick();
                }
                return true;
            }
            return false;
        });
        return box;
    }

    private View makeSplitVolumeButton(int iconKind, final int keyCode, boolean isLeft) {
        FrameLayout box = new FrameLayout(this);
        box.setClickable(true);
        final boolean isUp = !isLeft;
        final int[] repeatCount = {0};
        final float outerR = dp(28);
        final float innerR = dp(8);
        final float pressInnerR = dp(18);
        GradientDrawable bg = isLeft
                ? roundRectRadiiWithStroke(theme.surface, theme.cardStroke, outerR, innerR, innerR, outerR)
                : roundRectRadiiWithStroke(theme.surface, theme.cardStroke, innerR, outerR, outerR, innerR);
        box.setBackground(bg);

        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, theme.text);
        box.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));

        final Runnable repeater = new Runnable() {
            @Override
            public void run() {
                if (!client.isConnected()) return;
                repeatCount[0]++;
                emitVolumeHaptic(isUp, repeatCount[0]);
                client.sendKey(keyCode, AtvRemoteClient.DIR_SHORT);
                uiHandler.postDelayed(this, 85L);
            }
        };

        // Accessibility / TalkBack / external keyboard activation
        box.setOnClickListener(v -> {
            if (ensureConnected()) {
                emitVolumeHaptic(isUp, 0);
                client.sendKey(keyCode, AtvRemoteClient.DIR_SHORT);
            }
        });
        box.setOnTouchListener((v, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                UiDrawables.animateSplitPress(v, bg, isLeft, outerR, innerR, pressInnerR, 0.94f, true);
                repeatCount[0] = 0;
                if (ensureConnected()) {
                    emitVolumeHaptic(isUp, 0);
                    client.sendKey(keyCode, AtvRemoteClient.DIR_SHORT);
                    uiHandler.postDelayed(repeater, 240L);
                }
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                UiDrawables.animateSplitPress(v, bg, isLeft, outerR, innerR, pressInnerR, 0.94f, false);
                uiHandler.removeCallbacks(repeater);
                return true;
            }
            return false;
        });
        return box;
    }

    private void emitVolumeHaptic(boolean isUp, int repeatCount) {
        boolean atEdge = (isUp && tvMaxVolume > 0 && tvVolume >= tvMaxVolume)
                || (!isUp && tvVolume == 0);
        if (atEdge) {
            haptic.volumeBoundary();
        } else {
            haptic.volumeStep(isUp, repeatCount);
        }
    }

    private void setSplitMenuOpenStyle(boolean open) {
        if (splitRight == null || chevronIcon == null) return;
        UiDrawables.animateSplitPress(splitRight, splitRightBg, false, dp(20), dp(4), dp(20), 1f, open);
        chevronIcon.animate()
                .rotation(open ? 180f : 0f)
                .setDuration(240L)
                .setInterpolator(UiDrawables.SPRING_FAST)
                .start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)
                && client != null && client.isConnected()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                emitVolumeHaptic(code == KeyEvent.KEYCODE_VOLUME_UP, event.getRepeatCount());
                client.sendKey(code, AtvRemoteClient.DIR_SHORT);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void sendRemoteKey(int keyCode) {
        if (!ensureConnected()) return;
        client.sendKey(keyCode, AtvRemoteClient.DIR_SHORT);
    }

    private boolean ensureConnected() {
        if (client != null && client.isConnected()) return true;
        haptic.reject();
        if (!userDisconnected) {
            reconnectAttempts = 0;
            tryReconnectPreferred();
        }
        showToast(R.string.toast_connect_first);
        return false;
    }

    private void connectToDevice(DiscoveryManager.Device d) {
        userDisconnected = false;
        reconnectAttempts = 0;
        wolGraceUntilMs = 0L;
        uiHandler.removeCallbacks(reconnectTask);
        selectedDeviceId = d.id;
        selectedHost = d.host;
        selectedName = d.name;
        selectedPort = d.port > 0 ? d.port : DiscoveryManager.DEFAULT_PORT;
        discovery.setLastDevice(d.id, d.host);
        client.connect(d.id, d.name, d.host, selectedPort);
    }

    // --- DiscoveryManager.Listener ---

    @Override
    public void onDevicesChanged(List<DiscoveryManager.Device> devices) {
        this.knownDevices = devices;
        if (selectedDeviceId != null) {
            for (DiscoveryManager.Device d : devices) {
                if (selectedDeviceId.equals(d.id)) {
                    selectedHost = d.host;
                    break;
                }
            }
        }
        if (!userDisconnected && client.getState() == AtvRemoteClient.State.DISCONNECTED) {
            tryReconnectPreferred();
        }
        if (devicesSheet != null && devicesSheet.isShowing() && devicesSheetList != null) {
            populateDeviceList(devicesSheetList, devices);
        }
        updateHeaderStatus(client.getState(), selectedHost, selectedName);
    }

    // --- AtvRemoteClient.Listener ---

    @Override
    public void onState(AtvRemoteClient.State state, String host, String label) {
        if (host != null && selectedHost != null && !host.equals(selectedHost)) {
            return;
        }
        if (state == AtvRemoteClient.State.CONNECTED && host != null) {
            reconnectAttempts = 0;
            wolGraceUntilMs = 0L;
            uiHandler.removeCallbacks(reconnectTask);
            selectedHost = host;
            if (label != null && !label.isEmpty()) selectedName = label;
            discovery.markPaired(selectedDeviceId, host, null);
            haptic.confirm();
            if (deviceLabel != null) {
                deviceLabel.announceForAccessibility(getString(R.string.a11y_connected,
                        selectedName != null ? selectedName : host));
            }
            syncMediaNotification();
            dispatchPendingActionsIfConnected();
        } else if (state == AtvRemoteClient.State.DISCONNECTED) {
            tvAwake = true;
            tvMuted = false;
            tvVolume = -1;
            tvMaxVolume = -1;
            updateTvStatusIcons();
            if (deviceLabel != null) {
                deviceLabel.announceForAccessibility(getString(R.string.a11y_disconnected));
            }
            if (userDisconnected && mediaNotif != null) mediaNotif.dismiss();
            if (keyboardMode) setKeyboardMode(false);
            if (!userDisconnected && isForeground) {
                scheduleReconnect(1500L);
            }
        }
        updateHeaderStatus(state, host, label);
    }

    @Override
    public void onTvState(Boolean awake, Boolean muted, Integer volume, Integer maxVolume) {
        if (awake != null) tvAwake = awake;
        if (muted != null) tvMuted = muted;
        if (volume != null) tvVolume = volume;
        if (maxVolume != null) tvMaxVolume = maxVolume;
        RemoteActionDispatcher.get(this).syncLiveState(awake, muted, volume, maxVolume);
        updateTvStatusIcons();
        syncMediaNotification();
    }

    @Override
    public void onVoiceSession(boolean active, int sessionId) {
        uiHandler.removeCallbacks(tvVoiceFallbackTask);
        if (active) {
            awaitingTvVoiceBegin = false;
            if (!voiceStreamer.start(client, sessionId, () -> showToast(R.string.toast_voice_done))) {
                launchPhoneSpeechRecognizer();
            } else {
                haptic.voiceAwake();
                showToast(R.string.toast_voice_streaming);
            }
        } else {
            awaitingTvVoiceBegin = false;
            voiceStreamer.stop(false);
        }
    }

    private void syncMediaNotification() {
        if (mediaNotif == null) return;
        if (notifRemoteEnabled && client != null && client.isConnected()) {
            mediaNotif.show(selectedDeviceId, selectedName, tvMuted);
        } else if (!notifRemoteEnabled) {
            mediaNotif.dismiss();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF_PERM && notifRemoteEnabled) {
            syncMediaNotification();
        } else if (requestCode == REQ_AUDIO_PERM) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (granted) {
                startVoiceInput();
            } else {
                launchPhoneSpeechRecognizer();
            }
        }
    }

    private void updateTvStatusIcons() {
        if (muteIconView != null) {
            muteIconView.setColor(tvMuted ? theme.accent : theme.text);
        }
        if (powerIconView != null) {
            powerIconView.setColor(!tvAwake ? theme.accent : theme.text);
        }
    }

    @Override
    public void onImeUpdate(String text, int start, int end, String label, boolean showRequested, boolean fieldChanged) {
        if (showRequested && !keyboardMode && client.isConnected()) {
            setKeyboardMode(true);
        }
    }

    private void updateHeaderStatus(AtvRemoteClient.State state, String host, String label) {
        if (deviceLabel == null || splitLeft == null || splitRight == null) return;
        String title = (label != null && !label.isEmpty()) ? label : selectedName;
        boolean connected = (state == AtvRemoteClient.State.CONNECTED);

        int bgCol = connected ? theme.accent : theme.surface;
        int fgCol = connected ? theme.onAccent : theme.text;
        if (bgCol != splitBgColor) {
            UiDrawables.animateFillColor(splitLeft, splitLeftBg, splitBgColor, bgCol, 220L);
            UiDrawables.animateFillColor(splitRight, splitRightBg, splitBgColor, bgCol, 220L);
            splitBgColor = bgCol;
        }
        deviceLabel.setTextColor(fgCol);
        tvIconView.setColor(fgCol);
        chevronIcon.setColor(fgCol);

        switch (state) {
            case CONNECTED:
                if (pinDialog != null) {
                    dismissSafe(pinDialog);
                    pinDialog = null;
                    pinInput = null;
                    pinPositiveBtn = null;
                }
                deviceLabel.setText(title != null ? title : getString(R.string.choose_tv));
                break;
            case CONNECTING:
            case PAIRING:
                if (SystemClock.uptimeMillis() < wolGraceUntilMs) {
                    deviceLabel.setText(R.string.status_waking);
                } else {
                    deviceLabel.setText(title != null ? title + "…" : getString(R.string.searching_tv));
                }
                break;
            case DISCONNECTED:
            default:
                if (SystemClock.uptimeMillis() < wolGraceUntilMs) {
                    deviceLabel.setText(R.string.status_waking);
                } else if (title != null && !title.isEmpty()) {
                    deviceLabel.setText(title);
                } else {
                    deviceLabel.setText(knownDevices.isEmpty() ? R.string.searching_tv : R.string.choose_tv);
                }
                break;
        }
    }

    @Override
    public void onPinRequired(String name, String host) {
        dismissSafe(pinDialog);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(theme.surfaceMenu, dp(28)));
        card.setPadding(dp(24), dp(22), dp(24), dp(18));

        TextView titleTv = new TextView(this);
        titleTv.setText(getString(R.string.dlg_pin_title, name));
        titleTv.setTextColor(theme.text);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        titleTv.setTypeface(TF_MEDIUM);
        card.addView(titleTv, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(16)));

        pinInput = new EditText(this);
        pinInput.setHint(R.string.dlg_pin_hint);
        pinInput.setHintTextColor(theme.muted);
        pinInput.setTextColor(theme.text);
        pinInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        pinInput.setBackground(roundRect(theme.surfaceHi, dp(16)));
        pinInput.setPadding(dp(16), dp(14), dp(16), dp(14));
        pinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pinInput.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(6),
                (source, start, end, dest, dstart, dend) -> {
                    if (source == null) return null;
                    StringBuilder sb = new StringBuilder(end - start);
                    for (int i = start; i < end; i++) {
                        char ch = Character.toUpperCase(source.charAt(i));
                        if ((ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F')) {
                            sb.append(ch);
                        }
                    }
                    return sb.toString();
                }
        });
        pinInput.setSingleLine(true);
        card.addView(pinInput, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(20)));

        final Runnable doSubmitPin = () -> {
            if (pinInput == null || pinPositiveBtn == null || !pinPositiveBtn.isEnabled()) return;
            String raw = pinInput.getText().toString().trim().toUpperCase(Locale.US);
            String clean = raw.replaceAll("[^0-9A-F]", "");
            if (clean.length() != 6) {
                haptic.reject();
                showToast(R.string.err_pin_len);
                return;
            }
            pinPositiveBtn.setEnabled(false);
            pinInput.setEnabled(false);
            client.submitPin(clean);
        };

        pinInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (s != null && s.length() == 6) {
                    doSubmitPin.run();
                }
            }
        });

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        TextView cancelBtn = makeDialogButton(getString(R.string.dlg_cancel), Color.TRANSPARENT, theme.text, () -> {
            dismissSafe(pinDialog);
            pinDialog = null;
            pinInput = null;
            pinPositiveBtn = null;
            client.cancelPairing();
        });
        pinPositiveBtn = makeDialogButton(getString(R.string.dlg_pair), theme.accent, theme.onAccent, doSubmitPin);

        actions.addView(cancelBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), 0, 0, dp(8), 0));
        actions.addView(pinPositiveBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        card.addView(actions);

        pinDialog = createMaterialDialog(card, false);
        if (pinDialog.getWindow() != null) {
            pinDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        pinDialog.show();
        pinInput.requestFocus();
    }

    @Override
    public void onPaired(String deviceId, String name, String host, String certFingerprint) {
        if (pinInput != null) {
            try {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(pinInput.getWindowToken(), 0);
            } catch (Throwable ignored) {}
        }
        dismissSafe(pinDialog);
        pinDialog = null;
        pinInput = null;
        pinPositiveBtn = null;
        discovery.markPaired(deviceId, host, certFingerprint);
        DiscoveryManager.Device updated = discovery.findByHost(host);
        if (updated != null) {
            selectedDeviceId = updated.id;
            discovery.setLastDevice(updated.id, host);
        }
        haptic.confirm();
        showToast(getString(R.string.toast_paired, name));
    }

    @Override
    public void onError(int errorCode, String host, String detail) {
        switch (errorCode) {
            case AtvRemoteClient.ERR_PIN_LEN:
                if (pinPositiveBtn != null) pinPositiveBtn.setEnabled(true);
                if (pinInput != null) { pinInput.setEnabled(true); pinInput.requestFocus(); }
                haptic.reject();
                showToast(R.string.err_pin_len);
                break;
            case AtvRemoteClient.ERR_PIN_MISMATCH:
                if (pinPositiveBtn != null) pinPositiveBtn.setEnabled(true);
                if (pinInput != null) { pinInput.setEnabled(true); pinInput.setText(""); pinInput.requestFocus(); }
                haptic.reject();
                showToast(R.string.err_pin_mismatch);
                break;
            case AtvRemoteClient.ERR_TV_REJECTED:
                dismissSafe(pinDialog);
                pinDialog = null; pinInput = null; pinPositiveBtn = null;
                haptic.reject();
                showToast(R.string.err_tv_rejected);
                break;
            case AtvRemoteClient.ERR_PAIR_CLOSED:
                dismissSafe(pinDialog);
                pinDialog = null; pinInput = null; pinPositiveBtn = null;
                showToast(R.string.err_pair_closed);
                break;
            case AtvRemoteClient.ERR_CONN:
            default:
                dismissSafe(pinDialog);
                pinDialog = null; pinInput = null; pinPositiveBtn = null;
                if (discovery != null) discovery.markOffline(selectedDeviceId, host);
                if (SystemClock.uptimeMillis() < wolGraceUntilMs) {
                    // TV is still waking after WoL; keep silent and let reconnectTask retry
                    break;
                }
                if (reconnectAttempts == 0) {
                    String targetLabel = (selectedName != null && !selectedName.isEmpty())
                            ? selectedName : ((host != null && !host.isEmpty()) ? host : "TV");
                    showToast(getString(R.string.err_conn, targetLabel));
                }
                break;
        }
    }

    // --- Header Dropdown Menu ---

    private void showOptionsMenu(View anchor) {
        if (menuPopup != null && menuPopup.isShowing()) {
            menuPopup.dismiss();
            return;
        }

        int menuWidth = Math.max(dp(224), anchor.getWidth());
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackground(roundRect(theme.surfaceMenu, dp(16)));
        container.setPadding(0, dp(6), 0, dp(6));

        addMenuItem(container, VectorIcons.SELECT_DEVICE, getString(R.string.menu_select_device), false, () -> {
            haptic.tick();
            menuPopup.dismiss();
            showDevicePickerSheet();
        });

        AtvRemoteClient.State st = client.getState();
        if (st != AtvRemoteClient.State.DISCONNECTED) {
            int discLabelRes = (st == AtvRemoteClient.State.CONNECTED)
                    ? R.string.menu_disconnect : R.string.menu_cancel_connect;
            addMenuItem(container, VectorIcons.DISCONNECT, getString(discLabelRes), false, () -> {
                haptic.backStep();
                menuPopup.dismiss();
                userDisconnected = true;
                wolGraceUntilMs = 0L;
                uiHandler.removeCallbacks(reconnectTask);
                client.disconnect();
            });
        }

        addMenuDivider(container);

        boolean isDpad = touchpad.isDpadMode();
        addMenuItem(container, VectorIcons.SWIPE, getString(R.string.menu_swipe_control), !gamepadMode && !isDpad, () -> {
            if (gamepadMode || touchpad.isDpadMode()) haptic.modeSwitch(false); else haptic.tick();
            setGamepadMode(false, true);
            touchpad.setDpadMode(false);
            uiPrefs.edit().putBoolean(KEY_DPAD, false).putBoolean(KEY_GAMEPAD, false).apply();
            menuPopup.dismiss();
        });

        addMenuItem(container, VectorIcons.DPAD, getString(R.string.menu_dpad_control), !gamepadMode && isDpad, () -> {
            if (gamepadMode || !touchpad.isDpadMode()) haptic.modeSwitch(true); else haptic.tick();
            setGamepadMode(false, true);
            touchpad.setDpadMode(true);
            uiPrefs.edit().putBoolean(KEY_DPAD, true).putBoolean(KEY_GAMEPAD, false).apply();
            menuPopup.dismiss();
        });

        addMenuItem(container, VectorIcons.GAMEPAD, getString(R.string.menu_gamepad_control), gamepadMode, () -> {
            if (!gamepadMode) haptic.modeSwitch(true); else haptic.tick();
            setGamepadMode(true, true);
            uiPrefs.edit().putBoolean(KEY_GAMEPAD, true).apply();
            menuPopup.dismiss();
        });

        menuPopup = new PopupWindow(container, menuWidth, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        menuPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        menuPopup.setElevation(dp(12));
        menuPopup.setOnDismissListener(() -> setSplitMenuOpenStyle(false));

        setSplitMenuOpenStyle(true);
        menuPopup.showAsDropDown(anchor, 0, dp(10));
        UiDrawables.animatePopupEnter(container);
    }

    private void addMenuItem(LinearLayout parent, int iconKind, String label, boolean selected, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        row.setMinimumHeight(dp(48));
        UiDrawables.attachPressScale(row, 0.97f);
        row.setOnClickListener(v -> action.run());

        VectorIcons.IconView iv = new VectorIcons.IconView(this, iconKind, selected ? theme.accent : theme.text);
        row.addView(iv, lp(dp(22), dp(22), 0, 0, dp(14), 0));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(selected ? theme.accent : theme.text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tv.setSingleLine(true);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (selected) {
            VectorIcons.IconView chk = new VectorIcons.IconView(this, VectorIcons.CHECK, theme.accent);
            row.addView(chk, lp(dp(20), dp(20), dp(8), 0, 0, 0));
        }

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
    }

    private void addMenuDivider(LinearLayout parent) {
        View div = new View(this);
        div.setBackgroundColor(theme.divider);
        parent.addView(div, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1), 0, dp(6), 0, dp(6)));
    }

    // --- Material You 5-Step Sliders & Voice Settings Bottom Sheet ---

    private void showTouchpadSettingsSheet() {
        dismissSafe(settingsSheet);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundRectRadii(theme.surface, dp(28), dp(28), 0, 0));
        sheet.setPadding(dp(24), dp(14), dp(24), dp(28));

        // Drag handle pill
        View handle = new View(this);
        handle.setBackground(roundRect(theme.outline, dp(2)));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(18);
        sheet.addView(handle, hLp);

        TextView titleTv = new TextView(this);
        titleTv.setText(R.string.sheet_settings_title);
        titleTv.setTextColor(theme.text);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
        titleTv.setTypeface(TF_MEDIUM);
        sheet.addView(titleTv, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(20)));

        // 1. Swipe Sensitivity (5-step Material You discrete slider)
        final TextView sensValTv = new TextView(this);
        sheet.addView(makeSliderHeader(getString(R.string.label_sensitivity), sensValTv));
        sensValTv.setText((touchpad.getSensitivity() + 1) + " / 5");
        M3SliderView sensSlider = new M3SliderView(this, theme, haptic, 5, touchpad.getSensitivity(), val -> {
            touchpad.setSensitivity(val);
            uiPrefs.edit().putInt(KEY_SENS, val).apply();
            sensValTv.setText((val + 1) + " / 5");
        });
        sensSlider.setContentDescription(getString(R.string.label_sensitivity));
        sheet.addView(sensSlider, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42), 0, dp(4), 0, dp(18)));

        // 2. Scroll Inertia Tail (5-step Material You discrete slider)
        final TextView tailValTv = new TextView(this);
        sheet.addView(makeSliderHeader(getString(R.string.label_scroll_tail), tailValTv));
        tailValTv.setText(formatTailLabel(touchpad.getScrollTail()));
        M3SliderView tailSlider = new M3SliderView(this, theme, haptic, 5, touchpad.getScrollTail(), val -> {
            touchpad.setScrollTail(val);
            uiPrefs.edit().putInt(KEY_TAIL, val).apply();
            tailValTv.setText(formatTailLabel(val));
        });
        tailSlider.setContentDescription(getString(R.string.label_scroll_tail));
        sheet.addView(tailSlider, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42), 0, dp(4), 0, dp(20)));

        // 3. Voice language 3-segment Material You pill (Auto / RU / EN)
        TextView voiceLabel = new TextView(this);
        voiceLabel.setText(R.string.label_voice_lang);
        voiceLabel.setTextColor(theme.text);
        voiceLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        voiceLabel.setTypeface(TF_MEDIUM);
        sheet.addView(voiceLabel, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(10)));

        LinearLayout segRow = new LinearLayout(this);
        segRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] segBtns = new TextView[3];
        int[] segLabels = {R.string.voice_auto, R.string.voice_ru, R.string.voice_en};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView seg = new TextView(this);
            seg.setText(segLabels[i]);
            seg.setGravity(Gravity.CENTER);
            seg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            seg.setTypeface(TF_MEDIUM);
            segBtns[i] = seg;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i < 2) slp.rightMargin = dp(4);
            segRow.addView(seg, slp);
        }
        Runnable refreshVoiceSegs = () -> {
            for (int i = 0; i < 3; i++) {
                boolean active = (voiceLangMode == i);
                float tl = (i == 0) ? dp(21) : dp(8);
                float tr = (i == 2) ? dp(21) : dp(8);
                segBtns[i].setBackground(roundRectRadii(active ? theme.accent : theme.surfaceHi, tl, tr, tr, tl));
                segBtns[i].setTextColor(active ? theme.onAccent : theme.text);
                segBtns[i].setSelected(active);
            }
        };
        refreshVoiceSegs.run();
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            segBtns[i].setOnClickListener(v -> {
                haptic.click();
                voiceLangMode = idx;
                uiPrefs.edit().putInt(KEY_VOICE_LANG, idx).apply();
                refreshVoiceSegs.run();
            });
        }
        sheet.addView(segRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42), 0, 0, 0, dp(18)));

        // 4. Haptic strength: 10-stop slider + ON/OFF pill
        LinearLayout hapHead = new LinearLayout(this);
        hapHead.setOrientation(LinearLayout.HORIZONTAL);
        hapHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView hapLabel = new TextView(this);
        hapLabel.setText(R.string.label_haptic);
        hapLabel.setTextColor(theme.text);
        hapLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        hapLabel.setTypeface(TF_MEDIUM);
        hapHead.addView(hapLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView hapValTv = new TextView(this);
        hapValTv.setTextColor(theme.accent);
        hapValTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        hapValTv.setTypeface(TF_MEDIUM);
        hapValTv.setPadding(dp(14), dp(6), dp(14), dp(6));
        Runnable refreshHap = () -> {
            boolean en = haptic.isEnabled();
            hapValTv.setText(en ? (haptic.getLevel() + 1) + " / 10" : getString(R.string.haptic_off));
            hapValTv.setBackground(roundRect(en ? theme.surfaceHi : theme.surface, dp(14)));
            hapValTv.setTextColor(en ? theme.accent : theme.muted);
        };
        refreshHap.run();
        hapValTv.setOnClickListener(v -> {
            boolean next = !haptic.isEnabled();
            haptic.setEnabled(next);
            uiPrefs.edit().putBoolean(KEY_HAPTIC, next).apply();
            if (next) haptic.okForceClick();
            refreshHap.run();
        });
        hapHead.addView(hapValTv);
        sheet.addView(hapHead, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        M3SliderView hapSlider = new M3SliderView(this, theme, haptic, HapticHelper.LEVELS, haptic.getLevel(), val -> {
            haptic.setLevel(val);
            if (!haptic.isEnabled()) {
                haptic.setEnabled(true);
                uiPrefs.edit().putBoolean(KEY_HAPTIC, true).apply();
            }
            uiPrefs.edit().putInt(KEY_HAPTIC_LEVEL, val).apply();
            refreshHap.run();
            uiHandler.removeCallbacks(hapPreviewTask);
            uiHandler.postDelayed(hapPreviewTask, 110L);
        }, false);
        hapSlider.setContentDescription(getString(R.string.label_haptic));
        sheet.addView(hapSlider, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42), 0, dp(4), 0, dp(18)));

        // 5. Theme 3-segment Material You pill (Auto / Light / Dark)
        TextView themeLabel = new TextView(this);
        themeLabel.setText(R.string.label_theme);
        themeLabel.setTextColor(theme.text);
        themeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        themeLabel.setTypeface(TF_MEDIUM);
        sheet.addView(themeLabel, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(10)));

        LinearLayout themeSegRow = new LinearLayout(this);
        themeSegRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] themeBtns = new TextView[3];
        int[] themeLabels = {R.string.theme_auto, R.string.theme_light, R.string.theme_dark};
        for (int i = 0; i < 3; i++) {
            TextView seg = new TextView(this);
            seg.setText(themeLabels[i]);
            seg.setGravity(Gravity.CENTER);
            seg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            seg.setTypeface(TF_MEDIUM);
            themeBtns[i] = seg;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i < 2) slp.rightMargin = dp(4);
            themeSegRow.addView(seg, slp);
        }
        for (int i = 0; i < 3; i++) {
            boolean active = (themeMode == i);
            float tl = (i == 0) ? dp(21) : dp(8);
            float tr = (i == 2) ? dp(21) : dp(8);
            themeBtns[i].setBackground(roundRectRadii(active ? theme.accent : theme.surfaceHi, tl, tr, tr, tl));
            themeBtns[i].setTextColor(active ? theme.onAccent : theme.text);
            themeBtns[i].setSelected(active);
            final int idx = i;
            themeBtns[i].setOnClickListener(v -> {
                if (themeMode == idx) return;
                haptic.click();
                dismissSafe(settingsSheet);
                applyThemeMode(idx);
                showTouchpadSettingsSheet();
            });
        }
        sheet.addView(themeSegRow, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(42), 0, 0, 0, dp(18)));

        // 6-9. Material 3 Expressive Segmented List Group (top 22/6, mid 6/6, bottom 6/22, 2dp gap)
        sheet.addView(makeSettingsToggleRow(getString(R.string.label_notif_remote), notifRemoteEnabled, dp(22), dp(6), next -> {
            notifRemoteEnabled = next;
            uiPrefs.edit().putBoolean(KEY_NOTIF_REMOTE, next).apply();
            if (next) {
                if (Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM);
                }
                syncMediaNotification();
            } else if (mediaNotif != null) {
                mediaNotif.dismiss();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(2)));

        sheet.addView(makeSettingsToggleRow(getString(R.string.label_tv_voice_pcm), tvVoicePcmEnabled, dp(6), dp(6), next -> {
            tvVoicePcmEnabled = next;
            uiPrefs.edit().putBoolean(KEY_TV_VOICE_PCM, next).apply();
            if (next && Build.VERSION.SDK_INT >= 23
                    && checkSelfPermission("android.permission.RECORD_AUDIO")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_AUDIO_PERM);
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(2)));

        sheet.addView(makeSettingsToggleRow(getString(R.string.label_keep_screen), keepScreenOn, dp(6), dp(6), next -> {
            keepScreenOn = next;
            uiPrefs.edit().putBoolean(KEY_KEEP_SCREEN, next).apply();
            configureSystemBars();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(2)));

        // 9. App Updates (bottom segment of M3 group, single-button check / download / install)
        if (updater == null) updater = new UpdateManager(this);
        LinearLayout updRow = new LinearLayout(this);
        updRow.setOrientation(LinearLayout.HORIZONTAL);
        updRow.setGravity(Gravity.CENTER_VERTICAL);
        updRow.setPadding(dp(18), dp(12), dp(14), dp(12));
        updRow.setBackground(roundRectRadii(theme.surfaceHi, dp(6), dp(6), dp(22), dp(22)));

        LinearLayout updTextCol = new LinearLayout(this);
        updTextCol.setOrientation(LinearLayout.VERTICAL);

        TextView updTitle = new TextView(this);
        updTitle.setText(R.string.settings_updates);
        updTitle.setTextColor(theme.text);
        updTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        updTitle.setTypeface(TF_MEDIUM);
        updTextCol.addView(updTitle);

        TextView updSub = new TextView(this);
        updSub.setText("v" + updater.getCurrentVersion());
        updSub.setTextColor(theme.muted);
        updSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        updTextCol.addView(updSub);

        updRow.addView(updTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView updBtn = new TextView(this);
        updBtn.setGravity(Gravity.CENTER);
        updBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        updBtn.setTypeface(TF_MEDIUM);
        updBtn.setPadding(dp(14), 0, dp(14), 0);
        final GradientDrawable updBtnBg = roundRect(theme.surface, dp(16));
        updBtn.setBackground(updBtnBg);
        UiDrawables.attachPressScale(updBtn, 0.94f, haptic::buttonDown);

        final Runnable refreshUpdBtn = () -> {
            if (updater == null) return;
            updateSettingsBadge();
            if (updater.isCachedReady()) {
                updBtn.setText(getString(R.string.update_install, updater.getAvailableVersion()));
                updBtnBg.setColor(theme.accent2);
                updBtn.setTextColor(theme.onAccent2);
            } else if (updater.isUpdateAvailable()) {
                updBtn.setText(getString(R.string.update_download, updater.getAvailableVersion()));
                updBtnBg.setColor(theme.accent2);
                updBtn.setTextColor(theme.onAccent2);
            } else {
                updBtn.setText(R.string.update_check);
                updBtnBg.setColor(theme.surface);
                updBtn.setTextColor(theme.text);
            }
            updBtn.setEnabled(true);
        };
        refreshUpdBtn.run();

        updBtn.setOnClickListener(v -> {
            if (updater == null || updater.isBusy()) return;
            haptic.click();
            if (updater.isCachedReady()) {
                boolean launched = updater.installCachedApk(this);
                if (!launched) {
                    pendingInstallAfterPerm = true;
                    showToast(R.string.update_allow_unknown);
                }
                return;
            }
            if (updater.isUpdateAvailable()) {
                updBtn.setEnabled(false);
                updBtn.setText(getString(R.string.update_downloading, 0));
                updater.downloadUpdate(new UpdateManager.DownloadCallback() {
                    @Override
                    public void onProgress(int percent) {
                        updBtn.setText(getString(R.string.update_downloading, percent));
                    }

                    @Override
                    public void onReady() {
                        refreshUpdBtn.run();
                        haptic.confirm();
                        boolean launched = updater.installCachedApk(MainActivity.this);
                        if (!launched) {
                            pendingInstallAfterPerm = true;
                            showToast(R.string.update_allow_unknown);
                        }
                    }

                    @Override
                    public void onError() {
                        refreshUpdBtn.run();
                        haptic.reject();
                        showToast(R.string.update_err);
                    }
                });
                return;
            }
            updBtn.setEnabled(false);
            updBtn.setText(R.string.update_checking);
            updater.checkNow((avail, ver, err) -> {
                refreshUpdBtn.run();
                if (err) {
                    haptic.reject();
                    showToast(R.string.update_err);
                } else if (!avail) {
                    showToast(R.string.update_none);
                } else {
                    haptic.confirm();
                }
            });
        });

        updRow.addView(updBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        sheet.addView(updRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sheetScroll = new ScrollView(this);
        sheetScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sheetScroll.addView(sheet);

        settingsSheet = createBottomSheetDialog(sheetScroll, sheetScroll);
        settingsSheet.show();
    }

    private interface OnToggleChange {
        void onToggle(boolean enabled);
    }

    private View makeSettingsToggleRow(String label, boolean initial, float topR, float botR, OnToggleChange onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundRectRadii(theme.surfaceHi, topR, topR, botR, botR));
        row.setPadding(dp(18), dp(13), dp(14), dp(13));

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(theme.text);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        lbl.setTypeface(TF_MEDIUM);
        row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final M3SwitchView m3Switch = new M3SwitchView(this, theme, initial);
        row.addView(m3Switch, lp(dp(52), dp(32), dp(12), 0, 0, 0));

        UiDrawables.attachPressScale(row, 0.97f, haptic::buttonDown);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(m3Switch.isChecked());
            }
        });
        row.setOnClickListener(v -> {
            boolean next = !m3Switch.isChecked();
            haptic.toggleSwitch(next);
            m3Switch.setChecked(next, true);
            if (onChange != null) onChange.onToggle(next);
        });
        return row;
    }

    private LinearLayout makeSliderHeader(String title, TextView valueTv) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(this);
        lbl.setText(title);
        lbl.setTextColor(theme.text);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        lbl.setTypeface(TF_MEDIUM);
        row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        valueTv.setTextColor(theme.accent);
        valueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        valueTv.setTypeface(TF_MEDIUM);
        row.addView(valueTv);
        return row;
    }

    private String formatTailLabel(int val) {
        return val == 0 ? getString(R.string.tail_off) : (val + 1) + " / 5";
    }

    // --- Device Picker Bottom Sheet ---

    private void showDevicePickerSheet() {
        dismissSafe(devicesSheet);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(roundRectRadii(theme.surface, dp(28), dp(28), 0, 0));
        sheet.setPadding(0, dp(14), 0, dp(28));

        // Drag handle pill for swipe-down dismiss
        View handle = new View(this);
        handle.setBackground(roundRect(theme.outline, dp(2)));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(16);
        sheet.addView(handle, hLp);

        TextView titleTv = new TextView(this);
        titleTv.setText(R.string.dlg_devices_title);
        titleTv.setTextColor(theme.text);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        titleTv.setPadding(dp(24), 0, dp(24), dp(18));
        sheet.addView(titleTv);

        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        if (pb.getIndeterminateDrawable() != null) {
            pb.getIndeterminateDrawable().setTint(theme.accent);
        }
        sheet.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        final Runnable hidePbTask = () -> {
            pb.setIndeterminate(false);
            pb.setVisibility(View.INVISIBLE);
        };
        uiHandler.postDelayed(hidePbTask, 4500L);

        TextView sectionTv = new TextView(this);
        sectionTv.setText(R.string.dlg_available_devices);
        sectionTv.setTextColor(theme.text);
        sectionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sectionTv.setLetterSpacing(0.06f);
        sectionTv.setPadding(dp(24), dp(20), dp(24), dp(14));
        sheet.addView(sectionTv);

        ScrollView scroll = new ScrollView(this);
        LinearLayout listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(dp(16), 0, dp(16), 0);
        scroll.addView(listCol);
        devicesSheetList = listCol;
        populateDeviceList(listCol, discovery.getDevices());

        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView helpTv = new TextView(this);
        helpTv.setText(R.string.dlg_devices_help);
        helpTv.setTextColor(theme.muted);
        helpTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        helpTv.setLineSpacing(dp(3), 1f);
        helpTv.setPadding(dp(24), dp(14), dp(24), dp(12));
        sheet.addView(helpTv);

        TextView manualLink = new TextView(this);
        manualLink.setText(R.string.dlg_add_manual);
        manualLink.setTextColor(theme.accent);
        manualLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        manualLink.setPaintFlags(manualLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        manualLink.setPadding(dp(24), dp(4), dp(24), dp(8));
        manualLink.setOnClickListener(v -> {
            haptic.click();
            dismissSafe(devicesSheet);
            showManualIpDialog();
        });
        sheet.addView(manualLink);

        devicesSheet = createBottomSheetDialog(sheet, scroll);
        devicesSheet.setOnDismissListener(d -> {
            uiHandler.removeCallbacks(hidePbTask);
            devicesSheetList = null;
        });
        devicesSheet.show();
    }

    private void populateDeviceList(LinearLayout listCol, List<DiscoveryManager.Device> list) {
        listCol.removeAllViews();
        for (final DiscoveryManager.Device d : list) {
            boolean isActive = ((selectedDeviceId != null && selectedDeviceId.equals(d.id)) || d.host.equals(selectedHost))
                    && client.getState() == AtvRemoteClient.State.CONNECTED;

            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackground(roundRect(isActive ? theme.accent : theme.surfaceHi, dp(32)));
            item.setPadding(dp(20), 0, dp(14), 0);
            attachPressScale(item, 0.97f);

            int fg = isActive ? theme.onAccent : theme.text;
            VectorIcons.IconView tvIc = new VectorIcons.IconView(this, VectorIcons.TV, fg);
            item.addView(tvIc, lp(dp(22), dp(22), 0, 0, dp(14), 0));

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);

            TextView nameTv = new TextView(this);
            nameTv.setText(d.name);
            nameTv.setTextColor(fg);
            nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
            nameTv.setTypeface(TF_MEDIUM);
            labels.addView(nameTv);

            if (!isActive) {
                TextView subTv = new TextView(this);
                String sub = d.host + (d.discovered ? " • online" : "") + (d.mac != null ? " • WoL" : "");
                subTv.setText(sub);
                subTv.setTextColor(theme.muted);
                subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                labels.addView(subTv);
            }

            item.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (isActive) {
                FrameLayout discBtn = new FrameLayout(this);
                discBtn.setBackground(roundRect(theme.accentContainerDark, dp(20)));
                VectorIcons.IconView discIc = new VectorIcons.IconView(this, VectorIcons.DISCONNECT, theme.onAccent);
                discBtn.addView(discIc, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                discBtn.setOnClickListener(v -> {
                    haptic.click();
                    userDisconnected = true;
                    uiHandler.removeCallbacks(reconnectTask);
                    client.disconnect();
                    dismissSafe(devicesSheet);
                });
                item.addView(discBtn, new LinearLayout.LayoutParams(dp(40), dp(40)));
            }

            item.setOnClickListener(v -> {
                haptic.click();
                dismissSafe(devicesSheet);
                if (!isActive) connectToDevice(d);
            });
            item.setOnLongClickListener(v -> {
                haptic.heavy();
                if ((selectedDeviceId != null && selectedDeviceId.equals(d.id)) || d.host.equals(selectedHost)) {
                    userDisconnected = true;
                    client.disconnect();
                    selectedDeviceId = null;
                    selectedHost = null;
                    selectedName = null;
                }
                discovery.removeDevice(d.id, d.host);
                certManager.unpinServerCert(d.id, d.host);
                populateDeviceList(listCol, discovery.getDevices());
                return true;
            });

            listCol.addView(item, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(64), 0, 0, 0, dp(10)));
        }
    }

    private void showManualIpDialog() {
        dismissSafe(manualDialog);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(theme.surfaceMenu, dp(28)));
        card.setPadding(dp(24), dp(22), dp(24), dp(18));

        TextView titleTv = new TextView(this);
        titleTv.setText(R.string.dlg_add_ip_title);
        titleTv.setTextColor(theme.text);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        titleTv.setTypeface(TF_MEDIUM);
        card.addView(titleTv, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(16)));

        final EditText nameEd = new EditText(this);
        nameEd.setHint(R.string.dlg_name_hint);
        nameEd.setHintTextColor(theme.muted);
        nameEd.setTextColor(theme.text);
        nameEd.setBackground(roundRect(theme.surfaceHi, dp(14)));
        nameEd.setPadding(dp(14), dp(12), dp(14), dp(12));
        nameEd.setSingleLine(true);

        final EditText ipEd = new EditText(this);
        ipEd.setHint(R.string.dlg_ip_hint);
        ipEd.setHintTextColor(theme.muted);
        ipEd.setTextColor(theme.text);
        ipEd.setBackground(roundRect(theme.surfaceHi, dp(14)));
        ipEd.setPadding(dp(14), dp(12), dp(14), dp(12));
        ipEd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ipEd.setSingleLine(true);

        final EditText macEd = new EditText(this);
        macEd.setHint(R.string.dlg_mac_hint);
        macEd.setHintTextColor(theme.muted);
        macEd.setTextColor(theme.text);
        macEd.setBackground(roundRect(theme.surfaceHi, dp(14)));
        macEd.setPadding(dp(14), dp(12), dp(14), dp(12));
        macEd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        macEd.setSingleLine(true);

        card.addView(nameEd, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(10)));
        card.addView(ipEd, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(10)));
        card.addView(macEd, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, dp(20)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        TextView cancelBtn = makeDialogButton(getString(R.string.dlg_cancel), Color.TRANSPARENT, theme.text,
                () -> dismissSafe(manualDialog));
        TextView connectBtn = makeDialogButton(getString(R.string.dlg_connect), theme.accent, theme.onAccent, () -> {
            String host = ipEd.getText().toString().trim();
            if (host.isEmpty()) {
                haptic.reject();
                return;
            }
            String name = nameEd.getText().toString().trim();
            String mac = macEd.getText().toString().trim();
            dismissSafe(manualDialog);
            DiscoveryManager.Device added = discovery.addManual(name, host, DiscoveryManager.DEFAULT_PORT, mac);
            if (added != null) connectToDevice(added);
        });

        actions.addView(cancelBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40), 0, 0, dp(8), 0));
        actions.addView(connectBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        card.addView(actions);

        manualDialog = createMaterialDialog(card, true);
        manualDialog.show();
    }

    private TextView makeDialogButton(String label, int bgColor, int fgColor, Runnable onClick) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(fgColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setTypeface(TF_MEDIUM);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(20), 0, dp(20), 0);
        if (bgColor != Color.TRANSPARENT) {
            btn.setBackground(roundRect(bgColor, dp(20)));
        }
        btn.setOnClickListener(v -> {
            haptic.click();
            onClick.run();
        });
        return btn;
    }

    private Dialog createBottomSheetDialog(View content, ScrollView innerScroll) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View swipeWrapped = UiDrawables.wrapSwipeDismissSheet(
                this, d, content, innerScroll, haptic::backStep, haptic::elasticSettle);
        d.setContentView(swipeWrapped);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setWindowAnimations(0);
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int maxW = Math.min(getResources().getDisplayMetrics().widthPixels, dp(640));
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.55f);
        }
        d.setOnShowListener(dlg -> UiDrawables.animateSheetEnter(swipeWrapped));
        return d;
    }

    private Dialog createMaterialDialog(View content, boolean cancelable) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), 0, dp(20), 0);
        wrap.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(wrap);
        d.setCancelable(cancelable);
        d.setCanceledOnTouchOutside(cancelable);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.55f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        d.setOnShowListener(dlg -> UiDrawables.animateDialogEnter(content));
        return d;
    }

    private void startVoiceInput() {
        if (!ensureConnected()) return;
        if (voiceStreamer.isStreaming()) {
            voiceStreamer.stop(true);
            haptic.buttonRelease();
            return;
        }
        if (tvVoicePcmEnabled && !keyboardMode) {
            if (Build.VERSION.SDK_INT >= 23
                    && checkSelfPermission("android.permission.RECORD_AUDIO")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, REQ_AUDIO_PERM);
                return;
            }
            // Request native ATVR v2 voice session (msg 30-32); gracefully fall back to Phone STT if TV doesn't answer
            awaitingTvVoiceBegin = true;
            uiHandler.removeCallbacks(tvVoiceFallbackTask);
            uiHandler.postDelayed(tvVoiceFallbackTask, 1200L);
            client.sendKey(KeyEvent.KEYCODE_SEARCH, AtvRemoteClient.DIR_SHORT);
            return;
        }
        launchPhoneSpeechRecognizer();
    }

    private void launchPhoneSpeechRecognizer() {
        if (!ensureConnected()) return;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        if (voiceLangMode == VOICE_RU) {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU");
            intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true);
        } else if (voiceLangMode == VOICE_EN) {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US");
            intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true);
        } else {
            // Auto: omit hard EXTRA_LANGUAGE so system speech recognizer uses configured device languages
            intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
        }
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT,
                getString(R.string.voice_prompt, selectedName != null ? selectedName : "TV"));
        try {
            startActivityForResult(intent, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            setKeyboardMode(true);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> res = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (res != null && !res.isEmpty() && !TextUtils.isEmpty(res.get(0))) {
                String spoken = normalizeNfc(res.get(0).trim());
                if (client.isConnected()) {
                    haptic.confirm();
                    client.sendText(spoken);
                    showToast(getString(R.string.toast_sent, spoken));
                }
            }
        }
    }

    // --- UI Helpers (delegating to UiDrawables) ---

    private GradientDrawable roundRect(int color, float radiusPx) {
        return UiDrawables.roundRect(color, radiusPx);
    }

    private GradientDrawable roundRectWithStroke(int color, int strokeColor, float radiusPx) {
        return UiDrawables.roundRectWithStroke(this, color, strokeColor, radiusPx);
    }

    private GradientDrawable roundRectRadii(int color, float tl, float tr, float br, float bl) {
        return UiDrawables.roundRectRadii(color, tl, tr, br, bl);
    }

    private GradientDrawable roundRectRadiiWithStroke(int color, int strokeColor, float tl, float tr, float br, float bl) {
        return UiDrawables.roundRectRadiiWithStroke(this, color, strokeColor, tl, tr, br, bl);
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        return UiDrawables.lp(w, h, l, t, r, b);
    }

    private int dp(int v) {
        return UiDrawables.dp(this, v);
    }

    private void attachPressScale(final View target, final float pressedScale) {
        UiDrawables.attachPressScale(target, pressedScale);
    }

    private static void dismissSafe(Dialog d) {
        if (d != null && d.isShowing()) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {}
        }
    }
}
