package com.hexvai.banglavoice;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

/** Splits long scripts and joins the generated WAV parts. */
final class LongText {

    private static final int MAX_PART = 1200;

    private LongText() {
    }

    /** Cuts at sentence ends (including the danda), else at a space. */
    static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        String rest = text.trim();
        while (rest.length() > MAX_PART) {
            int cut = -1;
            for (int i = MAX_PART - 1; i > MAX_PART / 3 && cut < 0; i--) {
                if ("\u0964\u0965.?!\n".indexOf(rest.charAt(i)) >= 0) {
                    cut = i + 1;
                }
            }
            if (cut < 0) {
                cut = rest.lastIndexOf(' ', MAX_PART);
            }
            if (cut <= 0) {
                cut = MAX_PART;
                if (Character.isHighSurrogate(rest.charAt(cut - 1))) {
                    cut--;
                }
            }
            parts.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) {
            parts.add(rest);
        }
        return parts;
    }

    /** Writes one WAV with a single header from parts that share a format. */
    static void join(List<File> parts, File target) throws IOException {
        byte[] format = null;
        List<long[]> data = new ArrayList<>();
        long total = 0;
        for (File part : parts) {
            try (RandomAccessFile in = new RandomAccessFile(part, "r")) {
                in.seek(12);
                long[] found = null;
                while (found == null && in.getFilePointer() + 8 <= in.length()) {
                    int id = in.readInt();
                    long size = Integer.reverseBytes(in.readInt()) & 0xffffffffL;
                    long start = in.getFilePointer();
                    if (id == 0x666d7420) { // "fmt "
                        byte[] fmt = new byte[16];
                        in.readFully(fmt);
                        if (format == null) {
                            format = fmt;
                        }
                    } else if (id == 0x64617461) { // "data"
                        found = new long[] {start, Math.min(size, in.length() - start)};
                    }
                    in.seek(start + size + (size & 1));
                }
                if (found == null) {
                    throw new IOException("Damaged audio part");
                }
                data.add(found);
                total += found[1];
            }
        }
        if (format == null) {
            throw new IOException("Damaged audio part");
        }
        try (OutputStream out = new FileOutputStream(target)) {
            out.write(new byte[] {'R', 'I', 'F', 'F'});
            writeInt(out, total + 36);
            out.write(new byte[] {'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
            writeInt(out, 16);
            out.write(format);
            out.write(new byte[] {'d', 'a', 't', 'a'});
            writeInt(out, total);
            byte[] chunk = new byte[8192];
            for (int i = 0; i < parts.size(); i++) {
                try (RandomAccessFile in = new RandomAccessFile(parts.get(i), "r")) {
                    in.seek(data.get(i)[0]);
                    long left = data.get(i)[1];
                    while (left > 0) {
                        int n = in.read(chunk, 0, (int) Math.min(chunk.length, left));
                        if (n < 0) {
                            throw new IOException("Damaged audio part");
                        }
                        out.write(chunk, 0, n);
                        left -= n;
                    }
                }
            }
        }
    }

    private static void writeInt(OutputStream out, long value) throws IOException {
        for (int shift = 0; shift < 32; shift += 8) {
            out.write((int) (value >>> shift) & 0xff);
        }
    }
}
