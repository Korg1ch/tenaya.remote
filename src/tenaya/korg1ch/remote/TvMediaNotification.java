// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;

import tenaya.korg1ch.remote.protocol.RemoteActionDispatcher;

/**
 * Optional Lock Screen & Notification Shade mini-remote built on standard Android MediaSession +
 * Notification.MediaStyle (API 21+, zero AndroidX, zero ForegroundService overhead).
 * Exposes Prev / Play-Pause / Next / Mute / Vol+ directly on the lock screen, notification shade,
 * and paired wearables / Bluetooth media buttons.
 */
public final class TvMediaNotification {
    private static final String CHANNEL_ID = "tenaya_remote_media";
    private static final int NOTIF_ID = 4201;

    private final Context appCtx;
    private final NotificationManager nm;
    private MediaSession session;
    private volatile String currentDeviceId;
    private boolean active = false;

    public TvMediaNotification(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
        ensureChannel();
    }

    private void ensureChannel() {
        if (nm == null || Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                appCtx.getString(R.string.label_notif_remote),
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
    }

    @SuppressWarnings("deprecation")
    public void show(final String deviceId, String tvName, boolean muted) {
        if (nm == null) return;
        this.currentDeviceId = deviceId;
        try {
            if (session == null) {
                session = new MediaSession(appCtx, "TenayaRemoteSession");
                session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                        | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
                session.setCallback(new MediaSession.Callback() {
                    @Override public void onPlay() {
                        RemoteActionDispatcher.get(appCtx).executeCommand(currentDeviceId, "play_pause", null, -1);
                    }
                    @Override public void onPause() {
                        RemoteActionDispatcher.get(appCtx).executeCommand(currentDeviceId, "play_pause", null, -1);
                    }
                    @Override public void onSkipToNext() {
                        RemoteActionDispatcher.get(appCtx).executeCommand(currentDeviceId, "next", null, -1);
                    }
                    @Override public void onSkipToPrevious() {
                        RemoteActionDispatcher.get(appCtx).executeCommand(currentDeviceId, "prev", null, -1);
                    }
                });
            }

            long actions = PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                    .build());

            String title = (tvName != null && !tvName.isEmpty()) ? tvName : appCtx.getString(R.string.app_name);
            String sub = muted ? appCtx.getString(R.string.ctrl_status_muted) : appCtx.getString(R.string.tile_subtitle);
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                    .build());
            session.setActive(true);

            Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                    ? new Notification.Builder(appCtx, CHANNEL_ID)
                    : new Notification.Builder(appCtx);

            Intent openIntent = new Intent(appCtx, MainActivity.class);
            openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent contentPi = PendingIntent.getActivity(appCtx, 200, openIntent, piFlags);

            b.setSmallIcon(R.drawable.ic_qs_tile)
                    .setContentTitle(title)
                    .setContentText(sub)
                    .setContentIntent(contentPi)
                    .setOngoing(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .addAction(makeAction(R.drawable.ic_notif_prev, "Prev", deviceId, "prev", 201))
                    .addAction(makeAction(R.drawable.ic_notif_play_pause, "Play/Pause", deviceId, "play_pause", 202))
                    .addAction(makeAction(R.drawable.ic_notif_next, "Next", deviceId, "next", 203))
                    .addAction(makeAction(R.drawable.ic_notif_mute, "Mute", deviceId, "mute", 204))
                    .addAction(makeAction(R.drawable.ic_notif_vol_up, "Vol+", deviceId, "vol_up", 205))
                    .setStyle(new Notification.MediaStyle()
                            .setMediaSession(session.getSessionToken())
                            .setShowActionsInCompactView(0, 1, 2));

            nm.notify(NOTIF_ID, b.build());
            active = true;
        } catch (Throwable ignored) {}
    }

    public void dismiss() {
        active = false;
        if (nm != null) {
            try { nm.cancel(NOTIF_ID); } catch (Throwable ignored) {}
        }
        if (session != null) {
            try {
                session.setActive(false);
                session.release();
            } catch (Throwable ignored) {}
            session = null;
        }
    }

    public boolean isActive() {
        return active;
    }

    @SuppressWarnings("deprecation")
    private Notification.Action makeAction(int iconRes, String title, String deviceId, String cmd, int reqCode) {
        Intent i = new Intent(appCtx, RemoteCommandReceiver.class);
        i.setAction(RemoteCommandReceiver.ACTION_CMD);
        i.putExtra(RemoteCommandReceiver.EXTRA_CMD, cmd);
        if (deviceId != null) i.putExtra(RemoteCommandReceiver.EXTRA_DEVICE, deviceId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(appCtx, reqCode, i, flags);
        return new Notification.Action.Builder(iconRes, title, pi).build();
    }
}
