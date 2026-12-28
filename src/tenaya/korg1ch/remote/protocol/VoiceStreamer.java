// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

/**
 * Streams 8 kHz 16-bit mono PCM audio from the phone microphone directly into an Android TV
 * Remote Protocol v2 native voice session (RemoteVoicePayload msg 31 / RemoteVoiceEnd msg 32).
 */
public final class VoiceStreamer {
    private static final int SAMPLE_RATE = 8000;
    private static final int CHUNK_BYTES = 1280; // 80 ms of 16-bit 8 kHz mono PCM
    private static final long MAX_DURATION_MS = 8500L;

    public interface Callback {
        void onStopped();
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running = false;
    private volatile int activeSessionId = 0;
    private Thread captureThread;
    private AudioRecord activeRec;
    private AtvRemoteClient activeClient;
    private Callback callback;

    public boolean isStreaming() {
        return running;
    }

    public synchronized boolean start(final AtvRemoteClient client, final int sessionId, final Callback cb) {
        stop(false);
        if (client == null || !client.isConnected()) return false;

        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf, CHUNK_BYTES * 4);
        final AudioRecord rec;
        try {
            rec = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                rec.release();
                return false;
            }
            rec.startRecording();
        } catch (Throwable t) {
            return false;
        }

        running = true;
        activeSessionId = sessionId;
        activeRec = rec;
        activeClient = client;
        callback = cb;

        captureThread = new Thread(() -> {
            byte[] buf = new byte[CHUNK_BYTES];
            long deadline = System.currentTimeMillis() + MAX_DURATION_MS;
            try {
                while (running && client.isConnected() && System.currentTimeMillis() < deadline) {
                    int n = rec.read(buf, 0, buf.length);
                    if (n > 0) {
                        client.sendVoicePayload(sessionId, buf, n);
                    } else if (n < 0) {
                        break;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try { rec.stop(); } catch (Throwable ignored) {}
                try { rec.release(); } catch (Throwable ignored) {}
                synchronized (VoiceStreamer.this) {
                    if (activeRec == rec) activeRec = null;
                }
                boolean wasRunning = running;
                running = false;
                if (wasRunning && client.isConnected()) {
                    client.sendVoiceEnd(sessionId);
                }
                Callback doneCb = callback;
                if (doneCb != null) {
                    main.post(doneCb::onStopped);
                }
            }
        }, "tenaya-voice-pcm");
        captureThread.start();
        return true;
    }

    public synchronized void stop(boolean sendEndFrame) {
        if (!sendEndFrame) callback = null;
        if (!running) return;
        running = false;
        int sid = activeSessionId;
        AtvRemoteClient c = activeClient;
        AudioRecord r = activeRec;
        activeRec = null;
        if (r != null) {
            try { r.stop(); } catch (Throwable ignored) {}
        }
        if (sendEndFrame && c != null && c.isConnected()) {
            c.sendVoiceEnd(sid);
        }
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
    }
}
