package com.hexvai.banglavoice;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Shared shell for the secondary screens (Settings, History): same palette,
 * column width and insets as the home screen, built in Java code only.
 */
abstract class ScreenActivity extends Activity {

    protected SharedPreferences prefs;
    protected boolean dark;
    protected int colorBackground;
    protected int colorSurface;
    protected int colorText;
    protected int colorMuted;
    protected int colorAccent;
    protected int colorBorder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("bolo_prefs", MODE_PRIVATE);
        int mode = prefs.getInt("theme_mode", 0);
        int night = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == 2 || (mode == 0 && night == Configuration.UI_MODE_NIGHT_YES);
        colorBackground = Color.parseColor(dark ? "#0F1115" : "#F7F8FA");
        colorSurface = Color.parseColor(dark ? "#1A1E24" : "#FFFFFF");
        colorText = Color.parseColor(dark ? "#F2F4F7" : "#171A1F");
        colorMuted = Color.parseColor(dark ? "#A7B0BC" : "#5F6873");
        colorAccent = Color.parseColor("#C2410C");
        colorBorder = Color.parseColor(dark ? "#2A3038" : "#DDE2E8");
        getWindow().setStatusBarColor(colorBackground);
        getWindow().setNavigationBarColor(colorBackground);
        // System-bar appearance is applied in buildScreen(), after
        // setContentView(): getInsetsController() needs the DecorView,
        // which does not exist yet here and crashes on launch.
    }

    private void applySystemBars() {
        if (dark) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                            | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    /** Sets the content view and returns the column to add views to. */
    protected LinearLayout buildScreen(String title) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colorBackground);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(colorBackground);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        content.setPadding(pad, pad, pad, pad);
        int contentWidth = Math.min(
                getResources().getDisplayMetrics().widthPixels, dp(720));
        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                contentWidth, FrameLayout.LayoutParams.WRAP_CONTENT);
        contentParams.gravity = Gravity.CENTER_HORIZONTAL;
        content.setLayoutParams(contentParams);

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

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = outlineButton("Back");
        back.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
        back.setOnClickListener(view -> finish());
        header.addView(back);
        TextView heading = label(title, 24, colorText, true);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        headingParams.leftMargin = dp(14);
        heading.setLayoutParams(headingParams);
        header.addView(heading);
        content.addView(header);
        content.addView(spacer(20));

        scroll.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        applySystemBars();
        return content;
    }

    protected TextView label(String text, int sizeSp, int color, boolean bold) {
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

    protected LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(rounded(colorSurface, colorBorder, 14));
        card.setLayoutParams(wrapParams());
        return card;
    }

    protected Button outlineButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(colorText);
        button.setMinHeight(dp(48));
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setBackground(buttonBackground(colorSurface, colorBorder, 12));
        return button;
    }

    protected Button accentButton(String text) {
        Button button = outlineButton(text);
        button.setTextColor(Color.WHITE);
        button.setBackground(buttonBackground(colorAccent, colorAccent, 12));
        return button;
    }

    /** Equal-width row button; pass first=true for the leftmost one. */
    protected Button rowButton(String text, boolean first, boolean accent) {
        Button button = accent ? accentButton(text) : outlineButton(text);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        if (!first) {
            params.leftMargin = dp(8);
        }
        button.setLayoutParams(params);
        return button;
    }

    protected View spacer(int heightDp) {
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return spacer;
    }

    protected LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    protected LinearLayout.LayoutParams topParams(int topDp) {
        LinearLayout.LayoutParams params = wrapParams();
        params.topMargin = dp(topDp);
        return params;
    }

    /** Button background with a pressed-state ripple; cards keep rounded(). */
    protected RippleDrawable buttonBackground(int fillColor, int strokeColor,
            int radiusDp) {
        int ripple = fillColor == colorAccent
                ? Color.argb(70, 255, 255, 255)
                : Color.argb(45, Color.red(colorAccent), Color.green(colorAccent),
                        Color.blue(colorAccent));
        return new RippleDrawable(ColorStateList.valueOf(ripple),
                rounded(fillColor, strokeColor, radiusDp),
                rounded(Color.WHITE, Color.WHITE, radiusDp));
    }

    protected GradientDrawable rounded(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fillColor);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(Math.max(1, dp(1)), strokeColor);
        return drawable;
    }

    protected int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
