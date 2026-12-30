package com.hexvai.banglavoice;

import android.app.Activity;
import android.app.AlertDialog;
import android.media.MediaPlayer;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/** Plays a short sample of a voice. Each sample is generated once, then cached. */
final class VoicePreview {

    private static final String[] LANGUAGES = {"বাংলা", "English", "हिन्दी"};
    private static final String[] CODES = {"bn", "en", "hi"};
    private static final String[] SAMPLES = {
            "নমস্কার! আমার কণ্ঠ শুনতে কেমন লাগছে?",
            "Hello! This is how my voice sounds.",
            "नमस्ते! मेरी आवाज़ आपको कैसी लगी?"};

    private final Activity activity;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicReference<HttpURLConnection> active = new AtomicReference<>();
    private MediaPlayer player;
    private volatile int job;

    VoicePreview(Activity activity) {
        this.activity = activity;
    }

    void choose(String voice, String model) {
        new AlertDialog.Builder(activity)
                .setTitle(voice + " (" + Voices.gender(voice) + ")")
                .setItems(LANGUAGES, (dialog, which) -> play(voice, model, which))
                .show();
    }

    private void play(String voice, String model, int language) {
        stop();
        int current = job;
        String apiKey = new ApiKeyStore(activity).load();
        File folder = new File(activity.getCacheDir(), "samples");
        File file = new File(folder, voice + "_" + model + "_" + CODES[language] + ".wav");
        if (!file.exists() && apiKey == null) {
            toast("Save your Gemini API key in Settings first.");
            return;
        }
        if (!file.exists()) {
            toast("Loading sample…");
        }
        executor.execute(() -> {
            try {
                if (!file.exists()) {
                    byte[] wav = GeminiTtsClient.generateWavRetrying(
                            apiKey, SAMPLES[language], model, voice, "", active,
                            new GeminiTtsClient.RetryJob() {
                                @Override
                                public boolean cancelled() {
                                    return current != job;
                                }

                                @Override
                                public void waiting(int left) {
                                    if (left == 1 || left % 10 == 0) {
                                        activity.runOnUiThread(() -> toast(
                                                "Rate limit. Retrying in " + left + " s\u2026"));
                                    }
                                }
                            });
                    folder.mkdirs();
                    File temp = new File(folder, "temp");
                    try (FileOutputStream out = new FileOutputStream(temp)) {
                        out.write(wav);
                    }
                    if (!temp.renameTo(file)) {
                        throw new IOException("Could not store sample");
                    }
                }
                activity.runOnUiThread(() -> start(current, file));
            } catch (Exception e) {
                String reason = e instanceof GeminiTtsClient.TtsException
                        ? e.getMessage() : "Could not play the sample.";
                activity.runOnUiThread(() -> {
                    if (current == job) {
                        toast(reason);
                    }
                });
            }
        });
    }

    private void start(int current, File file) {
        if (current != job) {
            return;
        }
        player = new MediaPlayer();
        try {
            player.setDataSource(file.getPath());
            player.prepare();
            player.start();
        } catch (IOException e) {
            toast("Could not play the sample.");
        }
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }

    void stop() {
        job++;
        if (player != null) {
            player.release();
            player = null;
        }
    }

    void release() {
        stop();
        HttpURLConnection connection = active.getAndSet(null);
        if (connection != null) {
            new Thread(connection::disconnect).start();
        }
        executor.shutdownNow();
    }
}
