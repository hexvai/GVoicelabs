package com.hexvai.banglavoice;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        themeMode = prefs.getInt(KEY_THEME_MODE, THEME_SYSTEM);
        dark = resolveDarkMode();
        applyPalette();
        applySystemBars();
        setContentView(buildUi(savedInstanceState));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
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
        FrameLayout.LayoutParams contentParams =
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

        content.addView(makeSpacer(24));
        content.addView(makeLabel("Theme"));
        content.addView(buildThemeRow());

        content.addView(makeSpacer(24));
        content.addView(makeLabel("Text"));

        input = new EditText(this);
        input.setId(INPUT_VIEW_ID);
        input.setHint("এখানে বাংলা লিখুন…");
        input.setTextSize(17);
        input.setTextColor(colorText);
        input.setHintTextColor(colorMuted);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(6);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        input.setBackground(rounded(colorSurface, colorBorder, 14));
        input.setContentDescription("Bangla text input");
        if (savedInstanceState != null) {
            String restored = savedInstanceState.getString(STATE_TEXT, "");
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

        Button generate = new Button(this);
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
        generate.setOnClickListener(view -> {
            if (input.getText().toString().trim().isEmpty()) {
                status.setText("আগে কিছু বাংলা লিখুন।");
            } else {
                status.setText("Phase 1 setup is complete. "
                        + "Voice generation will be added in the next phase.");
            }
        });
        content.addView(generate);

        status = makeText("", 14, colorMuted, false);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = wrapParams();
        statusParams.topMargin = dp(14);
        status.setLayoutParams(statusParams);
        content.addView(status);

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
