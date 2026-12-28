// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.widget.RemoteViews;

import java.util.List;

import tenaya.korg1ch.remote.protocol.DiscoveryManager;

/**
 * Compact 4x2 Material 3 Expressive Home Screen Remote Widget with full D-Pad and
 * per-widget TV switcher:
 * Left: Sculpted D-Pad (Up / Down / Left / Right / Accent OK)
 * Right: [TV Switcher · Power · Open] | [Back · Home · Mute] | [Play/Pause · Split Vol-/+]
 */
public final class RemoteWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_CYCLE_DEVICE = "tenaya.korg1ch.remote.WIDGET_CYCLE_DEVICE";
    private static final String PREF_WIDGET = "tenaya_widget_prefs";
    private static final String KEY_DEV_PREFIX = "widget_dev_";

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_CYCLE_DEVICE.equals(intent.getAction())) {
            int appWidgetId = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                DiscoveryManager dm = new DiscoveryManager(context, null);
                cycleDevice(context, dm, appWidgetId);
                AppWidgetManager mgr = AppWidgetManager.getInstance(context);
                updateSingleWidget(context, dm, mgr, appWidgetId);
            }
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        DiscoveryManager dm = new DiscoveryManager(context, null);
        for (int appWidgetId : appWidgetIds) {
            updateSingleWidget(context, dm, appWidgetManager, appWidgetId);
        }
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        SharedPreferences.Editor ed = context.getSharedPreferences(PREF_WIDGET, Context.MODE_PRIVATE).edit();
        for (int id : appWidgetIds) {
            ed.remove(KEY_DEV_PREFIX + id);
        }
        ed.apply();
    }

    private static void cycleDevice(Context ctx, DiscoveryManager dm, int appWidgetId) {
        List<DiscoveryManager.Device> list = dm.getDevices();
        if (list.isEmpty()) return;

        SharedPreferences prefs = ctx.getSharedPreferences(PREF_WIDGET, Context.MODE_PRIVATE);
        String curId = prefs.getString(KEY_DEV_PREFIX + appWidgetId, dm.getLastDeviceId());
        int nextIdx = 0;
        if (curId != null) {
            for (int i = 0; i < list.size(); i++) {
                if (curId.equals(list.get(i).id)) {
                    nextIdx = (i + 1) % list.size();
                    break;
                }
            }
        }
        prefs.edit().putString(KEY_DEV_PREFIX + appWidgetId, list.get(nextIdx).id).apply();
    }

    private static void updateSingleWidget(Context context, DiscoveryManager dm, AppWidgetManager mgr, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_WIDGET, Context.MODE_PRIVATE);
        String savedId = prefs.getString(KEY_DEV_PREFIX + appWidgetId, null);

        DiscoveryManager.Device target = (savedId != null) ? dm.findById(savedId) : null;
        if (target == null && dm.getLastDeviceId() != null) {
            target = dm.findById(dm.getLastDeviceId());
        }
        if (target == null) {
            List<DiscoveryManager.Device> all = dm.getDevices();
            if (!all.isEmpty()) target = all.get(0);
        }

        String devId = target != null ? target.id : null;
        String label = (target != null && target.name != null && !target.name.trim().isEmpty())
                ? target.name.trim()
                : context.getString(R.string.choose_tv);

        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_remote);
        views.setTextViewText(R.id.w_device_name, label);

        // Tap TV name chip to cycle saved TVs on this widget
        Intent cycleIntent = new Intent(context, RemoteWidgetProvider.class);
        cycleIntent.setAction(ACTION_CYCLE_DEVICE);
        cycleIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent cyclePi = PendingIntent.getBroadcast(context, appWidgetId * 20 + 19, cycleIntent, flags);
        views.setOnClickPendingIntent(R.id.w_device_name, cyclePi);

        int base = appWidgetId * 20;
        bindCmd(context, views, R.id.w_up, devId, "up", base + 1);
        bindCmd(context, views, R.id.w_down, devId, "down", base + 2);
        bindCmd(context, views, R.id.w_left, devId, "left", base + 3);
        bindCmd(context, views, R.id.w_right, devId, "right", base + 4);
        bindCmd(context, views, R.id.w_ok, devId, "ok", base + 5);

        bindCmd(context, views, R.id.w_power, devId, "power", base + 6);
        bindOpenApp(context, views, R.id.w_open, base + 7);
        bindCmd(context, views, R.id.w_back, devId, "back", base + 8);
        bindCmd(context, views, R.id.w_home, devId, "home", base + 9);
        bindCmd(context, views, R.id.w_mute, devId, "mute", base + 10);
        bindCmd(context, views, R.id.w_play, devId, "play_pause", base + 11);
        bindCmd(context, views, R.id.w_voldown, devId, "vol_down", base + 12);
        bindCmd(context, views, R.id.w_volup, devId, "vol_up", base + 13);

        mgr.updateAppWidget(appWidgetId, views);
    }

    private static void bindCmd(Context ctx, RemoteViews views, int viewId, String devId, String cmd, int reqCode) {
        Intent i = new Intent(ctx, RemoteCommandReceiver.class);
        i.setAction(RemoteCommandReceiver.ACTION_CMD);
        i.putExtra(RemoteCommandReceiver.EXTRA_CMD, cmd);
        if (devId != null) i.putExtra(RemoteCommandReceiver.EXTRA_DEVICE, devId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, reqCode, i, flags);
        views.setOnClickPendingIntent(viewId, pi);
    }

    private static void bindOpenApp(Context ctx, RemoteViews views, int viewId, int reqCode) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, reqCode, i, flags);
        views.setOnClickPendingIntent(viewId, pi);
    }
}
