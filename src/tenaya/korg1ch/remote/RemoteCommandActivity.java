// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import tenaya.korg1ch.remote.protocol.RemoteActionDispatcher;

/**
 * Zero-UI transparent trampoline Activity for NFC tags, QR codes, Assistant routines,
 * and deep-link automation URIs:
 *   tenaya://cmd?cmd=play_pause
 *   tenaya://cmd?cmd=wake
 *   tenaya://cmd?cmd=link&url=https://youtu.be/...
 *   tenaya://cmd?cmd=text&text=hello
 */
public final class RemoteCommandActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dispatch(getIntent());
        finish();
        overridePendingTransition(0, 0);
    }

    private void dispatch(Intent intent) {
        if (intent == null) return;
        String cmd = intent.getStringExtra(RemoteCommandReceiver.EXTRA_CMD);
        String device = intent.getStringExtra(RemoteCommandReceiver.EXTRA_DEVICE);
        String payload = intent.getStringExtra(RemoteCommandReceiver.EXTRA_URL);
        if (payload == null) payload = intent.getStringExtra(RemoteCommandReceiver.EXTRA_TEXT);
        int keyCode = intent.getIntExtra(RemoteCommandReceiver.EXTRA_KEYCODE, -1);

        Uri data = intent.getData();
        boolean fromDeepLink = false;
        if (data != null && "tenaya".equalsIgnoreCase(data.getScheme())) {
            fromDeepLink = true;
            String qCmd = data.getQueryParameter("cmd");
            if (qCmd != null && !qCmd.isEmpty()) cmd = qCmd;
            else if (data.getHost() != null && !data.getHost().equalsIgnoreCase("cmd")) {
                cmd = data.getHost();
            }
            String qDev = data.getQueryParameter("device");
            if (qDev != null && !qDev.isEmpty()) device = qDev;
            String qUrl = data.getQueryParameter("url");
            String qText = data.getQueryParameter("text");
            if (qUrl != null && !qUrl.isEmpty()) payload = qUrl;
            else if (qText != null && !qText.isEmpty()) payload = qText;
            String qKey = data.getQueryParameter("keycode");
            if (qKey != null) {
                try {
                    keyCode = Integer.parseInt(qKey.trim());
                } catch (NumberFormatException ignored) {}
            }
        }

        if (cmd == null) return;
        String cleanCmd = cmd.trim().toLowerCase(java.util.Locale.US);
        if (cleanCmd.isEmpty()) return;

        // Sanitize untrusted payloads (especially from BROWSABLE tenaya:// links)
        if (payload != null && payload.length() > 2048) {
            payload = payload.substring(0, 2048);
        }
        if (cleanCmd.equals("link") || cleanCmd.equals("open") || cleanCmd.equals("url")) {
            if (payload == null) return;
            String lowUrl = payload.trim().toLowerCase(java.util.Locale.US);
            if (!(lowUrl.startsWith("http://") || lowUrl.startsWith("https://"))) {
                return; // Reject file://, javascript:, intent:, content:// schemes
            }
        }
        if (cleanCmd.equals("key") && (keyCode < 1 || keyCode > 320)) {
            return;
        }
        if (fromDeepLink && cleanCmd.equals("key")) {
            return; // Raw arbitrary keycodes blocked over public BROWSABLE deep-links
        }

        RemoteActionDispatcher.get(this).executeCommand(device, cleanCmd, payload, keyCode);
    }
}
