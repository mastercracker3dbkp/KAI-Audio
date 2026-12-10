package cl.mc3d.kai.audio;

import javax.sound.sampled.AudioFormat;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Incremental PCM WAV writer used by KAI microphone capture.
 *
 * Unlike Phoenix LoopStation's in-memory ByteArrayOutputStream path, this
 * writer keeps heap usage bounded for long recordings. Input may be signed or
 * unsigned PCM and big/little endian. WAV payload is normalized to the WAV PCM
 * convention: 8-bit unsigned, 16/24/32-bit signed, little endian.
 */
public final class KAIWavStreamWriter implements Closeable {

    private final RandomAccessFile raf;
    private final AudioFormat sourceFormat;
    private final int bits;
    private final int channels;
    private final int bytesPerSample;
    private final boolean sourceSigned;
    private final boolean sourceBigEndian;
    private long dataBytes;
    private boolean closed;

    public KAIWavStreamWriter(File file, AudioFormat sourceFormat) throws IOException {
        if (file == null) throw new IllegalArgumentException("file");
        if (sourceFormat == null) throw new IllegalArgumentException("sourceFormat");
        if (!AudioFormat.Encoding.PCM_SIGNED.equals(sourceFormat.getEncoding())
                && !AudioFormat.Encoding.PCM_UNSIGNED.equals(sourceFormat.getEncoding())) {
            throw new IllegalArgumentException("Only PCM_SIGNED/PCM_UNSIGNED can be saved as WAV: "
                    + sourceFormat.getEncoding());
        }
        this.sourceFormat = sourceFormat;
        this.bits = sourceFormat.getSampleSizeInBits();
        this.channels = sourceFormat.getChannels();
        if (bits != 8 && bits != 16 && bits != 24 && bits != 32) {
            throw new IllegalArgumentException("Unsupported PCM bits: " + bits);
        }
        if (channels < 1 || channels > 2) {
            throw new IllegalArgumentException("Only mono/stereo WAV is supported");
        }
        this.bytesPerSample = bits / 8;
        this.sourceSigned = AudioFormat.Encoding.PCM_SIGNED.equals(sourceFormat.getEncoding());
        this.sourceBigEndian = bits > 8 && sourceFormat.isBigEndian();

        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Unable to create recording directory: " + parent);
        }

        this.raf = new RandomAccessFile(file, "rw");
        raf.setLength(0L);
        writeHeaderPlaceholder();
    }

    public long dataBytes() {
        return dataBytes;
    }

    public void write(byte[] buffer, int offset, int length) throws IOException {
        if (closed) throw new IOException("WAV writer closed");
        if (buffer == null) throw new NullPointerException("buffer");
        if (offset < 0 || length < 0 || offset + length > buffer.length) {
            throw new IndexOutOfBoundsException();
        }
        if (length == 0) return;
        if (length % bytesPerSample != 0) {
            throw new IOException("PCM chunk is not sample aligned: " + length);
        }

        if (canWriteDirect()) {
            raf.write(buffer, offset, length);
            dataBytes += length;
            return;
        }

        byte[] converted = new byte[length];
        int out = 0;
        for (int pos = offset; pos < offset + length; pos += bytesPerSample) {
            if (bytesPerSample == 1) {
                int value = buffer[pos] & 0xff;
                if (sourceSigned) value ^= 0x80; // WAV PCM8 is unsigned.
                converted[out++] = (byte) value;
                continue;
            }

            // Normalize byte order to little endian.
            if (sourceBigEndian) {
                for (int b = 0; b < bytesPerSample; b++) {
                    converted[out + b] = buffer[pos + bytesPerSample - 1 - b];
                }
            } else {
                System.arraycopy(buffer, pos, converted, out, bytesPerSample);
            }

            // WAV PCM16/24/32 is signed. Convert unsigned capture by toggling
            // the sign bit in the little-endian most-significant byte.
            if (!sourceSigned) {
                converted[out + bytesPerSample - 1] ^= (byte) 0x80;
            }
            out += bytesPerSample;
        }

        raf.write(converted, 0, converted.length);
        dataBytes += converted.length;
    }

    private boolean canWriteDirect() {
        if (bytesPerSample == 1) return !sourceSigned;
        return sourceSigned && !sourceBigEndian;
    }

    private void writeHeaderPlaceholder() throws IOException {
        int frameSize = bytesPerSample * channels;
        long roundedRate = Math.round(sourceFormat.getSampleRate());
        long byteRate = roundedRate * frameSize;

        writeAscii("RIFF");
        writeIntLE(0); // patched on close
        writeAscii("WAVE");
        writeAscii("fmt ");
        writeIntLE(16);
        writeShortLE(1); // PCM
        writeShortLE(channels);
        writeIntLE((int) roundedRate);
        writeIntLE((int) byteRate);
        writeShortLE(frameSize);
        writeShortLE(bits);
        writeAscii("data");
        writeIntLE(0); // patched on close
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
        try {
            if (dataBytes > 0xffffffffL - 36L) {
                throw new IOException("WAV recording exceeds classic RIFF 4 GiB limit");
            }
            raf.seek(4L);
            writeIntLE((int) (36L + dataBytes));
            raf.seek(40L);
            writeIntLE((int) dataBytes);
        } catch (IOException ex) {
            failure = ex;
        } finally {
            try {
                raf.close();
            } catch (IOException ex) {
                if (failure == null) failure = ex;
            }
        }
        if (failure != null) throw failure;
    }

    private void writeAscii(String text) throws IOException {
        for (int i = 0; i < text.length(); i++) raf.writeByte((byte) text.charAt(i));
    }

    private void writeShortLE(int value) throws IOException {
        raf.writeByte(value & 0xff);
        raf.writeByte((value >>> 8) & 0xff);
    }

    private void writeIntLE(int value) throws IOException {
        raf.writeByte(value & 0xff);
        raf.writeByte((value >>> 8) & 0xff);
        raf.writeByte((value >>> 16) & 0xff);
        raf.writeByte((value >>> 24) & 0xff);
    }
}
