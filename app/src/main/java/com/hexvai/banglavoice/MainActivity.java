package com.hexvai.banglavoice;

import android.app.Activity;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.FileInputStream;
import android.widget.SeekBar;
import android.provider.MediaStore;
import android.os.Looper;
import android.os.Handler;
import android.os.Environment;
import android.net.Uri;
import android.media.MediaScannerConnection;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.content.ContentValues;
import android.Manifest;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import java.util.Collections;
import java.util.Arrays;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.net.HttpURLConnection;
import java.io.InputStreamReader;
import java.io.BufferedReader;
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

    private static final String KEY_VOICE = "voice";
    private static final String KEY_STYLE = "style";
    private static final String KEY_CUSTOM_STYLE = "custom_style";
    private static final String KEY_MODEL = "model";

    private static final String[] VOICES = {
            "Kore", "Puck", "Charon", "Fenrir",
            "Sulafat", "Aoede", "Algenib", "Gacrux"};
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
    private TextView apiKeyStatus;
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
    private FrameLayout.LayoutParams contentParams;
    private volatile int job;
    private final AtomicReference<HttpURLConnection> activeRequest = new AtomicReference<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        settingsPrefs = prefs;
        themeMode = prefs.getInt(KEY_THEME_MODE, THEME_SYSTEM);
        apiKeyStore = new ApiKeyStore(this);
        dark = resolveDarkMode();
        applyPalette();
        setContentView(buildUi(savedInstanceState));
        applySystemBars();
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

        TextView title = makeText("Bolo", 28, colorText, true);
        content.addView(title);

        TextView subtitle = makeText("বাংলা টেক্সট-টু-স্পিচ", 15, colorMuted, false);
        LinearLayout.LayoutParams subtitleParams = wrapParams();
        subtitleParams.topMargin = dp(4);
        subtitle.setLayoutParams(subtitleParams);
        content.addView(subtitle);

        content.addView(makeSpacer(20));
        content.addView(buildSettingsRow());

        content.addView(makeSpacer(24));
        content.addView(makeLabel("Theme"));
        content.addView(buildThemeRow());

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
        content.addView(makePicker("Voice", VOICES, KEY_VOICE));
        content.addView(makeSpacer(12));
        content.addView(makeLabel("Style"));
        content.addView(makePicker("Style", STYLE_LABELS, KEY_STYLE));
        content.addView(makeSpacer(12));
        content.addView(makeLabel("Model"));
        content.addView(makePicker("Model", MODEL_LABELS, KEY_MODEL));

        Button generate = new Button(this);
        generateButton = generate;
        generate.setText("Generate voice");
        generate.setAllCaps(false);
        generate.setTextSize(16);
        generate.setTextColor(Color.WHITE);
        generate.setMinHeight(dp(52));
        generate.setBackground(rounded(colorAccent, colorAccent, 14));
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

        Button history = makeOutlineButton("History");
        history.setOnClickListener(view -> showHistory());
        content.addView(history);

        TextView footer = makeText(
                "No API key is stored in the code or repository.",
                12, colorMuted, false);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footerParams = wrapParams();
        footerParams.topMargin = dp(28);
        footer.setLayoutParams(footerParams);
        content.addView(footer);

        scroll.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return root;
    }

    private View buildThemeRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(8);
        row.setLayoutParams(rowParams);

        row.addView(makeThemeButton("System", THEME_SYSTEM, true));
        row.addView(makeThemeButton("Light", THEME_LIGHT, false));
        row.addView(makeThemeButton("Dark", THEME_DARK, false));
        return row;
    }

    private Button makeThemeButton(String label, int mode, boolean first) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        boolean selected = themeMode == mode;
        button.setTextColor(selected ? Color.WHITE : colorText);
        button.setBackground(rounded(
                selected ? colorAccent : colorSurface,
                selected ? colorAccent : colorBorder,
                12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        if (!first) {
            params.leftMargin = dp(8);
        }
        button.setLayoutParams(params);
        button.setOnClickListener(view -> {
            if (themeMode != mode) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                        .edit()
                        .putInt(KEY_THEME_MODE, mode)
                        .apply();
                recreate();
            }
        });
        return button;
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
            refreshApiKeyStatus();
            return;
        }
        String voice = VOICES[selected(KEY_VOICE, VOICES.length)];
        String model = MODELS[selected(KEY_MODEL, MODELS.length)];
        int styleIndex = selected(KEY_STYLE, STYLE_LABELS.length);
        String style = styleIndex == STYLE_LABELS.length - 1
                ? settingsPrefs.getString(KEY_CUSTOM_STYLE, "")
                : STYLE_VALUES[styleIndex];
        stopPlayer();
        playerPanel.setVisibility(View.GONE);
        cancelJob();
        int current = job;
        setLoading(true);
        status.setText("Generating voice…");
        List<String> parts = LongText.split(text);
        // Same text and settings give the same names, so finished parts are reused.
        String key = Integer.toHexString((model + voice + style + text).hashCode());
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
                    byte[] wav = GeminiTtsClient.generateWav(apiKey, part, model, voice,
                            style, activeRequest);
                    File temp = new File(folder, "temp");
                    try (FileOutputStream out = new FileOutputStream(temp)) {
                        out.write(wav);
                    }
                    if (!temp.renameTo(file)) {
                        throw new IOException("Could not store part");
                    }
                }
                files.add(file);
            }
            if (current != job) {
                return;
            }
            LongText.join(files, audioFile());
            boolean kept = addToHistory(text);
            for (File file : files) {
                file.delete();
            }
            runOnUiThread(() -> {
                if (current == job) {
                    setLoading(false);
                    loadAudio(true);
                    if (!kept) {
                        status.setText("Voice ready, but history could not be saved.");
                    }
                }
            });
        } catch (Exception e) {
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

    /** Stops the running job, if any. Finished parts stay for a retry. */
    private void cancelJob() {
        job++;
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

    private void showHistory() {
        String[] names = historyFolder().list((folder, name) -> name.endsWith(".wav"));
        if (names == null || names.length == 0) {
            status.setText("No history yet.");
            return;
        }
        Arrays.sort(names, Collections.reverseOrder());
        String[] labels = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            String id = names[i].replace(".wav", "");
            String text = "";
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new FileInputStream(new File(historyFolder(), id + ".txt")),
                    StandardCharsets.UTF_8))) {
                String line = reader.readLine();
                text = line == null ? "" : line;
            } catch (IOException ignored) {
                // The audio is still usable without its text.
            }
            if (text.length() > 40) {
                text = text.substring(0, 40) + "…";
            }
            labels[i] = new SimpleDateFormat("dd MMM, HH:mm", Locale.US)
                    .format(new Date(Long.parseLong(id))) + "\n" + text;
        }
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("History")
                .setItems(labels, (dialog, which) -> showHistoryItem(names[which], labels[which]))
                .setNegativeButton("Close", null)
                .show();
    }

    private void showHistoryItem(String name, String label) {
        File audio = new File(historyFolder(), name);
        new AlertDialog.Builder(this, dialogTheme())
                .setMessage(label)
                .setPositiveButton("Play", (dialog, which) -> replay(audio))
                .setNegativeButton("Delete", (dialog, which) -> {
                    audio.delete();
                    new File(historyFolder(), name.replace(".wav", ".txt")).delete();
                    showHistory();
                })
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void replay(File source) {
        cancelJob();
        setLoading(false);
        stopPlayer();
        try {
            LongText.join(Collections.singletonList(source), audioFile());
            loadAudio(true);
        } catch (IOException e) {
            status.setText("Could not open this recording.");
        }
    }

    private Button makeOutlineButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(colorText);
        button.setBackground(rounded(colorSurface, colorBorder, 12));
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
            button.setBackground(rounded(colorSurface, colorBorder, 10));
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

    private int selected(String key, int length) {
        int index = settingsPrefs.getInt(key, 0);
        return index >= 0 && index < length ? index : 0;
    }

    private Button makePicker(String title, String[] options, String key) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(colorText);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(rounded(colorSurface, colorBorder, 12));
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

    private void setLoading(boolean loading) {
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
        Button save = makeDialogButton("Save", false);
        Button share = makeDialogButton("Share", false);
        for (Button button : new Button[] {playButton, save, share}) {
            button.setTextColor(colorText);
            button.setBackground(rounded(colorSurface, colorBorder, 12));
            row.addView(button);
        }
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
        String name = "Bolo_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date()) + ".wav";
        executor.execute(() -> {
            boolean saved = saveToMusic(name);
            runOnUiThread(() -> status.setText(saved
                    ? "Saved to Music/BanglaVoice/" + name
                    : "Could not save. Check free storage and try again."));
        });
    }

    private boolean saveToMusic(String name) {
        Uri uri = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav");
                values.put(MediaStore.Audio.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MUSIC + "/BanglaVoice");
                values.put(MediaStore.Audio.Media.IS_PENDING, 1);
                uri = getContentResolver().insert(MediaStore.Audio.Media
                        .getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    copyAudio(out);
                }
                values.clear();
                values.put(MediaStore.Audio.Media.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
            } else {
                File folder = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MUSIC), "BanglaVoice");
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    return false;
                }
                File target = new File(folder, name);
                try (OutputStream out = new FileOutputStream(target)) {
                    copyAudio(out);
                }
                MediaScannerConnection.scanFile(this,
                        new String[] {target.getAbsolutePath()},
                        new String[] {"audio/wav"}, null);
            }
            return true;
        } catch (Exception e) {
            if (uri != null) {
                getContentResolver().delete(uri, null, null);
            }
            return false;
        }
    }

    private void copyAudio(OutputStream out) throws IOException {
        try (InputStream in = new FileInputStream(audioFile())) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQUEST_SAVE) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                onSaveClicked();
            } else {
                status.setText("Storage permission is needed to save.");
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
        if (player != null && player.isPlaying()) {
            togglePlay();
        }
    }

    @Override
    protected void onDestroy() {
        cancelJob();
        stopPlayer();
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildSettingsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(12), dp(12), dp(12));
        row.setBackground(rounded(colorSurface, colorBorder, 14));
        row.setLayoutParams(wrapParams());

        apiKeyStatus = makeText("", 14, colorMuted, false);
        apiKeyStatus.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(apiKeyStatus);
        refreshApiKeyStatus();

        Button settings = new Button(this);
        settings.setText("Settings");
        settings.setAllCaps(false);
        settings.setTextSize(14);
        settings.setTextColor(Color.WHITE);
        settings.setMinHeight(dp(44));
        settings.setBackground(rounded(colorAccent, colorAccent, 12));
        settings.setLayoutParams(new LinearLayout.LayoutParams(dp(104), dp(44)));
        settings.setOnClickListener(view -> showSettingsDialog());
        row.addView(settings);
        return row;
    }

    private void refreshApiKeyStatus() {
        if (apiKeyStatus == null) {
            return;
        }
        String key = apiKeyStore.load();
        apiKeyStatus.setText(key == null
                ? "Gemini API key: not saved"
                : "Gemini API key: " + ApiKeyStore.mask(key));
    }

    private void showSettingsDialog() {
        int pad = dp(20);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, dp(8), pad, 0);

        TextView saved = makeText("", 14, colorMuted, false);
        layout.addView(saved);

        EditText keyInput = new EditText(this);
        keyInput.setHint("Paste your Gemini API key");
        keyInput.setTextSize(15);
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setContentDescription("Gemini API key input");
        LinearLayout.LayoutParams keyParams = wrapParams();
        keyParams.topMargin = dp(12);
        keyInput.setLayoutParams(keyParams);
        layout.addView(keyInput);

        TextView message = makeText("", 13, colorMuted, false);
        LinearLayout.LayoutParams messageParams = wrapParams();
        messageParams.topMargin = dp(8);
        message.setLayoutParams(messageParams);
        layout.addView(message);

        keyInput.setTextColor(colorText);
        keyInput.setHintTextColor(colorMuted);

        AlertDialog dialog = new AlertDialog.Builder(this, dialogTheme())
                .setTitle("Settings")
                .setView(layout)
                .create();

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsParams = wrapParams();
        buttonsParams.topMargin = dp(16);
        buttons.setLayoutParams(buttonsParams);
        layout.addView(buttons);

        Button paste = makeDialogButton("Paste", true);
        Button save = makeDialogButton("Save", false);
        Button delete = makeDialogButton("Delete", false);
        Button close = makeDialogButton("Close", false);
        buttons.addView(paste);
        buttons.addView(save);
        buttons.addView(delete);
        buttons.addView(close);

        Runnable refresh = () -> {
            String key = apiKeyStore.load();
            saved.setText(key == null
                    ? "No API key saved yet."
                    : "Saved key: " + ApiKeyStore.mask(key));
            delete.setEnabled(key != null);
            refreshApiKeyStatus();
        };
        refresh.run();

        paste.setOnClickListener(view -> {
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0
                    && clip.getItemAt(0).getText() != null) {
                keyInput.setText(clip.getItemAt(0).getText().toString().trim());
                keyInput.setSelection(keyInput.getText().length());
                message.setText("Pasted. Tap Save to store it encrypted.");
            } else {
                message.setText("Clipboard is empty. Copy your key first.");
            }
        });

        save.setOnClickListener(view -> {
            String key = keyInput.getText().toString().trim();
            if (key.isEmpty()) {
                message.setText("Paste your API key first.");
                return;
            }
            if (key.contains(" ") || key.contains("\n") || key.contains("\t")) {
                message.setText("That does not look like an API key (it contains spaces).");
                return;
            }
            try {
                apiKeyStore.save(key);
                keyInput.setText("");
                message.setText("Saved. It is encrypted with Android Keystore "
                        + "and excluded from backup.");
                refresh.run();
            } catch (Exception e) {
                message.setText("Could not save the key on this device. Please try again.");
            }
        });

        delete.setOnClickListener(view -> {
            apiKeyStore.delete();
            keyInput.setText("");
            message.setText("API key deleted from this device.");
            refresh.run();
        });

        close.setOnClickListener(view -> dialog.dismiss());
        dialog.show();
    }

    private Button makeDialogButton(String label, boolean first) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        button.setTextColor(colorText);
        button.setBackground(rounded(colorSurface, colorBorder, 12));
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
