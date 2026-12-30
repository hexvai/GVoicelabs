package com.hexvai.banglavoice;

import android.Manifest;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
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
        card.addView(preview);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setLayoutParams(topParams(12));
        Button play = rowButton("Play", true, true);
        Button download = rowButton("Download", false, false);
        Button delete = rowButton("Delete", false, false);
        buttons.addView(play);
        buttons.addView(download);
        buttons.addView(delete);
        card.addView(buttons);

        File audio = new File(historyFolder(), name);
        play.setOnClickListener(view -> togglePlay(name, audio, play));
        download.setOnClickListener(view -> download(audio));
        delete.setOnClickListener(view -> {
            if (name.equals(playingName)) {
                stopPlayer();
            }
            audio.delete();
            new File(historyFolder(), id + ".txt").delete();
            status.setText("Deleted.");
            rebuild();
        });
        return card;
    }

    private String readText(String id) {
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(new File(historyFolder(), id + ".txt")),
                StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(line.trim());
                if (text.length() > 160) {
                    break;
                }
            }
        } catch (IOException ignored) {
            // The audio is still usable without its text.
        }
        String result = text.toString().trim();
        return result.length() > 160 ? result.substring(0, 160) + "…" : result;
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
        status.setText("Downloading…");
        new Thread(() -> {
            String saved = AudioSaver.save(this, audio);
            runOnUiThread(() -> status.setText(saved != null
                    ? "Downloaded to Music/BanglaVoice/" + saved
                    : "Could not download. Check free storage and try again."));
        }).start();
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
