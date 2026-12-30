package com.hexvai.banglavoice;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;

/** 24 kHz, mono, 16-bit PCM helpers (the Gemini TTS unary output format). */
final class Wav {

    static final int RATE = 24_000;
    static final int BYTES_PER_MS = RATE * 2 / 1000;

    private Wav() {
    }

    static byte[] readPcm(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            if (in.length() < 44 || in.readInt() != 0x52494646) { // "RIFF"
                throw new IOException("Not a WAV file");
            }
            in.seek(12);
            while (in.getFilePointer() + 8 <= in.length()) {
                int id = in.readInt();
                long size = Integer.reverseBytes(in.readInt()) & 0xffffffffL;
                long start = in.getFilePointer();
                if (id == 0x666d7420) { // "fmt "
                    int format = Short.reverseBytes(in.readShort());
                    int channels = Short.reverseBytes(in.readShort());
                    int rate = Integer.reverseBytes(in.readInt());
                    in.skipBytes(6);
                    int bits = Short.reverseBytes(in.readShort());
                    if (format != 1 || channels != 1 || rate != RATE || bits != 16) {
                        throw new IOException("Unexpected audio format");
                    }
                } else if (id == 0x64617461) { // "data"
                    byte[] pcm = new byte[(int) Math.min(size, in.length() - start) & ~1];
                    in.readFully(pcm);
                    return pcm;
                }
                in.seek(start + size + (size & 1));
            }
            throw new IOException("No audio data");
        }
    }

    /** Scales speech to a target loudness (RMS) without clipping. */
    static void normalize(byte[] pcm, int targetRms) {
        double sum = 0;
        int voiced = 0;
        int peak = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            peak = Math.max(peak, Math.abs(sample));
            if (Math.abs(sample) > 300) {
                sum += (double) sample * sample;
                voiced++;
            }
        }
        if (voiced == 0) {
            return;
        }
        double gain = Math.min(4.0, targetRms / Math.sqrt(sum / voiced));
        gain = Math.min(gain, 30_000.0 / peak);
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            int sample = (int) ((short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8)) * gain);
            pcm[i] = (byte) sample;
            pcm[i + 1] = (byte) (sample >> 8);
        }
    }

    static void silence(OutputStream out, int millis) throws IOException {
        byte[] block = new byte[BYTES_PER_MS * 100];
        for (int left = millis * BYTES_PER_MS; left > 0; left -= block.length) {
            out.write(block, 0, Math.min(left, block.length));
        }
    }

    /** Wraps raw PCM from a file in a single WAV header. */
    static void wrap(File pcm, File target) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(pcm, "r");
             RandomAccessFile out = new RandomAccessFile(target, "rw")) {
            int size = (int) in.length();
            out.setLength(0);
            out.writeBytes("RIFF");
            out.writeInt(Integer.reverseBytes(size + 36));
            out.writeBytes("WAVEfmt ");
            out.writeInt(Integer.reverseBytes(16));
            out.writeShort(Short.reverseBytes((short) 1));
            out.writeShort(Short.reverseBytes((short) 1));
            out.writeInt(Integer.reverseBytes(RATE));
            out.writeInt(Integer.reverseBytes(RATE * 2));
            out.writeShort(Short.reverseBytes((short) 2));
            out.writeShort(Short.reverseBytes((short) 16));
            out.writeBytes("data");
            out.writeInt(Integer.reverseBytes(size));
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
        }
    }
}
