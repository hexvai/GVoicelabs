package com.hexvai.banglavoice;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

/**
 * History screen: every generated voice, newest first.
 * Play, download to Music/BanglaVoice, or delete. Home stays clean.
 */
public class HistoryActivity extends ScreenActivity {

    private static final int REQUEST_DOWNLOAD = 2003;

    private LinearLayout list;
    private TextView status;
    private MediaPlayer player;
    private String playingName;
    private Button playingButton;
    private File pendingDownload;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout content = buildScreen("History");

        status = label("", 14, colorMuted, false);
        status.setGravity(Gravity.CENTER);
        content.addView(status);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
        rebuild();
    }

    private File historyFolder() {
        File folder = new File(getFilesDir(), "history");
        folder.mkdirs();
        return folder;
    }

    private void rebuild() {
        list.removeAllViews();
        String[] names = historyFolder().list((folder, name) -> name.endsWith(".wav"));
        if (names == null || names.length == 0) {
            TextView empty = label(
                    "No history yet.\nGenerate a voice on the home screen "
                            + "and it will appear here.",
                    15, colorMuted, false);
            empty.setGravity(Gravity.CENTER);
            empty.setLayoutParams(topParams(40));
            list.addView(empty);
            return;
        }
        Arrays.sort(names, Collections.reverseOrder());
        for (String name : names) {
            list.addView(historyCard(name));
        }
    }

    private LinearLayout historyCard(String name) {
        String id = name.replace(".wav", "");
        LinearLayout card = card();
        card.setLayoutParams(topParams(12));

        String when;
        try {
            when = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
                    .format(new Date(Long.parseLong(id)));
        } catch (NumberFormatException e) {
            when = id;
        }
        card.addView(label(when, 13, colorMuted, true));

        String text = readText(id);
        TextView preview = label(text.isEmpty() ? "(no text)" : text,
                15, colorText, false);
        preview.setMaxLines(3);
        preview.setLayoutParams(topParams(6));
        preview.setContentDescription("Recording text. Tap to expand or collapse.");
        preview.setOnClickListener(view -> {
            if (preview.getMaxLines() != 3) {
                preview.setMaxLines(3);
                return;
            }
            preview.setMaxLines(Integer.MAX_VALUE);
            if (preview.getTag() == null) {
                // Load the whole text only when asked; previews stay bounded.
                new Thread(() -> {
                    String full = readFullText(id);
                    runOnUiThread(() -> {
                        if (!full.isEmpty()) {
                            preview.setText(full);
                        }
                        preview.setTag(Boolean.TRUE);
                    });
                }).start();
            }
        });
        card.addView(preview);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setLayoutParams(topParams(12));
        Button play = rowButton("Play", true, false);
        Button download = rowButton("Download", false, false);
        Button delete = rowButton("Delete", false, false);
        buttons.addView(play);
        buttons.addView(download);
        buttons.addView(delete);
        card.addView(buttons);

        File audio = new File(historyFolder(), name);
        play.setOnClickListener(view -> togglePlay(name, audio, play));
        download.setOnClickListener(view -> download(audio));
        delete.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("Delete this recording?")
                .setMessage("The voice and its text will be removed from history. "
                        + "Downloaded copies stay where they are.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    if (name.equals(playingName)) {
                        stopPlayer();
                    }
                    audio.delete();
                    new File(historyFolder(), id + ".txt").delete();
                    status.setText("Deleted.");
                    rebuild();
                })
                .setNegativeButton("Cancel", null)
                .show());
        return card;
    }

    private String readText(String id) {
        // Bounded read: a preview never needs the whole script, and this
        // runs while the list is being built.
        byte[] buffer = new byte[1024];
        int read;
        try (FileInputStream in = new FileInputStream(
                new File(historyFolder(), id + ".txt"))) {
            read = in.read(buffer);
        } catch (IOException e) {
            return "";
        }
        if (read <= 0) {
            return "";
        }
        String result = new String(buffer, 0, read, StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ").trim();
        return result.length() > 160 ? result.substring(0, 160) + "…" : result;
    }

    private String readFullText(String id) {
        try (FileInputStream in = new FileInputStream(
                new File(historyFolder(), id + ".txt"));
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    private void togglePlay(String name, File audio, Button button) {
        if (player != null && name.equals(playingName)) {
            if (player.isPlaying()) {
                player.pause();
                button.setText("Play");
            } else {
                player.start();
                button.setText("Pause");
            }
            return;
        }
        stopPlayer();
        player = new MediaPlayer();
        try {
            player.setDataSource(audio.getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> {
                button.setText("Play");
                playingName = null;
                playingButton = null;
            });
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayer();
                status.setText("Could not play this recording.");
                return true;
            });
            playingName = name;
            playingButton = button;
            button.setText("Pause");
            status.setText("");
            player.start();
        } catch (Exception e) {
            stopPlayer();
            status.setText("Could not play this recording.");
        }
    }

    private void download(File audio) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownload = audio;
            requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQUEST_DOWNLOAD);
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Download format")
                .setItems(new String[] {
                        "M4A (small, about 0.5 MB per minute)",
                        "WAV (original, about 2.9 MB per minute)"},
                        (dialog, which) -> {
                            status.setText("Downloading\u2026");
                            new Thread(() -> {
                                String saved = which == 0
                                        ? AudioSaver.saveM4a(this, audio)
                                        : AudioSaver.save(this, audio);
                                runOnUiThread(() -> status.setText(saved != null
                                        ? "Downloaded to Music/BanglaVoice/" + saved
                                        : "Could not download. Check free storage and try again."));
                            }).start();
                        })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_DOWNLOAD && pendingDownload != null) {
            File audio = pendingDownload;
            pendingDownload = null;
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                download(audio);
            } else {
                status.setText("Storage permission is needed to download.");
            }
        }
    }

    private void stopPlayer() {
        if (playingButton != null) {
            playingButton.setText("Play");
            playingButton = null;
        }
        playingName = null;
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (player != null && player.isPlaying()) {
            player.pause();
            if (playingButton != null) {
                playingButton.setText("Play");
            }
        }
    }

    @Override
    protected void onDestroy() {
        stopPlayer();
        super.onDestroy();
    }
}
