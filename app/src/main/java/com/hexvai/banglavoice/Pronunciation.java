package com.hexvai.banglavoice;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeMap;

/**
 * User pronunciation dictionary: a word and how it should be read,
 * e.g. "Hexvai" -> "হেক্সভাই". Applied to the text sent to Gemini
 * (whole-word matches only, longest first); the written text, history
 * and subtitles keep the original spelling.
 */
final class Pronunciation {

    private static final String PREF = "pronunciation_dict";

    private Pronunciation() {
    }

    static TreeMap<String, String> load(Context context) {
        TreeMap<String, String> entries = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        String saved = prefs(context).getString(PREF, null);
        if (saved != null) {
            try {
                JSONObject json = new JSONObject(saved);
                Iterator<String> keys = json.keys();
                while (keys.hasNext()) {
                    String word = keys.next();
                    String reading = json.optString(word, "").trim();
                    if (!word.trim().isEmpty() && !reading.isEmpty()) {
                        entries.put(word.trim(), reading);
                    }
                }
            } catch (Exception ignored) {
                // A damaged dictionary must never block generation.
            }
        }
        return entries;
    }

    static void save(Context context, TreeMap<String, String> entries) {
        JSONObject json = new JSONObject();
        try {
            for (java.util.Map.Entry<String, String> entry : entries.entrySet()) {
                json.put(entry.getKey(), entry.getValue());
            }
        } catch (Exception ignored) {
        }
        prefs(context).edit().putString(PREF, json.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("bolo_prefs", Context.MODE_PRIVATE);
    }

    /** Replaces dictionary words with their reading. Tags like <laugh> are left alone. */
    static String apply(Context context, String text) {
        TreeMap<String, String> entries = load(context);
        if (entries.isEmpty() || text == null || text.isEmpty()) {
            return text;
        }
        List<String> words = new ArrayList<>(entries.keySet());
        words.sort((a, b) -> Integer.compare(b.length(), a.length()));
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '<') {
                int end = text.indexOf('>', i);
                if (end > i) {
                    out.append(text, i, end + 1);
                    i = end + 1;
                    continue;
                }
            }
            String matched = null;
            for (String word : words) {
                int end = i + word.length();
                if (end <= text.length()
                        && text.regionMatches(true, i, word, 0, word.length())
                        && boundaryBefore(text, i)
                        && boundaryAfter(text, end)) {
                    matched = word;
                    break;
                }
            }
            if (matched != null) {
                out.append(entries.get(matched));
                i += matched.length();
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean boundaryBefore(String text, int index) {
        return index == 0 || !Character.isLetterOrDigit(text.charAt(index - 1));
    }

    private static boolean boundaryAfter(String text, int index) {
        return index >= text.length()
                || !Character.isLetterOrDigit(text.charAt(index));
    }
}
