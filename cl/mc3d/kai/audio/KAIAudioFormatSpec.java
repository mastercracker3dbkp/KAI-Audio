package cl.mc3d.kai.audio;

import javax.sound.sampled.AudioFormat;
import java.util.Locale;

/**
 * Selectable KAI/Phoenix microphone capture format.
 *
 * V6.32.0 keeps capture format independent from the future Whisper
 * normalization format (16 kHz / mono / float32).
 */
public final class KAIAudioFormatSpec {

    public enum Encoding {
        PCM_SIGNED(AudioFormat.Encoding.PCM_SIGNED),
        PCM_UNSIGNED(AudioFormat.Encoding.PCM_UNSIGNED);

        private final AudioFormat.Encoding javaSoundEncoding;

        Encoding(AudioFormat.Encoding javaSoundEncoding) {
            this.javaSoundEncoding = javaSoundEncoding;
        }

        public AudioFormat.Encoding javaSoundEncoding() {
            return javaSoundEncoding;
        }

        @Override
        public String toString() {
            return this == PCM_SIGNED ? "PCM Signed" : "PCM Unsigned";
        }
    }

    private final Encoding encoding;
    private final float sampleRate;
    private final int sampleSizeBits;
    private final int channels;
    private final boolean bigEndian;

    public KAIAudioFormatSpec(Encoding encoding,
                              float sampleRate,
                              int sampleSizeBits,
                              int channels,
                              boolean bigEndian) {
        if (encoding == null) throw new IllegalArgumentException("encoding");
        if (!(sampleRate > 0.0f)) throw new IllegalArgumentException("sampleRate");
        if (sampleSizeBits != 8 && sampleSizeBits != 16
                && sampleSizeBits != 24 && sampleSizeBits != 32) {
            throw new IllegalArgumentException("Unsupported PCM bits: " + sampleSizeBits);
        }
        if (channels != 1 && channels != 2) {
            throw new IllegalArgumentException("Only mono/stereo capture is supported");
        }
        this.encoding = encoding;
        this.sampleRate = sampleRate;
        this.sampleSizeBits = sampleSizeBits;
        this.channels = channels;
        this.bigEndian = sampleSizeBits > 8 && bigEndian;
    }

    public Encoding encoding() { return encoding; }
    public float sampleRate() { return sampleRate; }
    public int sampleSizeBits() { return sampleSizeBits; }
    public int channels() { return channels; }
    public boolean bigEndian() { return bigEndian; }

    public AudioFormat toAudioFormat() {
        int bytesPerSample = sampleSizeBits / 8;
        int frameSize = bytesPerSample * channels;
        return new AudioFormat(
                encoding.javaSoundEncoding(),
                sampleRate,
                sampleSizeBits,
                channels,
                frameSize,
                sampleRate,
                bigEndian);
    }

    public String shortDescription() {
        return String.format(
                Locale.ROOT,
                "%s · %d Hz · %d-bit · %s · %s",
                encoding,
                Math.round(sampleRate),
                sampleSizeBits,
                channels == 1 ? "Mono" : "Stereo",
                sampleSizeBits == 8 ? "Endian N/A" : (bigEndian ? "Big Endian" : "Little Endian"));
    }
}
