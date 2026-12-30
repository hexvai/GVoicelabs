package com.hexvai.banglavoice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Story editor, cast, preview/timeline, generation and playback. */
public class StoryActivity extends Activity {

    private static final String[] MODELS = {
            "gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"};
    private static final String[] MODEL_LABELS = {
            "Flash (best quality)", "Flash-Lite (faster)"};
    private static final int[] GAPS = {0, 300, 600, 1000, 1500};
    private static final String[] GAP_LABELS = {"0 s", "0.3 s", "0.6 s", "1 s", "1.5 s"};
    private static final String[] EVENTS = {
            "<short pause>", "<long pause>", "<laugh>", "<sigh>", "<gasp>", "<cry>"};
    private static final String PREVIEW_TEXT = "নমস্কার, এটা আমার কণ্ঠস্বর। কেমন লাগছে?";
    private static final int REQUEST_SAVE = 2002;

    private SharedPreferences prefs;
    private ApiKeyStore keyStore;
    private StoryAudio audio;
    private boolean dark;
    private int background;
    private int surface;
    private int textColor;
    private int muted;
    private int border;
    private final int accent = Color.parseColor("#C2410C");

    private FrameLayout.LayoutParams contentParams;
    private EditText editor;
    private LinearLayout cast;
    private LinearLayout timeline;
    private LinearLayout playerPanel;
    private Button generateButton;
    private Button bgmButton;
    private Button cancelButton;
    private Button playButton;
    private ProgressBar progress;
    private SeekBar seekBar;
    private TextView time;
    private TextView status;

    private List<StoryParser.Line> lines = new ArrayList<>();
    /** Speaker name to {role, voice}, in order of appearance. */
    private final Map<String, String[]> castMap = new LinkedHashMap<>();
    private final Map<Integer, String> failures = new java.util.HashMap<>();
    private int[] starts;
    private int[] ends;

    private MediaPlayer player;
    private MediaPlayer preview;
    private volatile int job;
    private boolean busy;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) {
                showPosition();
                handler.postDelayed(this, 250);
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("bolo_prefs", MODE_PRIVATE);
        keyStore = new ApiKeyStore(this);
        audio = new StoryAudio(getCacheDir());
        int mode = prefs.getInt("theme_mode", 0);
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == 2 || (mode == 0 && night == Configuration.UI_MODE_NIGHT_YES);
        background = Color.parseColor(dark ? "#0F1115" : "#F7F8FA");
        surface = Color.parseColor(dark ? "#1A1E24" : "#FFFFFF");
        textColor = Color.parseColor(dark ? "#F2F4F7" : "#171A1F");
        muted = Color.parseColor(dark ? "#A7B0BC" : "#5F6873");
        border = Color.parseColor(dark ? "#2A3038" : "#DDE2E8");
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        setContentView(buildUi());
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        editor.setText(prefs.getString("story_draft", ""));
    }

    // ---------------------------------------------------------------- UI

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(background);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = column();
        int pad = dp(20);
        content.setPadding(pad, pad, pad, pad);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });

        content.addView(label("Story Editor", 22, textColor));
        content.addView(label("One line each: [Happy] স্ত্রী: এই শুনছো?", 13, muted));

        LinearLayout tools = new LinearLayout(this);
        tools.addView(chip("Emotion ▾", view -> pickEmotion()));
        for (String event : EVENTS) {
            tools.addView(chip(event.substring(1, event.length() - 1), view -> insert(event)));
        }
        HorizontalScrollView toolScroll = new HorizontalScrollView(this);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.addView(tools);
        content.addView(toolScroll, spaced(8));

        editor = new EditText(this);
        editor.setHint("[Normal] স্বামী: হ্যাঁ গো, বলো জান!");
        editor.setTextColor(textColor);
        editor.setHintTextColor(muted);
        editor.setTextSize(16);
        editor.setMinLines(8);
        editor.setMaxLines(16);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        editor.setPadding(dp(14), dp(12), dp(14), dp(12));
        editor.setBackground(box(surface, border));
        content.addView(editor, spaced(8));
        editor.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                invalidateStory();
            }
        });

        content.addView(button("Preview dialogue", view -> {
            parse();
            status.setText(lines.isEmpty() ? "Write a story first."
                    : lines.size() + " dialogues, " + castMap.size() + " characters.");
        }), spaced(8));

        content.addView(label("Character Manager", 16, textColor), spaced(20));
        cast = column();
        content.addView(cast);

        content.addView(picker("Model", MODEL_LABELS, "model", 0), spaced(16));
        content.addView(picker("Pause between dialogues", GAP_LABELS, "story_gap", 2), spaced(8));
        bgmButton = button("", view -> bgmOptions());
        content.addView(bgmButton, spaced(8));
        showBgm();

        generateButton = button("Generate Story Audio", view -> generate(-1));
        generateButton.setTextColor(Color.WHITE);
        generateButton.setBackground(box(accent, accent));
        content.addView(generateButton, spaced(16));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE);
        content.addView(progress, spaced(8));
        status = label("", 14, muted);
        content.addView(status, spaced(8));
        cancelButton = button("Cancel", view -> {
            cancel();
            status.setText("Cancelled. Finished dialogues are kept.");
        });
        cancelButton.setVisibility(View.GONE);
        content.addView(cancelButton, spaced(8));

        playerPanel = column();
        playerPanel.setVisibility(View.GONE);
        seekBar = new SeekBar(this);
        seekBar.setMinimumHeight(dp(40));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    seek(value);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        playerPanel.addView(seekBar);
        time = label("", 13, muted);
        time.setGravity(Gravity.CENTER);
        playerPanel.addView(time);
        playButton = button("Play", view -> togglePlay());
        playerPanel.addView(row(playButton, button("Stop", view -> stopPlayback())), spaced(8));
        playerPanel.addView(row(button("Save", view -> save()),
                button("Share", view -> share())), spaced(8));
        playerPanel.addView(row(button("Save SRT", view -> exportSrt(false)),
                button("Share SRT", view -> exportSrt(true))), spaced(8));
        content.addView(playerPanel, spaced(8));

        content.addView(label("Audio Timeline (tap a line for options)", 16, textColor),
                spaced(20));
        timeline = column();
        content.addView(timeline);

        contentParams = new FrameLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels, dp(720)),
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL);
        scroll.addView(content, contentParams);
        root.addView(scroll);
        return root;
    }

    // ---------------------------------------------------------------- Story

    private void invalidateStory() {
        cancel();
        releasePlayer();
        lines = new ArrayList<>();
        starts = null;
        ends = null;
        failures.clear();
        playerPanel.setVisibility(View.GONE);
        cast.removeAllViews();
        timeline.removeAllViews();
    }

    private void parse() {
        lines = StoryParser.parse(editor.getText().toString());
        JSONObject saved;
        try {
            saved = new JSONObject(prefs.getString("cast", "{}"));
        } catch (Exception e) {
            saved = new JSONObject();
        }
        castMap.clear();
        List<String> taken = new ArrayList<>();
        for (StoryParser.Line line : lines) {
            JSONObject known = saved.optJSONObject(line.speaker);
            if (known != null && !line.text.isEmpty()) {
                castMap.put(line.speaker, new String[] {
                        known.optString("role"), known.optString("voice")});
                taken.add(known.optString("voice"));
            }
        }
        for (StoryParser.Line line : lines) {
            if (!line.text.isEmpty() && !castMap.containsKey(line.speaker)) {
                String role = Voices.guessRole(line.speaker);
                String voice = Voices.suggest(role, taken);
                taken.add(voice);
                castMap.put(line.speaker, new String[] {role, voice});
                remember(line.speaker);
            }
        }
        showCast();
        showTimeline();
    }

    private void remember(String speaker) {
        try {
            JSONObject saved = new JSONObject(prefs.getString("cast", "{}"));
            String[] entry = castMap.get(speaker);
            saved.put(speaker, new JSONObject().put("role", entry[0]).put("voice", entry[1]));
            prefs.edit().putString("cast", saved.toString()).apply();
        } catch (Exception e) {
            status.setText("Could not remember this voice.");
        }
    }

    private void showCast() {
        cast.removeAllViews();
        for (Map.Entry<String, String[]> entry : castMap.entrySet()) {
            String name = entry.getKey();
            String[] value = entry.getValue();
            cast.addView(label(name, 14, textColor), spaced(10));
            cast.addView(row(
                    button(value[0] + " ▾", view -> choose("Role: " + name, Voices.ROLES,
                            which -> {
                                List<String> taken = new ArrayList<>();
                                for (String[] other : castMap.values()) {
                                    taken.add(other[1]);
                                }
                                value[0] = Voices.ROLES[which];
                                value[1] = Voices.suggest(value[0], taken);
                                castChanged(name);
                            })),
                    button(value[1] + " ▾", view -> pickVoice(name)),
                    button("▶ Voice", view -> previewVoice(value[1]))), spaced(4));
        }
    }

    private void pickVoice(String name) {
        String[] voices = Voices.all();
        String[] labels = new String[voices.length];
        for (int i = 0; i < voices.length; i++) {
            labels[i] = voices[i] + " (" + Voices.gender(voices[i]) + ")";
        }
        choose("Voice: " + name, labels, which -> {
            castMap.get(name)[1] = voices[which];
            castChanged(name);
        });
    }

    private void castChanged(String name) {
        cancel();
        remember(name);
        releasePlayer();
        starts = null;
        ends = null;
        failures.clear();
        playerPanel.setVisibility(View.GONE);
        showCast();
        showTimeline();
    }

    private String model() {
        int index = prefs.getInt("model", 0);
        return MODELS[index >= 0 && index < MODELS.length ? index : 0];
    }

    /** Line with pronunciation-dictionary readings, for cache and generation. */
    private StoryParser.Line spokenCopy(StoryParser.Line line) {
        StoryParser.Line spoken = new StoryParser.Line();
        spoken.sourceLine = line.sourceLine;
        spoken.speaker = line.speaker;
        spoken.emotion = line.emotion;
        spoken.text = Pronunciation.apply(this, line.text);
        spoken.written = line.written;
        spoken.pauseBeforeMs = line.pauseBeforeMs;
        spoken.pauseAfterMs = line.pauseAfterMs;
        spoken.unknownTag = line.unknownTag;
        return spoken;
    }

    private String voiceOf(StoryParser.Line line) {
        String[] entry = castMap.get(line.speaker);
        return entry == null ? "Kore" : entry[1];
    }

    private void showTimeline() {
        timeline.removeAllViews();
        for (int i = 0; i < lines.size(); i++) {
            StoryParser.Line line = lines.get(i);
            String state = failures.containsKey(i) ? "✕ " + failures.get(i)
                    : line.text.isEmpty() ? "Pause"
                    : audio.isCached(spokenCopy(line), model(), voiceOf(line)) ? "✓ Ready" : "Not generated";
            String head = (starts != null ? format(starts[i]) + "  " : (i + 1) + ". ")
                    + line.speaker + " · " + line.emotion + " · " + voiceOf(line);
            if (line.unknownTag != null) {
                state += "  (unknown tag [" + line.unknownTag + "] ignored)";
            }
            int index = i;
            TextView item = label(head + "\n" + line.text + "\n" + state, 14, textColor);
            item.setPadding(dp(14), dp(10), dp(14), dp(10));
            item.setBackground(box(surface, border));
            item.setOnClickListener(view -> lineOptions(index));
            timeline.addView(item, spaced(8));
        }
    }

    private void lineOptions(int index) {
        StoryParser.Line line = lines.get(index);
        String[] options = {"Play from here", "Generate this dialogue again", "Change emotion"};
        choose(line.speaker, options, which -> {
            if (which == 0) {
                if (player != null && starts != null) {
                    seek(starts[index]);
                    if (!player.isPlaying()) {
                        togglePlay();
                    }
                } else if (!line.text.isEmpty()
                        && audio.isCached(spokenCopy(line), model(), voiceOf(line))) {
                    playDialogue(line);
                } else {
                    status.setText("Generate this dialogue first.");
                }
            } else if (which == 1) {
                if (!busy && !line.text.isEmpty()) {
                    audio.forget(spokenCopy(line), model(), voiceOf(line));
                    generate(index);
                }
            } else {
                choose("Emotion", StoryParser.EMOTIONS, emotion -> {
                    String[] source = editor.getText().toString().split("\n", -1);
                    source[line.sourceLine] =
                            "[" + StoryParser.EMOTIONS[emotion] + "] " + line.written;
                    editor.setText(String.join("\n", source));
                    parse();
                });
            }
        });
    }

    private void pickEmotion() {
        choose("Emotion for this line", StoryParser.EMOTIONS, which -> {
            Editable text = editor.getText();
            int cursor = Math.max(0, editor.getSelectionStart());
            int start = text.toString().lastIndexOf('\n', cursor - 1) + 1;
            int end = text.toString().indexOf('\n', start);
            String current = text.toString().substring(start, end < 0 ? text.length() : end);
            int old = current.startsWith("[") ? current.indexOf(']') + 1 : 0;
            if (old > 0 && old < current.length() && current.charAt(old) == ' ') {
                old++;
            }
            text.replace(start, start + old, "[" + StoryParser.EMOTIONS[which] + "] ");
        });
    }

    private void insert(String tag) {
        int cursor = editor.getSelectionStart();
        editor.getText().insert(cursor < 0 ? editor.length() : cursor, " " + tag + " ");
    }

    // ---------------------------------------------------------------- Generation

    /** only = -1 generates every missing dialogue, then merges. */
    private void generate(int only) {
        if (busy) {
            return;
        }
        if (lines.isEmpty()) {
            parse();
        }
        if (lines.isEmpty()) {
            status.setText("Write a story first.");
            return;
        }
        String apiKey = keyStore.load();
        if (apiKey == null) {
            status.setText("Save your Gemini API key in Settings on the main screen.");
            return;
        }
        releasePlayer();
        playerPanel.setVisibility(View.GONE);
        starts = null;
        ends = null;
        failures.clear();
        String model = model();
        int gapIndex = prefs.getInt("story_gap", 2);
        int gap = GAPS[gapIndex >= 0 && gapIndex < GAPS.length ? gapIndex : 2];
        List<StoryParser.Line> story = new ArrayList<>();
        for (StoryParser.Line line : lines) {
            story.add(spokenCopy(line));
        }
        List<String> voices = new ArrayList<>();
        for (StoryParser.Line line : story) {
            voices.add(voiceOf(line));
        }
        int current = ++job;
        setBusy(true);
        progress.setMax(story.size());
        progress.setProgress(0);

        StoryAudio.Job control = new StoryAudio.Job() {
            @Override
            public boolean cancelled() {
                return current != job;
            }

            @Override
            public void waiting(int left) {
                post(current, () -> status.setText("Rate limit. Retrying in " + left + " s…"));
            }
        };

        executor.execute(() -> {
            Map<Integer, String> failed = new java.util.HashMap<>();
            String stopped = null;
            for (int i = 0; i < story.size() && !control.cancelled(); i++) {
                StoryParser.Line line = story.get(i);
                int number = i + 1;
                if (line.text.isEmpty() || (only >= 0 && only != i)) {
                    continue;
                }
                post(current, () -> {
                    progress.setProgress(number - 1);
                    status.setText("Generating dialogue " + number + " of " + story.size()
                            + ": " + line.speaker);
                });
                try {
                    audio.generate(apiKey, line, model, voices.get(i), control);
                } catch (GeminiTtsClient.TtsException e) {
                    failed.put(i, e.getMessage());
                    if (e.fatal) {
                        stopped = e.getMessage();
                        break;
                    }
                } catch (Exception e) {
                    failed.put(i, "Could not store the audio.");
                }
            }
            if (control.cancelled()) {
                return;
            }
            boolean complete = failed.isEmpty();
            for (int i = 0; i < story.size() && complete; i++) {
                complete = story.get(i).text.isEmpty()
                        || audio.isCached(story.get(i), model, voices.get(i));
            }
            int[][] offsets = null;
            String message = stopped != null ? stopped
                    : !failed.isEmpty() ? failed.size() + " dialogue(s) failed."
                    : "Dialogue ready.";
            if (complete) {
                try {
                    offsets = audio.merge(story, voices, model, gap, storyFile());
                    message = BgmMixer.mix(this, storyFile())
                            ? "Story ready."
                            : "Story ready, but background music could not be mixed.";
                } catch (Exception e) {
                    message = "Could not merge the audio.";
                }
            } else if (!failed.isEmpty()) {
                message += " Tap Generate Story Audio to retry only what is missing.";
            }
            int[][] result = offsets;
            String text = message;
            post(current, () -> {
                setBusy(false);
                starts = result == null ? null : result[0];
                ends = result == null ? null : result[1];
                failures.putAll(failed);
                status.setText(text);
                showTimeline();
                if (result != null) {
                    openPlayer();
                }
            });
        });
    }

    private void post(int current, Runnable action) {
        runOnUiThread(() -> {
            if (current == job) {
                action.run();
            }
        });
    }

    private void setBusy(boolean value) {
        busy = value;
        if (value) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                    "android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[] {"android.permission.POST_NOTIFICATIONS"}, 2006);
            }
            GenerationService.start(this,
                    "Generating story audio. You can leave the app.");
        } else {
            GenerationService.stop(this);
        }
        generateButton.setEnabled(!value);
        cancelButton.setVisibility(value ? View.VISIBLE : View.GONE);
        progress.setVisibility(value ? View.VISIBLE : View.GONE);
    }

    private void cancel() {
        job++;
        audio.abort();
        if (busy) {
            setBusy(false);
        }
    }

    private void previewVoice(String voice) {
        String apiKey = keyStore.load();
        if (busy || apiKey == null) {
            status.setText(busy ? "Wait for generation to finish."
                    : "Save your Gemini API key first.");
            return;
        }
        String model = model();
        int current = ++job;
        setBusy(true);
        status.setText("Loading " + voice + "…");
        executor.execute(() -> {
            try {
                File file = audio.fetch(apiKey, PREVIEW_TEXT, model, voice, "",
                        new StoryAudio.Job() {
                            @Override
                            public boolean cancelled() {
                                return current != job;
                            }

                            @Override
                            public void waiting(int left) {
                                post(current, () -> status.setText(
                                        "Rate limit. Retrying in " + left + " s…"));
                            }
                        });
                post(current, () -> {
                    setBusy(false);
                    status.setText("Preview: " + voice);
                    playClip(file);
                });
            } catch (Exception e) {
                String message = e instanceof GeminiTtsClient.TtsException
                        ? e.getMessage() : "Could not play the preview.";
                post(current, () -> {
                    setBusy(false);
                    status.setText(message);
                });
            }
        });
    }

    // ---------------------------------------------------------------- Playback

    /** Plays one cached dialogue without touching the merged story. */
    private void playDialogue(StoryParser.Line line) {
        File file = new File(getCacheDir(), "dialogue_play.wav");
        List<StoryParser.Line> one = new ArrayList<>();
        one.add(spokenCopy(line));
        List<String> voice = new ArrayList<>();
        voice.add(voiceOf(line));
        String model = model();
        executor.execute(() -> {
            try {
                audio.merge(one, voice, model, 0, file);
                runOnUiThread(() -> playClip(file));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Could not play this dialogue."));
            }
        });
    }

    private void playClip(File file) {
        releaseClip();
        if (player != null && player.isPlaying()) {
            togglePlay();
        }
        preview = new MediaPlayer();
        try {
            preview.setDataSource(file.getAbsolutePath());
            preview.prepare();
            preview.start();
        } catch (Exception e) {
            releaseClip();
            status.setText("Could not play the audio.");
        }
    }

    private File storyFile() {
        return new File(getCacheDir(), AudioShareProvider.STORY_NAME);
    }

    private void openPlayer() {
        releasePlayer();
        player = new MediaPlayer();
        try {
            player.setDataSource(storyFile().getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> {
                playButton.setText("Play");
                showPosition();
            });
            seekBar.setMax(player.getDuration());
            showPosition();
            playerPanel.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            releasePlayer();
            status.setText("Could not play the story.");
        }
    }

    private void togglePlay() {
        if (player == null) {
            return;
        }
        handler.removeCallbacks(ticker);
        if (player.isPlaying()) {
            player.pause();
            playButton.setText("Play");
        } else {
            releaseClip();
            player.start();
            playButton.setText("Pause");
            handler.post(ticker);
        }
    }

    private void stopPlayback() {
        if (player != null) {
            if (player.isPlaying()) {
                togglePlay();
            }
            seek(0);
        }
    }

    private void seek(int millis) {
        if (player != null) {
            player.seekTo(millis);
            seekBar.setProgress(millis);
            time.setText(format(millis) + " / " + format(player.getDuration()));
        }
    }

    private void showPosition() {
        if (player != null) {
            seekBar.setProgress(player.getCurrentPosition());
            time.setText(format(player.getCurrentPosition()) + " / "
                    + format(player.getDuration()));
        }
    }

    private static String format(int millis) {
        return String.format(Locale.US, "%d:%02d", millis / 60000, millis / 1000 % 60);
    }

    private void releaseClip() {
        if (preview != null) {
            preview.release();
            preview = null;
        }
    }

    private void releasePlayer() {
        handler.removeCallbacks(ticker);
        releaseClip();
        if (player != null) {
            player.release();
            player = null;
        }
        if (playButton != null) {
            playButton.setText("Play");
        }
    }

    private void save() {
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQUEST_SAVE);
            return;
        }
        choose("Save format", new String[] {
                "M4A (small, about 0.5 MB per minute)",
                "WAV (original, about 2.9 MB per minute)"}, which ->
                executor.execute(() -> {
                    String name = which == 0
                            ? AudioSaver.saveM4a(this, storyFile())
                            : AudioSaver.save(this, storyFile());
                    runOnUiThread(() -> status.setText(name != null
                            ? "Saved to Music/BanglaVoice/" + name : "Could not save."));
                }));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_SAVE && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            save();
        }
    }

    /** SRT from the merged timings; asks whether to include speaker names. */
    private void exportSrt(boolean share) {
        if (starts == null || lines.isEmpty()) {
            status.setText("Generate the story first, then export SRT.");
            return;
        }
        List<StoryParser.Line> story = new ArrayList<>(lines);
        int[] lineStarts = starts;
        int[] lineEnds = ends;
        choose("SRT subtitles", new String[] {"With speaker names", "Dialogue only"},
                which -> {
                    String srt = SrtExport.build(story, lineStarts, lineEnds, which == 0);
                    if (share) {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_SUBJECT, "Bolo story subtitles");
                        send.putExtra(Intent.EXTRA_TEXT, srt);
                        startActivity(Intent.createChooser(send, "Share SRT"));
                    } else {
                        executor.execute(() -> {
                            String name = AudioSaver.saveSrt(this, srt);
                            runOnUiThread(() -> status.setText(name != null
                                    ? "Saved to Download/BanglaVoice/" + name
                                    : "Could not save the SRT."));
                        });
                    }
                });
    }

    private void showBgm() {
        if (bgmButton != null) {
            bgmButton.setText("Background music: " + (BgmMixer.enabled(this)
                    ? BgmMixer.label(this) + " \u00b7 "
                            + BgmMixer.volumePercent(this) + "%"
                    : "None") + "  \u25be");
        }
    }

    private void bgmOptions() {
        String[] options = BgmMixer.enabled(this)
                ? new String[] {"Choose music file", "Volume: "
                        + BgmMixer.volumePercent(this) + "% (tap to change)",
                        "Remove background music"}
                : new String[] {"Choose music file"};
        choose("Background music", options, which -> {
            if (which == 0) {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.setType("audio/*");
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(pick, 2004);
            } else if (which == 1) {
                int[] volumes = {10, 15, 20, 30, 40};
                int current = BgmMixer.volumePercent(this);
                int next = volumes[0];
                for (int i = 0; i < volumes.length; i++) {
                    if (volumes[i] == current) {
                        next = volumes[(i + 1) % volumes.length];
                    }
                }
                prefs.edit().putInt(BgmMixer.KEY_VOLUME, next).apply();
                showBgm();
            } else {
                prefs.edit().remove(BgmMixer.KEY_URI)
                        .remove(BgmMixer.KEY_NAME).apply();
                showBgm();
            }
        });
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == 2004 && result == RESULT_OK && data != null
                && data.getData() != null) {
            android.net.Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            String name = "Music file";
            try (android.database.Cursor cursor = getContentResolver().query(
                    uri, new String[] {android.provider.OpenableColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    name = cursor.getString(0);
                }
            } catch (Exception ignored) {
            }
            prefs.edit().putString(BgmMixer.KEY_URI, uri.toString())
                    .putString(BgmMixer.KEY_NAME, name).apply();
            showBgm();
            status.setText("Background music will be mixed under the story. "
                    + "Generate again to apply.");
        }
    }

    private void share() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("audio/wav");
        send.putExtra(Intent.EXTRA_STREAM, AudioShareProvider.STORY_URI);
        send.setClipData(ClipData.newRawUri("story", AudioShareProvider.STORY_URI));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "Share story"));
    }

    // ---------------------------------------------------------------- Lifecycle

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        int night = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (prefs.getInt("theme_mode", 0) == 0
                && (night == Configuration.UI_MODE_NIGHT_YES) != dark) {
            prefs.edit().putString("story_draft", editor.getText().toString()).apply();
            recreate();
            return;
        }
        contentParams.width = Math.min(dp(config.screenWidthDp), dp(720));
        findViewById(android.R.id.content).requestLayout();
    }

    @Override
    protected void onStop() {
        super.onStop();
        prefs.edit().putString("story_draft", editor.getText().toString()).apply();
        releaseClip();
        if (player != null && player.isPlaying()) {
            togglePlay();
        }
    }

    @Override
    protected void onDestroy() {
        cancel();
        releasePlayer();
        executor.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- Widgets

    private interface Choice {
        void pick(int which);
    }

    private void choose(String title, String[] options, Choice choice) {
        new AlertDialog.Builder(this, dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title)
                .setItems(options, (dialog, which) -> choice.pick(which))
                .show();
    }

    private Button picker(String title, String[] options, String key, int fallback) {
        int saved = prefs.getInt(key, fallback);
        int index = saved >= 0 && saved < options.length ? saved : fallback;
        Button button = button(title + ": " + options[index] + " ▾", null);
        button.setOnClickListener(view -> choose(title, options, which -> {
            prefs.edit().putInt(key, which).apply();
            button.setText(title + ": " + options[which] + " ▾");
            cancel();
            releasePlayer();
            starts = null;
        ends = null;
            failures.clear();
            playerPanel.setVisibility(View.GONE);
            showTimeline();
        }));
        return button;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row(Button... buttons) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < buttons.length; i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1f);
            params.leftMargin = i == 0 ? 0 : dp(8);
            row.addView(buttons[i], params);
        }
        return row;
    }

    private Button button(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(textColor);
        button.setMinHeight(dp(48));
        button.setBackground(box(surface, border));
        button.setOnClickListener(listener);
        return button;
    }

    private Button chip(String label, View.OnClickListener listener) {
        Button button = button(label, listener);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
        params.rightMargin = dp(8);
        button.setLayoutParams(params);
        return button;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout.LayoutParams spaced(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(top);
        return params;
    }

    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(12));
        drawable.setStroke(Math.max(1, dp(1)), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
