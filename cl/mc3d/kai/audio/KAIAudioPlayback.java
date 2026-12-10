package cl.mc3d.kai.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.File;

/** Simple JavaSound/Phoenix playback helper for console microphone recordings. */
public final class KAIAudioPlayback {

    public interface Listener {
        void onStarted(AudioFormat format);
        void onStopped();
        void onError(Throwable error);
    }

    // A replaced playback must never close or clear the resources of its successor.
    private static final class PlaybackSession {
        volatile boolean stopRequested;
        volatile SourceDataLine line;
        Thread thread;
    }

    private volatile PlaybackSession session;

    public boolean isPlaying() {
        PlaybackSession current = session;
        Thread t = current == null ? null : current.thread;
        return t != null && t.isAlive();
    }

    public synchronized void play(File file, Listener listener) {
        if (file == null) throw new IllegalArgumentException("file");
        stop();
        PlaybackSession next = new PlaybackSession();
        next.thread = new Thread(() -> runPlayback(next, file, listener), "KAI-AudioPlayback");
        next.thread.setDaemon(true);
        session = next;
        try {
            next.thread.start();
        } catch (RuntimeException | Error failure) {
            session = null;
            throw failure;
        }
    }

    public void stop() {
        PlaybackSession current = session;
        if (current == null) return;
        current.stopRequested = true;
        SourceDataLine line = current.line;
        if (line != null) {
            try { line.stop(); } catch (Throwable ignored) {}
            try { line.close(); } catch (Throwable ignored) {}
        }
    }

    private void runPlayback(PlaybackSession current, File file, Listener listener) {
        AudioInputStream in = null;
        SourceDataLine local = null;
        try {
            if (current.stopRequested) return;
            in = AudioSystem.getAudioInputStream(file);
            if (current.stopRequested) return;
            AudioFormat format = in.getFormat();
            local = AudioSystem.getSourceDataLine(format);
            current.line = local;
            if (current.stopRequested) return;
            local.open(format);
            if (current.stopRequested) return;
            local.start();
            if (current.stopRequested) return;
            if (listener != null) listener.onStarted(format);

            byte[] buffer = new byte[8192];
            int n;
            while (!current.stopRequested && (n = in.read(buffer, 0, buffer.length)) >= 0) {
                if (n > 0) local.write(buffer, 0, n);
            }
            if (!current.stopRequested) local.drain();
        } catch (Throwable failure) {
            if (!current.stopRequested && listener != null) listener.onError(failure);
        } finally {
            if (local != null) {
                try { local.stop(); } catch (Throwable ignored) {}
                try { local.close(); } catch (Throwable ignored) {}
            }
            current.line = null;
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
            // Ownership check and release must be atomic with synchronized play().
            boolean wasCurrent;
            synchronized (this) {
                wasCurrent = session == current;
                if (wasCurrent) session = null;
            }
            // An obsolete session must not report a global playback stop for its successor.
            if (wasCurrent && listener != null) listener.onStopped();
        }
    }
}
