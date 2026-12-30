package com.hexvai.banglavoice;

import android.app.Activity;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.FileInputStream;
import android.widget.SeekBar;
import android.os.Looper;
import android.os.Handler;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.List;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Phase 1: native Java UI shell.
 *
 * The whole screen is built in Java code (no XML layouts, no AndroidX,
 * no third-party libraries). It adapts to phone, tablet and landscape,
 * and supports System / Light / Dark themes.
 */
public class MainActivity extends Activity {

    private static final String PREFS_NAME = "bolo_prefs";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String STATE_TEXT = "state_text";

    private static final int THEME_SYSTEM = 0;
    private static final int THEME_LIGHT = 1;
    private static final int THEME_DARK = 2;

    private static final int INPUT_VIEW_ID = 1001;
    private static final int REQUEST_SAVE = 2001;
    private static final int REQUEST_BGM = 2003;

    private static final String KEY_VOICE = "voice";
    private static final String KEY_STYLE = "style";
    private static final String KEY_CUSTOM_STYLE = "custom_style";
    private static final String KEY_MODEL = "model";

    // All 30 prebuilt voices, the same list Story mode uses.
    private static final String[] VOICES = Voices.all();
    // Home showed only these 8 before; a saved index into that list is
    // remapped once so the chosen voice does not silently change.
    private static final String[] OLD_VOICES = {
            "Kore", "Puck", "Charon", "Fenrir",
            "Sulafat", "Aoede", "Algenib", "Gacrux"};
    private static final String PREVIEW_TEXT =
            "\u09a8\u09ae\u09b8\u09cd\u0995\u09be\u09b0, \u098f\u099f\u09be \u0986\u09ae\u09be\u09b0 \u0995\u09a3\u09cd\u09a0\u09b8\u09cd\u09ac\u09b0\u0964 \u0995\u09c7\u09ae\u09a8 \u09b2\u09be\u0997\u099b\u09c7?";
    private static final String[] STYLE_LABELS = {
            "Normal", "Happy", "Sad", "Excited", "Whisper", "Storytelling", "Custom"};
    private static final String[] STYLE_VALUES = {
            "", "happy and cheerful", "sad and soft", "excited and energetic",
            "whispering", "warm storytelling, expressive and unhurried", ""};
    private static final String[] MODEL_LABELS = {
            "Flash (best quality)", "Flash-Lite (faster)"};
    private static final String[] MODELS = {
            "gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"};

    private static final String[] TAGS = {
            "<short pause>", "<long pause>", "<laugh>", "<chuckle>",
            "<sigh>", "<gasp>", "<breath>"};

    private SharedPreferences settingsPrefs;
    private int themeMode;
    private boolean dark;

    private int colorBackground;
    private int colorSurface;
    private int colorText;
    private int colorMuted;
    private int colorAccent;
    private int colorBorder;

    private EditText input;
    private TextView characterCount;
    private TextView status;
    private ApiKeyStore apiKeyStore;
    private Button generateButton;
    private ProgressBar progress;
    private MediaPlayer player;
    private LinearLayout playerPanel;
    private Button playButton;
    private SeekBar seekBar;
    private TextView timeLabel;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) {
                updatePosition();
                handler.postDelayed(this, 250);
            }
        }
    };
    private static final String KEY_DRAFT = "draft_text";

    private Button cancelButton;
    private boolean loading;
    private StoryAudio storyAudio;
    private MediaPlayer previewPlayer;
    private PcmPlayer pcmPlayer;
    private boolean streamedAudio;
    private Button bgmButton;
    private FrameLayout.LayoutParams contentParams;
    private volatile int job;
    private final AtomicReference<HttpURLConnection> activeRequest = new AtomicReference<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        settingsPrefs = prefs;
        migrateVoiceIndex(prefs);
        storyAudio = new StoryAudio(getCacheDir());
        themeMode = prefs.getInt(KEY_THEME_MODE, THEME_SYSTEM);
        apiKeyStore = new ApiKeyStore(this);
        dark = resolveDarkMode();
        applyPalette();
        setContentView(buildUi(savedInstanceState));
        applySystemBars();
        showLastCrash();
        if (savedInstanceState != null && savedInstanceState.getBoolean("has_audio")
                && audioFile().exists()) {
            loadAudio(false);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("has_audio", player != null);
        if (input != null) {
            outState.putString(STATE_TEXT, input.getText().toString());
        }
    }

    /** Shows the previous crash, if any, so it can be screenshotted and sent. */
    private void showLastCrash() {
        String crash = CrashLog.read(this);
        if (crash == null) {
            return;
        }
        TextView text = new TextView(this);
        text.setText(crash);
        text.setTextSize(12);
        text.setTextIsSelectable(true);
        int pad = dp(16);
        text.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("Last crash: screenshot this and send it")
                .setView(scroll)
                .setPositiveButton("Close", (dialog, which) -> CrashLog.clear(this))
                .show();
    }

    private boolean resolveDarkMode() {
        if (themeMode == THEME_LIGHT) {
            return false;
        }
        if (themeMode == THEME_DARK) {
            return true;
        }
        int nightMask = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightMask == Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyPalette() {
        if (dark) {
            colorBackground = Color.parseColor("#0F1115");
            colorSurface = Color.parseColor("#1A1E24");
            colorText = Color.parseColor("#F2F4F7");
            colorMuted = Color.parseColor("#A7B0BC");
            colorAccent = Color.parseColor("#C2410C");
            colorBorder = Color.parseColor("#2A3038");
        } else {
            colorBackground = Color.parseColor("#F7F8FA");
            colorSurface = Color.WHITE;
            colorText = Color.parseColor("#171A1F");
            colorMuted = Color.parseColor("#5F6873");
            colorAccent = Color.parseColor("#C2410C");
            colorBorder = Color.parseColor("#DDE2E8");
        }
    }

    private void applySystemBars() {
        getWindow().setStatusBarColor(colorBackground);
        getWindow().setNavigationBarColor(colorBackground);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int appearance = dark
                        ? 0
                        : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(
                        appearance,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    private View buildUi(Bundle savedInstanceState) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colorBackground);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(colorBackground);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, pad, pad, pad);

        // Keep a readable column width on tablets and in landscape.
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int contentWidth = Math.min(screenWidth, dp(720));
        contentParams =
                new FrameLayout.LayoutParams(contentWidth,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
        contentParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.setLayoutParams(contentParams);

        // Edge-to-edge: keep content clear of system bars and the keyboard.
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets ime =
                        insets.getInsets(WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = Math.max(bars.bottom, ime.bottom);
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            content.setPadding(pad + left, pad + top, pad + right, pad + bottom);
            return insets;
        });

        // Clean home: title + History/Settings entries only. Theme and the
        // API key live on the Settings screen, past voices on History.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = makeText("Bolo", 28, colorText, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);
        Button history = makeHeaderButton("History", false);
        history.setOnClickListener(view ->
                startActivity(new Intent(this, HistoryActivity.class)));
        header.addView(history);
        Button settings = makeHeaderButton("Settings", false);
        settings.setOnClickListener(view ->
                startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings);
        content.addView(header);

        TextView subtitle = makeText("বাংলা টেক্সট-টু-স্পিচ", 15, colorMuted, false);
        LinearLayout.LayoutParams subtitleParams = wrapParams();
        subtitleParams.topMargin = dp(4);
        subtitle.setLayoutParams(subtitleParams);
        content.addView(subtitle);

        content.addView(makeSpacer(24));
        content.addView(makeLabel("Text"));

        content.addView(buildTagRow());

        input = new EditText(this);
        input.setId(INPUT_VIEW_ID);
        input.setHint("এখানে বাংলা লিখুন…");
        input.setTextSize(17);
        input.setTextColor(colorText);
        input.setHintTextColor(colorMuted);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(8);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        input.setBackground(rounded(colorSurface, colorBorder, 14));
        input.setContentDescription("Bangla text input");
        {
            String restored = savedInstanceState != null
                    ? savedInstanceState.getString(STATE_TEXT, "")
                    : settingsPrefs.getString(KEY_DRAFT, "");
            input.setText(restored);
            input.setSelection(restored.length());
        }
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        inputParams.topMargin = dp(8);
        input.setLayoutParams(inputParams);
        content.addView(input);

        characterCount = makeText("", 13, colorMuted, false);
        characterCount.setGravity(Gravity.END);
        LinearLayout.LayoutParams countParams = wrapParams();
        countParams.topMargin = dp(6);
        characterCount.setLayoutParams(countParams);
        content.addView(characterCount);
        updateCharacterCount();

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateCharacterCount();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        content.addView(makeSpacer(16));
        content.addView(makeLabel("Voice"));
        LinearLayout voiceRow = new LinearLayout(this);
        Button voicePicker = makePicker("Voice", voiceLabels(), KEY_VOICE);
        LinearLayout.LayoutParams pickerParams = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        pickerParams.topMargin = dp(8);
        voicePicker.setLayoutParams(pickerParams);
        voiceRow.addView(voicePicker);
        Button preview = new Button(this);
        preview.setText("\u25b6 Preview");
        preview.setAllCaps(false);
        preview.setTextSize(14);
        preview.setTextColor(colorText);
        preview.setMinHeight(dp(48));
        preview.setPadding(dp(14), 0, dp(14), 0);
        preview.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        preview.setContentDescription("Preview selected voice");
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
        previewParams.topMargin = dp(8);
        previewParams.leftMargin = dp(8);
        preview.setLayoutParams(previewParams);
        preview.setOnClickListener(view -> previewVoice());
        voiceRow.addView(preview);
        content.addView(voiceRow);
        content.addView(makeSpacer(12));
        content.addView(makeLabel("Style"));
        content.addView(makePicker("Style", STYLE_LABELS, KEY_STYLE));
        content.addView(makeSpacer(12));
        content.addView(makeLabel("Model"));
        content.addView(makePicker("Model", MODEL_LABELS, KEY_MODEL));
        content.addView(makeSpacer(12));
        content.addView(makeLabel("Background music"));
        bgmButton = makePickerButton();
        bgmButton.setOnClickListener(view -> bgmOptions());
        content.addView(bgmButton);
        showBgm();

        Button generate = new Button(this);
        generateButton = generate;
        generate.setText("Generate voice");
        generate.setAllCaps(false);
        generate.setTextSize(16);
        generate.setTextColor(Color.WHITE);
        generate.setMinHeight(dp(52));
        generate.setBackground(buttonBackground(colorAccent, colorAccent, 14));
        LinearLayout.LayoutParams generateParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        generateParams.topMargin = dp(16);
        generate.setLayoutParams(generateParams);
        generate.setOnClickListener(view -> onGenerateClicked());
        content.addView(generate);

        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.gravity = Gravity.CENTER_HORIZONTAL;
        progressParams.topMargin = dp(16);
        progress.setLayoutParams(progressParams);
        content.addView(progress);

        cancelButton = makeOutlineButton("Cancel");
        cancelButton.setVisibility(View.GONE);
        cancelButton.setOnClickListener(view -> {
            cancelJob();
            setLoading(false);
            status.setText("Cancelled. Tap Generate voice to continue.");
        });
        content.addView(cancelButton);

        playerPanel = buildPlayerPanel();
        content.addView(playerPanel);

        status = makeText("", 14, colorMuted, false);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = wrapParams();
        statusParams.topMargin = dp(14);
        status.setLayoutParams(statusParams);
        content.addView(status);

        Button story = makeOutlineButton("Story mode (multiple characters)");
        story.setOnClickListener(view ->
                startActivity(new Intent(this, StoryActivity.class)));
        content.addView(story);

        scroll.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return root;
    }

    private void onGenerateClicked() {
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            status.setText("আগে কিছু বাংলা লিখুন।");
            return;
        }
        String apiKey = apiKeyStore.load();
        if (apiKey == null) {
            status.setText("Save your Gemini API key in Settings first.");
            return;
        }
        String voice = VOICES[selected(KEY_VOICE, VOICES.length)];
        String model = MODELS[selected(KEY_MODEL, MODELS.length)];
        int styleIndex = selected(KEY_STYLE, STYLE_LABELS.length);
        String style = styleIndex == STYLE_LABELS.length - 1
                ? settingsPrefs.getString(KEY_CUSTOM_STYLE, "")
                : STYLE_VALUES[styleIndex];
        stopPlayer();
        stopPreview();
        stopStreamed();
        playerPanel.setVisibility(View.GONE);
        cancelJob();
        int current = job;
        setLoading(true);
        status.setText("Generating voice…");
        // Pronunciation dictionary changes only what is sent to Gemini.
        String spoken = Pronunciation.apply(this, text);
        List<String> parts = LongText.split(spoken);
        // Same text and settings give the same names, so finished parts are reused.
        String key = Integer.toHexString((model + voice + style + spoken).hashCode());
        executor.execute(() -> generate(current, key, parts, apiKey, model, voice, style, text));
    }

    private void generate(int current, String key, List<String> parts, String apiKey,
            String model, String voice, String style, String text) {
        File folder = new File(getCacheDir(), "parts");
        List<File> files = new ArrayList<>();
        int number = 0;
        try {
            folder.mkdirs();
            for (String part : parts) {
                number++;
                if (current != job) {
                    return;
                }
                File file = new File(folder, key + "_" + number + ".wav");
                if (!file.exists()) {
                    String progressText = "Generating part " + number + " of " + parts.size() + "…";
                    runOnUiThread(() -> {
                        if (current == job) {
                            status.setText(progressText);
                        }
                    });
                    // Stream PCM and play it as it arrives; the same
                    // quota wait-and-retry Story mode uses applies
                    // before any audio has been heard.
                    GeminiTtsClient.RetryJob control = new GeminiTtsClient.RetryJob() {
                        @Override
                        public boolean cancelled() {
                            return current != job;
                        }

                        @Override
                        public void waiting(int left) {
                            runOnUiThread(() -> {
                                if (current == job) {
                                    status.setText("Rate limit. Retrying in "
                                            + left + " s\u2026");
                                }
                            });
                        }
                    };
                    File raw = new File(folder, "temp.pcm");
                    long[] heard = {0};
                    try (java.io.BufferedOutputStream out =
                            new java.io.BufferedOutputStream(
                                    new FileOutputStream(raw))) {
                        try {
                            GeminiTtsClient.streamPcmRetrying(apiKey, part, model,
                                    voice, style, activeRequest, control, pcm -> {
                                        try {
                                            out.write(pcm);
                                        } catch (IOException ignored) {
                                        }
                                        heard[0] += pcm.length;
                                        playStreamed(pcm);
                                    });
                        } catch (GeminiTtsClient.TtsException e) {
                            if (heard[0] > 0 || e.fatal || current != job) {
                                throw e;
                            }
                            // Streaming unavailable for this request:
                            // fall back to the complete-WAV request.
                            byte[] wav = GeminiTtsClient.generateWavRetrying(
                                    apiKey, part, model, voice, style,
                                    activeRequest, control);
                            File temp = new File(folder, "temp");
                            try (FileOutputStream wavOut =
                                    new FileOutputStream(temp)) {
                                wavOut.write(wav);
                            }
                            if (!temp.renameTo(file)) {
                                throw new IOException("Could not store part");
                            }
                            heard[0] = -1;
                        }
                    }
                    if (heard[0] > 0) {
                        Wav.wrap(raw, file);
                        playStreamed(new byte[300 * Wav.BYTES_PER_MS]);
                    }
                    raw.delete();
                    runOnUiThread(() -> {
                        if (current == job) {
                            status.setText(progressText);
                        }
                    });
                }
                files.add(file);
            }
            if (current != job) {
                return;
            }
            LongText.join(files, audioFile(),
                    style.toLowerCase(Locale.US).contains("whisper")
                            ? LongText.QUIET_RMS : LongText.TARGET_RMS);
            boolean mixed = BgmMixer.mix(this, audioFile());
            boolean kept = addToHistory(text);
            for (File file : files) {
                file.delete();
            }
            boolean streamed = streamedAudio;
            finishStreamed();
            runOnUiThread(() -> {
                if (current == job) {
                    setLoading(false);
                    // Already heard it live; do not replay from the top.
                    loadAudio(!streamed);
                    if (!mixed) {
                        status.setText("Voice ready, but background music "
                                + "could not be mixed. Choose the file again.");
                    } else if (!kept) {
                        status.setText("Voice ready, but history could not be saved.");
                    }
                }
            });
        } catch (Exception e) {
            stopStreamed();
            String reason = e instanceof GeminiTtsClient.TtsException
                    ? e.getMessage() : "Could not create the audio.";
            String message = parts.size() > 1
                    ? "Part " + number + " of " + parts.size() + " failed. " + reason
                            + " Tap Generate voice to retry from this part."
                    : reason;
            runOnUiThread(() -> {
                if (current == job) {
                    setLoading(false);
                    status.setText(message);
                }
            });
        }
    }

    private synchronized void playStreamed(byte[] pcm) {
        if (pcmPlayer == null) {
            pcmPlayer = new PcmPlayer();
            pcmPlayer.start();
            streamedAudio = true;
            runOnUiThread(() -> status.setText("Playing as it generates\u2026"));
        }
        pcmPlayer.write(pcm);
    }

    private synchronized void finishStreamed() {
        if (pcmPlayer != null) {
            pcmPlayer.finish();
            pcmPlayer = null;
        }
    }

    private synchronized void stopStreamed() {
        if (pcmPlayer != null) {
            pcmPlayer.stop();
            pcmPlayer = null;
        }
        streamedAudio = false;
    }

    /** Stops the running job, if any. Finished parts stay for a retry. */
    private void cancelJob() {
        job++;
        stopStreamed();
        if (storyAudio != null) {
            storyAudio.abort();
        }
        HttpURLConnection connection = activeRequest.getAndSet(null);
        if (connection != null) {
            new Thread(connection::disconnect).start();
        }
    }

    private File historyFolder() {
        File folder = new File(getFilesDir(), "history");
        folder.mkdirs();
        return folder;
    }

    private boolean addToHistory(String text) {
        String id = String.valueOf(System.currentTimeMillis());
        try (InputStream in = new FileInputStream(audioFile());
             OutputStream audio = new FileOutputStream(new File(historyFolder(), id + ".wav"));
             OutputStream note = new FileOutputStream(new File(historyFolder(), id + ".txt"))) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                audio.write(chunk, 0, read);
            }
            note.write(text.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private Button makeHeaderButton(String label, boolean accent) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(accent ? Color.WHITE : colorText);
        button.setMinHeight(dp(48));
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setBackground(buttonBackground(
                accent ? colorAccent : colorSurface,
                accent ? colorAccent : colorBorder, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
        params.leftMargin = dp(8);
        button.setLayoutParams(params);
        return button;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Theme may have changed on the Settings screen.
        int mode = settingsPrefs.getInt(KEY_THEME_MODE, THEME_SYSTEM);
        if (mode != themeMode) {
            themeMode = mode;
            recreate();
        }
    }

    private Button makeOutlineButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(colorText);
        button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        params.topMargin = dp(12);
        button.setLayoutParams(params);
        return button;
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (themeMode == THEME_SYSTEM && resolveDarkMode() != dark) {
            recreate();
            return;
        }
        contentParams.width = Math.min(dp(config.screenWidthDp), dp(720));
        findViewById(android.R.id.content).requestLayout();
    }

    private View buildTagRow() {
        LinearLayout row = new LinearLayout(this);
        for (String tag : TAGS) {
            Button button = new Button(this);
            button.setText(tag.substring(1, tag.length() - 1));
            button.setAllCaps(false);
            button.setTextSize(13);
            button.setTextColor(colorText);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(dp(12), 0, dp(12), 0);
            button.setBackground(buttonBackground(colorSurface, colorBorder, 10));
            button.setContentDescription("Insert " + button.getText());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(48));
            params.rightMargin = dp(8);
            row.addView(button, params);
            button.setOnClickListener(view -> insertTag(tag));
        }
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.addView(row);
        LinearLayout.LayoutParams scrollerParams = wrapParams();
        scrollerParams.topMargin = dp(8);
        scroller.setLayoutParams(scrollerParams);
        return scroller;
    }

    /** Inserts the tag at the cursor, replacing any selection. */
    private void insertTag(String tag) {
        Editable text = input.getText();
        int a = input.getSelectionStart();
        int b = input.getSelectionEnd();
        int start = a < 0 ? text.length() : Math.min(a, b);
        int end = a < 0 ? text.length() : Math.max(a, b);
        String insert = tag;
        if (start > 0 && !Character.isWhitespace(text.charAt(start - 1))) {
            insert = " " + insert;
        }
        if (end >= text.length() || !Character.isWhitespace(text.charAt(end))) {
            insert = insert + " ";
        }
        text.replace(start, end, insert);
        input.setSelection(start + insert.length());
        input.requestFocus();
    }

    /** One-time remap from the old 8-voice index to the full 30-voice list. */
    private void migrateVoiceIndex(SharedPreferences prefs) {
        if (prefs.getBoolean("voice_list_30", false)) {
            return;
        }
        int old = prefs.getInt(KEY_VOICE, 0);
        String name = old >= 0 && old < OLD_VOICES.length ? OLD_VOICES[old] : "Kore";
        int index = 0;
        for (int i = 0; i < VOICES.length; i++) {
            if (VOICES[i].equals(name)) {
                index = i;
                break;
            }
        }
        prefs.edit().putInt(KEY_VOICE, index).putBoolean("voice_list_30", true).apply();
    }

    private static String[] voiceLabels() {
        String[] labels = new String[VOICES.length];
        for (int i = 0; i < VOICES.length; i++) {
            labels[i] = VOICES[i] + " (" + Voices.gender(VOICES[i]) + ")";
        }
        return labels;
    }

    /** Plays a short sample in the selected voice (cached, like Story). */
    private void previewVoice() {
        String apiKey = apiKeyStore.load();
        if (loading || apiKey == null) {
            status.setText(loading ? "Wait for generation to finish."
                    : "Save your Gemini API key in Settings first.");
            return;
        }
        String voice = VOICES[selected(KEY_VOICE, VOICES.length)];
        String model = MODELS[selected(KEY_MODEL, MODELS.length)];
        stopPlayer();
        stopPreview();
        cancelJob();
        int current = job;
        setLoading(true);
        status.setText("Loading " + voice + "\u2026");
        executor.execute(() -> {
            try {
                File file = storyAudio.fetch(apiKey, PREVIEW_TEXT, model, voice, "",
                        new StoryAudio.Job() {
                            @Override
                            public boolean cancelled() {
                                return current != job;
                            }

                            @Override
                            public void waiting(int left) {
                                runOnUiThread(() -> {
                                    if (current == job) {
                                        status.setText("Rate limit. Retrying in "
                                                + left + " s\u2026");
                                    }
                                });
                            }
                        });
                runOnUiThread(() -> {
                    if (current == job) {
                        setLoading(false);
                        status.setText("Preview: " + voice);
                        playPreview(file);
                    }
                });
            } catch (Exception e) {
                String message = e instanceof GeminiTtsClient.TtsException
                        ? e.getMessage() : "Could not play the preview.";
                runOnUiThread(() -> {
                    if (current == job) {
                        setLoading(false);
                        status.setText(message);
                    }
                });
            }
        });
    }

    private void playPreview(File file) {
        stopPreview();
        previewPlayer = new MediaPlayer();
        try {
            previewPlayer.setDataSource(file.getAbsolutePath());
            previewPlayer.setOnCompletionListener(mp -> stopPreview());
            previewPlayer.prepare();
            previewPlayer.start();
        } catch (Exception e) {
            stopPreview();
            status.setText("Could not play the preview.");
        }
    }

    private void stopPreview() {
        if (previewPlayer != null) {
            previewPlayer.release();
            previewPlayer = null;
        }
    }

    private int selected(String key, int length) {
        int index = settingsPrefs.getInt(key, 0);
        return index >= 0 && index < length ? index : 0;
    }

    private Button makePickerButton() {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(colorText);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        params.topMargin = dp(8);
        button.setLayoutParams(params);
        return button;
    }

    private void showBgm() {
        bgmButton.setText(BgmMixer.enabled(this)
                ? BgmMixer.label(this) + " \u00b7 " + BgmMixer.volumePercent(this)
                        + "%  \u25be"
                : "None  \u25be");
    }

    private void bgmOptions() {
        String[] options = BgmMixer.enabled(this)
                ? new String[] {"Choose music file", "Volume: "
                        + BgmMixer.volumePercent(this) + "% (tap to change)",
                        "Remove background music"}
                : new String[] {"Choose music file"};
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("Background music")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        pick.setType("audio/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(pick, REQUEST_BGM);
                    } else if (which == 1) {
                        int[] volumes = {10, 15, 20, 30, 40};
                        int current = BgmMixer.volumePercent(this);
                        int next = volumes[0];
                        for (int i = 0; i < volumes.length; i++) {
                            if (volumes[i] == current) {
                                next = volumes[(i + 1) % volumes.length];
                            }
                        }
                        settingsPrefs.edit()
                                .putInt(BgmMixer.KEY_VOLUME, next).apply();
                        showBgm();
                    } else {
                        settingsPrefs.edit().remove(BgmMixer.KEY_URI)
                                .remove(BgmMixer.KEY_NAME).apply();
                        showBgm();
                    }
                })
                .show();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQUEST_BGM && result == RESULT_OK && data != null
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
            settingsPrefs.edit().putString(BgmMixer.KEY_URI, uri.toString())
                    .putString(BgmMixer.KEY_NAME, name).apply();
            showBgm();
            status.setText("Background music will be mixed under the voice.");
        }
    }

    private Button makePicker(String title, String[] options, String key) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(colorText);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        params.topMargin = dp(8);
        button.setLayoutParams(params);
        showChoice(button, options, key);
        button.setOnClickListener(view -> new AlertDialog.Builder(this, dialogTheme())
                .setTitle(title)
                .setSingleChoiceItems(options, selected(key, options.length),
                        (dialog, which) -> {
                            settingsPrefs.edit().putInt(key, which).apply();
                            showChoice(button, options, key);
                            dialog.dismiss();
                            if (KEY_STYLE.equals(key) && which == options.length - 1) {
                                showCustomStyleDialog();
                            }
                        })
                .show());
        return button;
    }

    private void showChoice(Button button, String[] options, String key) {
        button.setText(options[selected(key, options.length)] + "  ▾");
    }

    private int dialogTheme() {
        return dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
    }

    private void showCustomStyleDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, dialogTheme());
        EditText field = new EditText(builder.getContext());
        field.setHint("e.g. angry, speaking slowly");
        field.setSingleLine(true);
        field.setText(settingsPrefs.getString(KEY_CUSTOM_STYLE, ""));
        builder.setTitle("Custom style (English works best)")
                .setView(field)
                .setPositiveButton("Save", (dialog, which) -> settingsPrefs.edit()
                        .putString(KEY_CUSTOM_STYLE, field.getText().toString().trim())
                        .apply())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setLoading(boolean value) {
        loading = value;
        if (value) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                    "android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[] {"android.permission.POST_NOTIFICATIONS"}, 2005);
            }
            GenerationService.start(this,
                    "Generating voice. You can leave the app.");
        } else {
            GenerationService.stop(this);
        }
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        cancelButton.setVisibility(loading ? View.VISIBLE : View.GONE);
        generateButton.setEnabled(!loading);
        generateButton.setText(loading ? "Generating…" : "Generate voice");
    }

    private File audioFile() {
        return new File(getCacheDir(), AudioShareProvider.FILE_NAME);
    }

    private LinearLayout buildPlayerPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        LinearLayout.LayoutParams panelParams = wrapParams();
        panelParams.topMargin = dp(16);
        panel.setLayoutParams(panelParams);

        seekBar = new SeekBar(this);
        seekBar.setMinimumHeight(dp(40));
        seekBar.setContentDescription("Seek");
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser && player != null) {
                    player.seekTo(value);
                    updateTime(value);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        panel.addView(seekBar, wrapParams());

        timeLabel = makeText("", 13, colorMuted, false);
        timeLabel.setGravity(Gravity.CENTER);
        panel.addView(timeLabel);

        LinearLayout row = new LinearLayout(this);
        playButton = makeDialogButton("Play", true);
        Button save = makeDialogButton("Download", false);
        Button share = makeDialogButton("Share", false);
        for (Button button : new Button[] {playButton, save, share}) {
            button.setTextColor(colorText);
            button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
            row.addView(button);
        }
        playButton.setTextColor(Color.WHITE);
        playButton.setBackground(buttonBackground(colorAccent, colorAccent, 12));
        playButton.setOnClickListener(view -> togglePlay());
        save.setOnClickListener(view -> onSaveClicked());
        share.setOnClickListener(view -> shareAudio());
        LinearLayout.LayoutParams rowParams = wrapParams();
        rowParams.topMargin = dp(8);
        panel.addView(row, rowParams);
        return panel;
    }

    private void loadAudio(boolean autoPlay) {
        stopPlayer();
        player = new MediaPlayer();
        try {
            player.setDataSource(audioFile().getAbsolutePath());
            player.prepare(); // Small local file.
            player.setOnCompletionListener(mp -> {
                playButton.setText("Play");
                updatePosition();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                stopPlayer();
                playerPanel.setVisibility(View.GONE);
                status.setText("Could not play the voice. Please try again.");
                return true;
            });
            seekBar.setMax(player.getDuration());
            seekBar.setProgress(0);
            updateTime(0);
            playButton.setText("Play");
            playerPanel.setVisibility(View.VISIBLE);
            status.setText("Voice ready.");
            if (autoPlay) {
                togglePlay();
            }
        } catch (Exception e) {
            stopPlayer();
            status.setText("Could not play the voice. Please try again.");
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
            player.start();
            playButton.setText("Pause");
            handler.post(ticker);
        }
    }

    private void updatePosition() {
        if (player != null) {
            seekBar.setProgress(player.getCurrentPosition());
            updateTime(player.getCurrentPosition());
        }
    }

    private void updateTime(int position) {
        timeLabel.setText(formatTime(position) + " / " + formatTime(player.getDuration()));
    }

    private static String formatTime(int millis) {
        int seconds = millis / 1000;
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void onSaveClicked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    REQUEST_SAVE);
            return;
        }
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("Download format")
                .setItems(new String[] {
                        "M4A (small, about 0.5 MB per minute)",
                        "WAV (original, about 2.9 MB per minute)"},
                        (dialog, which) -> executor.execute(() -> {
                            String name = which == 0
                                    ? AudioSaver.saveM4a(this, audioFile())
                                    : AudioSaver.save(this, audioFile());
                            runOnUiThread(() -> status.setText(name != null
                                    ? "Downloaded to Music/BanglaVoice/" + name
                                    : "Could not download. Check free storage and try again."));
                        }))
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_SAVE) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                onSaveClicked();
            } else {
                status.setText("Storage permission is needed to download.");
            }
        }
    }

    private void shareAudio() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("audio/wav");
        send.putExtra(Intent.EXTRA_STREAM, AudioShareProvider.URI);
        send.setClipData(ClipData.newRawUri("voice", AudioShareProvider.URI));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "Share voice"));
    }

    private void stopPlayer() {
        handler.removeCallbacks(ticker);
        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        settingsPrefs.edit().putString(KEY_DRAFT, input.getText().toString()).apply();
        stopPreview();
        if (player != null && player.isPlaying()) {
            togglePlay();
        }
    }

    @Override
    protected void onDestroy() {
        cancelJob();
        stopPlayer();
        stopPreview();
        executor.shutdownNow();
        super.onDestroy();
    }

    private Button makeDialogButton(String label, boolean first) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        button.setTextColor(colorText);
        button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        if (!first) {
            params.leftMargin = dp(8);
        }
        button.setLayoutParams(params);
        return button;
    }

    private void updateCharacterCount() {
        int count = input == null ? 0 : input.getText().length();
        characterCount.setText(String.format(Locale.US, "%d characters", count));
    }

    private TextView makeLabel(String text) {
        return makeText(text, 13, colorMuted, true);
    }

    private TextView makeText(String text, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        view.setLayoutParams(wrapParams());
        return view;
    }

    private View makeSpacer(int heightDp) {
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return spacer;
    }

    private LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** Button background with a pressed-state ripple; cards keep rounded(). */
    private RippleDrawable buttonBackground(int fillColor, int strokeColor,
            int radiusDp) {
        int ripple = fillColor == colorAccent
                ? Color.argb(70, 255, 255, 255)
                : Color.argb(45, Color.red(colorAccent), Color.green(colorAccent),
                        Color.blue(colorAccent));
        return new RippleDrawable(ColorStateList.valueOf(ripple),
                rounded(fillColor, strokeColor, radiusDp),
                rounded(Color.WHITE, Color.WHITE, radiusDp));
    }

    private GradientDrawable rounded(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fillColor);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(Math.max(1, dp(1)), strokeColor);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
