package cl.mc3d.kai.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.io.File;

/**
 * Phoenix/KAI microphone recorder extracted from the proven LoopStation flow.
 * JavaSound remains the public door so PhoenixMixerProvider can transparently
 * route Android/Phoenix devices while desktop uses the normal system mixer.
 */
public final class KAIAudioRecorder {

    public interface Listener {
        void onStarted(String lineClass, AudioFormat format, File file);
        void onStopped(File file, AudioFormat sourceFormat, long dataBytes, double durationSeconds);
        void onError(Throwable error);
    }

    // Keep the session owned until its device and WAV writer have been closed.
    // A second capture must not truncate a file still owned by the first.
    private static final class CaptureSession {
        volatile boolean stopRequested;
        volatile TargetDataLine targetLine;
        Thread thread;
    }

    private volatile CaptureSession session;

    public boolean isRecording() {
        return session != null;
    }

    public synchronized void start(File outputWav,
                                   AudioFormat format,
                                   Mixer.Info mixerInfo,
                                   Listener listener) {
        if (session != null) throw new IllegalStateException("Already recording or closing recording");
        if (outputWav == null) throw new IllegalArgumentException("outputWav");
        if (format == null) throw new IllegalArgumentException("format");
        CaptureSession next = new CaptureSession();
        next.thread = new Thread(() -> runCapture(next, outputWav, format, mixerInfo, listener),
                "KAI-AudioRecorder");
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
        CaptureSession current = session;
        if (current == null) return;
        current.stopRequested = true;
        TargetDataLine line = current.targetLine;
        if (line != null) {
            try { line.stop(); } catch (Throwable ignored) {}
            try { line.close(); } catch (Throwable ignored) {}
        }
    }

    private void runCapture(CaptureSession current,
                            File outputWav,
                            AudioFormat requestedFormat,
                            Mixer.Info mixerInfo,
                            Listener listener) {
        TargetDataLine localLine = null;
        KAIWavStreamWriter writer = null;
        AudioFormat actualFormat = requestedFormat;
        long dataBytes = 0L;
        try {
            if (current.stopRequested) return;
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, requestedFormat);
            if (mixerInfo == null) {
                localLine = AudioSystem.getTargetDataLine(requestedFormat);
            } else {
                Mixer mixer = AudioSystem.getMixer(mixerInfo);
                if (!mixer.isLineSupported(info)) {
                    throw new IllegalArgumentException("Selected input device does not support " + requestedFormat);
                }
                localLine = (TargetDataLine) mixer.getLine(info);
            }
            current.targetLine = localLine;
            if (current.stopRequested) return;
            localLine.open(requestedFormat);
            if (current.stopRequested) return;
            actualFormat = localLine.getFormat();
            writer = new KAIWavStreamWriter(outputWav, actualFormat);
            if (current.stopRequested) return;
            localLine.start();
            if (current.stopRequested) return;

            if (listener != null) listener.onStarted(localLine.getClass().getName(), actualFormat, outputWav);

            int frameSize = Math.max(1, actualFormat.getFrameSize());
            int bufferSize = Math.max(8192, frameSize * 2048);
            bufferSize -= bufferSize % frameSize;
            byte[] buffer = new byte[bufferSize];

            while (!current.stopRequested) {
                int n = localLine.read(buffer, 0, buffer.length);
                if (n <= 0) continue;
                int aligned = n - (n % frameSize);
                if (aligned > 0) {
                    writer.write(buffer, 0, aligned);
                    dataBytes += aligned;
                }
            }
        } catch (Throwable failure) {
            if (!current.stopRequested && listener != null) listener.onError(failure);
        } finally {
            if (localLine != null) {
                try { localLine.stop(); } catch (Throwable ignored) {}
                try { localLine.close(); } catch (Throwable ignored) {}
            }
            current.targetLine = null;

            if (writer != null) {
                try {
                    writer.close();
                } catch (Throwable closeFailure) {
                    if (listener != null) {
                        try { listener.onError(closeFailure); } catch (Throwable ignored) {}
                    }
                }
            }

            try {
                if (dataBytes > 0L && listener != null) {
                    int frameSize = Math.max(1, actualFormat.getFrameSize());
                    float frameRate = actualFormat.getFrameRate() > 0.0f
                            ? actualFormat.getFrameRate() : actualFormat.getSampleRate();
                    double seconds = frameRate > 0.0f
                            ? dataBytes / (frameSize * (double) frameRate) : 0.0;
                    listener.onStopped(outputWav, actualFormat, dataBytes, seconds);
                } else if (writer != null && dataBytes == 0L && outputWav.isFile()) {
                    try { outputWav.delete(); } catch (Throwable ignored) {}
                }
            } finally {
                // Do not release ownership before callbacks, WAV finalization and cleanup.
                synchronized (this) {
                    if (session == current) session = null;
                }
            }
        }
    }
}
