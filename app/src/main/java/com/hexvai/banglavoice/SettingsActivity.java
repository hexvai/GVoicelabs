package com.hexvai.banglavoice;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Settings screen: theme and the Gemini API key. Home stays clean. */
public class SettingsActivity extends ScreenActivity {

    private ApiKeyStore apiKeyStore;
    private TextView savedLabel;
    private TextView message;
    private EditText keyInput;
    private Button deleteButton;
    private LinearLayout dictionaryList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        apiKeyStore = new ApiKeyStore(this);
        LinearLayout content = buildScreen("Settings");

        content.addView(label("Theme", 13, colorMuted, true));
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        themeRow.setLayoutParams(topParams(8));
        int mode = prefs.getInt("theme_mode", 0);
        String[] labels = {"System", "Light", "Dark"};
        for (int i = 0; i < labels.length; i++) {
            int value = i;
            Button button = rowButton(labels[i], i == 0, mode == value);
            button.setOnClickListener(view -> {
                if (prefs.getInt("theme_mode", 0) != value) {
                    prefs.edit().putInt("theme_mode", value).apply();
                    recreate();
                }
            });
            themeRow.addView(button);
        }
        content.addView(themeRow);

        content.addView(spacer(24));
        content.addView(label("Gemini API key", 13, colorMuted, true));

        LinearLayout card = card();
        card.setLayoutParams(topParams(8));
        savedLabel = label("", 14, colorMuted, false);
        card.addView(savedLabel);

        keyInput = new EditText(this);
        keyInput.setHint("Paste your Gemini API key");
        keyInput.setTextSize(15);
        keyInput.setTextColor(colorText);
        keyInput.setHintTextColor(colorMuted);
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        keyInput.setBackground(rounded(colorBackground, colorBorder, 12));
        keyInput.setContentDescription("Gemini API key input");
        keyInput.setLayoutParams(topParams(12));
        card.addView(keyInput);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setLayoutParams(topParams(12));
        Button paste = rowButton("Paste", true, false);
        Button save = rowButton("Save", false, true);
        deleteButton = rowButton("Delete", false, false);
        buttons.addView(paste);
        buttons.addView(save);
        buttons.addView(deleteButton);
        card.addView(buttons);

        message = label("", 13, colorMuted, false);
        message.setLayoutParams(topParams(10));
        card.addView(message);
        content.addView(card);

        TextView note = label(
                "The key is encrypted with Android Keystore, kept in private "
                        + "app storage and excluded from backup. No API key is "
                        + "stored in the code or repository.",
                12, colorMuted, false);
        note.setLayoutParams(topParams(16));
        content.addView(note);

        content.addView(spacer(24));
        content.addView(label("Pronunciation dictionary", 13, colorMuted, true));
        TextView dictNote = label(
                "Words the voice says wrong: add the word and how it should "
                        + "be read, e.g. Hexvai \u2192 \u09b9\u09c7\u0995\u09cd\u09b8\u09ad\u09be\u0987. "
                        + "Used on Home and in Story mode; your written text "
                        + "stays unchanged.",
                12, colorMuted, false);
        dictNote.setLayoutParams(topParams(8));
        content.addView(dictNote);
        dictionaryList = new LinearLayout(this);
        dictionaryList.setOrientation(LinearLayout.VERTICAL);
        content.addView(dictionaryList);
        Button addWord = outlineButton("Add word");
        addWord.setLayoutParams(topParams(8));
        addWord.setOnClickListener(view -> editWord(null));
        content.addView(addWord);
        showDictionary();

        content.addView(spacer(24));
        content.addView(label("App updates", 13, colorMuted, true));
        Button releases = outlineButton("Open APK release page");
        releases.setLayoutParams(topParams(8));
        releases.setOnClickListener(view -> startActivity(new Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://github.com/hexvai/GVoicelabs/releases/latest"))));
        content.addView(releases);
        TextView releaseNote = label(
                "The latest Bolo APK is published there. Download it from "
                        + "that page and install it to update.",
                12, colorMuted, false);
        releaseNote.setLayoutParams(topParams(10));
        content.addView(releaseNote);

        paste.setOnClickListener(view -> pasteKey());
        save.setOnClickListener(view -> saveKey());
        deleteButton.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("Delete API keys?")
                .setMessage("All saved keys will be removed. Generating "
                        + "voice will stop working until you save a key again.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    apiKeyStore.delete();
                    keyInput.setText("");
                    message.setText("API key deleted from this device.");
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show());
        refresh();
    }

    private void showDictionary() {
        dictionaryList.removeAllViews();
        java.util.TreeMap<String, String> entries = Pronunciation.load(this);
        if (entries.isEmpty()) {
            TextView empty = label("No words yet.", 13, colorMuted, false);
            empty.setLayoutParams(topParams(8));
            dictionaryList.addView(empty);
            return;
        }
        for (java.util.Map.Entry<String, String> entry : entries.entrySet()) {
            Button row = outlineButton(entry.getKey() + "  \u2192  " + entry.getValue());
            row.setLayoutParams(topParams(8));
            row.setContentDescription("Edit pronunciation of " + entry.getKey());
            row.setOnClickListener(view -> editWord(entry.getKey()));
            dictionaryList.addView(row);
        }
    }

    /** Adds a word, or edits/deletes the tapped one. */
    private void editWord(String existing) {
        java.util.TreeMap<String, String> entries = Pronunciation.load(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        form.setPadding(pad, dp(8), pad, 0);
        EditText word = new EditText(this);
        word.setHint("Word, e.g. Hexvai");
        word.setSingleLine(true);
        EditText reading = new EditText(this);
        reading.setHint("Read as, e.g. \u09b9\u09c7\u0995\u09cd\u09b8\u09ad\u09be\u0987");
        reading.setSingleLine(true);
        if (existing != null) {
            word.setText(existing);
            reading.setText(entries.get(existing));
        }
        form.addView(word);
        form.addView(reading);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Add word" : "Edit word")
                .setView(form)
                .setPositiveButton("Save", (dialog, which) -> {
                    String key = word.getText().toString().trim();
                    String value = reading.getText().toString().trim();
                    if (key.isEmpty() || value.isEmpty()) {
                        return;
                    }
                    if (existing != null) {
                        entries.remove(existing);
                    }
                    entries.put(key, value);
                    Pronunciation.save(this, entries);
                    showDictionary();
                })
                .setNegativeButton("Cancel", null);
        if (existing != null) {
            builder.setNeutralButton("Delete", (dialog, which) -> {
                entries.remove(existing);
                Pronunciation.save(this, entries);
                showDictionary();
            });
        }
        builder.show();
    }

    private void refresh() {
        String key = apiKeyStore.load();
        savedLabel.setText(key == null
                ? "No API key saved yet."
                : "Saved keys: " + key.split("\n").length + "\n"
                        + java.util.Arrays.stream(key.split("\n"))
                                .map(ApiKeyStore::mask)
                                .collect(java.util.stream.Collectors.joining("\n")));
        deleteButton.setEnabled(key != null);
    }

    private void pasteKey() {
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
    }

    private void saveKey() {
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
            // Each save adds one more key; duplicates are ignored.
            // Generation rotates to the next key when one runs out.
            String saved = apiKeyStore.load();
            if (saved == null) {
                apiKeyStore.save(key);
            } else if (!java.util.Arrays.asList(saved.split("\n")).contains(key)) {
                apiKeyStore.save(saved + "\n" + key);
            }
            keyInput.setText("");
            message.setText("Saved. It is encrypted with Android Keystore "
                    + "and excluded from backup.");
            refresh();
        } catch (Exception e) {
            message.setText("Could not save the key on this device. Please try again.");
        }
    }
}
