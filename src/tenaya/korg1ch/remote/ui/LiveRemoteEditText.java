// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.ui;

import android.content.Context;
import android.os.Build;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.TextAttribute;
import android.widget.EditText;

import java.text.Normalizer;

import tenaya.korg1ch.remote.haptic.HapticHelper;
import tenaya.korg1ch.remote.protocol.AtvRemoteClient;

/**
 * Zero-latency live keyboard EditText.
 * Intercepts IME commitText / setComposingText / replaceText / deleteSurroundingText / key events
 * directly and streams deltas to the TV without echoing text locally on the phone.
 */
public final class LiveRemoteEditText extends EditText {
    private final AtvRemoteClient client;
    private final HapticHelper haptic;
    private String composing = "";

    public LiveRemoteEditText(Context ctx, AtvRemoteClient client, HapticHelper haptic) {
        super(ctx);
        this.client = client;
        this.haptic = haptic;
    }

    public void resetComposing() {
        composing = "";
    }

    private void syncDelta(String rawNext, boolean finish) {
        String nextComposing = (rawNext == null || rawNext.isEmpty())
                ? "" : Normalizer.normalize(rawNext, Normalizer.Form.NFC);
        if (!client.isConnected()) {
            composing = finish ? "" : nextComposing;
            return;
        }
        String prev = composing;
        int prefix = 0;
        int minLen = Math.min(prev.length(), nextComposing.length());
        while (prefix < minLen && prev.charAt(prefix) == nextComposing.charAt(prefix)) {
            prefix++;
        }
        int deletes = prev.length() - prefix;
        String added = nextComposing.substring(prefix);

        for (int i = 0; i < deletes; i++) {
            client.sendKey(KeyEvent.KEYCODE_DEL, AtvRemoteClient.DIR_SHORT);
        }
        if (!added.isEmpty()) {
            if (added.equals("\n")) {
                haptic.okForceClick();
                client.sendKey(KeyEvent.KEYCODE_ENTER, AtvRemoteClient.DIR_SHORT);
            } else {
                String clean = added.replace("\n", "");
                if (!clean.isEmpty()) {
                    haptic.keystroke(false);
                    client.sendText(clean);
                }
                if (added.contains("\n")) {
                    haptic.okForceClick();
                    client.sendKey(KeyEvent.KEYCODE_ENTER, AtvRemoteClient.DIR_SHORT);
                }
            }
        } else if (deletes > 0) {
            haptic.keystroke(true);
        }
        composing = finish ? "" : nextComposing;
    }

    private void handleDelete(int count) {
        if (count <= 0) return;
        if (client.isConnected()) {
            haptic.keystroke(true);
            for (int i = 0; i < count; i++) {
                client.sendKey(KeyEvent.KEYCODE_DEL, AtvRemoteClient.DIR_SHORT);
            }
        }
        if (!composing.isEmpty()) {
            int keep = Math.max(0, composing.length() - count);
            composing = composing.substring(0, keep);
        }
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        InputConnection base = super.onCreateInputConnection(outAttrs);
        if (base == null) return null;
        outAttrs.imeOptions = EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        if (Build.VERSION.SDK_INT >= 34) {
            return new Api34RemoteInputConnection(base);
        }
        return new BaseRemoteInputConnection(base);
    }

    private class BaseRemoteInputConnection extends InputConnectionWrapper {
        BaseRemoteInputConnection(InputConnection target) {
            super(target, true);
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            if (!composing.isEmpty()) {
                int start = Math.max(0, composing.length() - n);
                return composing.substring(start);
            }
            // Keep soft keyboards aware that Backspace can always delete on the TV side
            return n > 0 ? " " : "";
        }

        @Override
        public CharSequence getTextAfterCursor(int n, int flags) {
            return "";
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            return null;
        }

        @Override
        public boolean setComposingRegion(int start, int end) {
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            syncDelta(text == null ? "" : text.toString(), false);
            return true;
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            syncDelta(text == null ? "" : text.toString(), true);
            return true;
        }

        @Override
        public boolean finishComposingText() {
            composing = "";
            return true;
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            handleDelete(beforeLength);
            return true;
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            handleDelete(beforeLength);
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            if (event != null) {
                int code = event.getKeyCode();
                if (code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_FORWARD_DEL) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) handleDelete(1);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        composing = "";
                        if (client.isConnected()) {
                            haptic.okForceClick();
                            client.sendKey(KeyEvent.KEYCODE_ENTER, AtvRemoteClient.DIR_SHORT);
                        }
                    }
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int uni = event.getUnicodeChar();
                    if (uni > 0 && !Character.isISOControl(uni)) {
                        composing = "";
                        if (client.isConnected()) {
                            haptic.keystroke(false);
                            client.sendText(Normalizer.normalize(new String(Character.toChars(uni)), Normalizer.Form.NFC));
                        }
                        return true;
                    }
                }
            }
            return super.sendKeyEvent(event);
        }

        @Override
        public boolean performEditorAction(int editorAction) {
            composing = "";
            if (client.isConnected()) {
                haptic.okForceClick();
                client.sendKey(KeyEvent.KEYCODE_ENTER, AtvRemoteClient.DIR_SHORT);
            }
            return true;
        }
    }

    /** Isolated API 34+ subclass so older Android 5-13 ART verifiers never resolve TextAttribute. */
    private final class Api34RemoteInputConnection extends BaseRemoteInputConnection {
        Api34RemoteInputConnection(InputConnection target) {
            super(target);
        }

        @Override
        public boolean replaceText(int start, int end, CharSequence text, int newCursorPosition,
                                   TextAttribute textAttribute) {
            int del = Math.max(0, end - start);
            if (del > 0 && composing.isEmpty()) {
                handleDelete(del);
            }
            syncDelta(text == null ? "" : text.toString(), true);
            return true;
        }
    }
}
