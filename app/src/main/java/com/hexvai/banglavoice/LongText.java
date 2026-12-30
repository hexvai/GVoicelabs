package com.hexvai.banglavoice;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.BufferedOutputStream;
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

    /** Same loudness target Story mode uses, so volume stays even. */
    static final int TARGET_RMS = 3000;
    static final int QUIET_RMS = 1500;
    private static final int PAUSE_MS = 300;

    static void join(List<File> parts, File target) throws IOException {
        join(parts, target, TARGET_RMS);
    }

    /**
     * Writes one WAV from the parts: each part is loudness-normalized
     * (like Story mode) and a short pause separates consecutive parts,
     * so a long script does not jump in volume or run together.
     */
    static void join(List<File> parts, File target, int targetRms) throws IOException {
        File raw = new File(target.getParentFile(), target.getName() + ".pcm");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(raw))) {
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) {
                    Wav.silence(out, PAUSE_MS);
                }
                byte[] pcm = Wav.readPcm(parts.get(i));
                Wav.normalize(pcm, targetRms);
                out.write(pcm);
            }
        }
        Wav.wrap(raw, target);
        raw.delete();
    }

}
