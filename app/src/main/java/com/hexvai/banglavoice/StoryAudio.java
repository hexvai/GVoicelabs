package com.hexvai.banglavoice;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Per-dialogue generation, caching and merging. Call off the main thread. */
final class StoryAudio {

    /** Lets the caller cancel and see rate-limit waits. */
    interface Job extends GeminiTtsClient.RetryJob {
    }


    private final File folder;
    private final AtomicReference<HttpURLConnection> active = new AtomicReference<>();

    StoryAudio(File cacheDir) {
        folder = new File(cacheDir, "dialogue");
        folder.mkdirs();
    }

    void abort() {
        HttpURLConnection connection = active.getAndSet(null);
        if (connection != null) {
            new Thread(connection::disconnect).start();
        }
    }

    private File file(String model, String voice, String style, String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(
                    (model + '\n' + voice + '\n' + style + '\n' + text)
                            .getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (byte b : hash) {
                name.append(String.format("%02x", b & 0xff));
            }
            return new File(folder, name + ".wav");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean isCached(StoryParser.Line line, String model, String voice) {
        for (String part : LongText.split(line.text)) {
            if (!file(model, voice, line.style(), part).exists()) {
                return false;
            }
        }
        return true;
    }

    void forget(StoryParser.Line line, String model, String voice) {
        for (String part : LongText.split(line.text)) {
            file(model, voice, line.style(), part).delete();
        }
    }

    /** Requests only the parts that are not cached yet. */
    void generate(String apiKey, StoryParser.Line line, String model, String voice, Job job)
            throws GeminiTtsClient.TtsException, IOException {
        for (String part : LongText.split(line.text)) {
            fetch(apiKey, part, model, voice, line.style(), job);
        }
    }

    File fetch(String apiKey, String text, String model, String voice, String style, Job job)
            throws GeminiTtsClient.TtsException, IOException {
        File file = file(model, voice, style, text);
        if (!file.exists() && !job.cancelled()) {
            byte[] wav = GeminiTtsClient.generateWavRetrying(
                    apiKey, text, model, voice, style, active, job);
            File temp = new File(folder, "temp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(wav);
            }
            if (!temp.renameTo(file)) {
                throw new IOException("Could not store audio");
            }
        }
        return file;
    }

    /**
     * Joins cached dialogue into one WAV. All lines must be cached.
     * Returns {starts, ends}: each line's start and speech-end time in
     * milliseconds (ends exclude the trailing pause), for the timeline
     * and SRT export.
     */
    int[][] merge(List<StoryParser.Line> lines, List<String> voices, String model,
            int gapMs, File target) throws IOException {
        int[] starts = new int[lines.size()];
        int[] ends = new int[lines.size()];
        File raw = new File(folder, "merge.pcm");
        long bytes = 0;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(raw))) {
            for (int i = 0; i < lines.size(); i++) {
                StoryParser.Line line = lines.get(i);
                if (i > 0) {
                    Wav.silence(out, gapMs);
                    bytes += (long) gapMs * Wav.BYTES_PER_MS;
                }
                starts[i] = (int) (bytes / Wav.BYTES_PER_MS);
                Wav.silence(out, line.pauseBeforeMs);
                bytes += (long) line.pauseBeforeMs * Wav.BYTES_PER_MS;
                for (String part : LongText.split(line.text)) {
                    byte[] pcm = Wav.readPcm(file(model, voices.get(i), line.style(), part));
                    Wav.normalize(pcm,
                            line.emotion.equals("Whispering") ? LongText.QUIET_RMS : LongText.TARGET_RMS);
                    out.write(pcm);
                    bytes += pcm.length;
                }
                ends[i] = (int) (bytes / Wav.BYTES_PER_MS);
                Wav.silence(out, line.pauseAfterMs);
                bytes += (long) line.pauseAfterMs * Wav.BYTES_PER_MS;
            }
        }
        Wav.wrap(raw, target);
        raw.delete();
        return new int[][] {starts, ends};
    }
}
