// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import tenaya.korg1ch.remote.protocol.RemoteActionDispatcher;

/**
 * Headless BroadcastReceiver for Tasker, MacroDroid, Automate, Media Notification buttons,
 * and ADB automation.
 *
 * Example:
 *   adb shell am broadcast -a tenaya.korg1ch.remote.ACTION_CMD \
 *     -n tenaya.korg1ch.remote/.RemoteCommandReceiver --es cmd play_pause
 */
public final class RemoteCommandReceiver extends BroadcastReceiver {
    public static final String ACTION_CMD = "tenaya.korg1ch.remote.ACTION_CMD";
    public static final String EXTRA_CMD = "cmd";
    public static final String EXTRA_DEVICE = "device";
    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_KEYCODE = "keycode";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String cmd = intent.getStringExtra(EXTRA_CMD);
        if (cmd == null || cmd.trim().isEmpty()) return;
        String device = intent.getStringExtra(EXTRA_DEVICE);
        String payload = intent.getStringExtra(EXTRA_URL);
        if (payload == null) payload = intent.getStringExtra(EXTRA_TEXT);
        int keyCode = intent.getIntExtra(EXTRA_KEYCODE, -1);

        RemoteActionDispatcher.get(context).executeCommand(device, cmd, payload, keyCode);
    }
}
