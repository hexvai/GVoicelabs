package com.hexvai.banglavoice;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns "[Emotion] speaker: dialogue" lines into an ordered list. */
final class StoryParser {

    static final String NARRATOR = "বর্ণনাকারী";

    static final String[] EMOTIONS = {
            "Normal", "Happy", "Sad", "Angry", "Excited", "Scared", "Nervous",
            "Whispering", "Laughing", "Crying", "Confused", "Surprised",
            "Sarcastic", "Relieved"};

    /** Sent as speech_metadata.style, matching EMOTIONS by index. */
    private static final String[] STYLES = {
            "", "happy and cheerful", "sad and subdued", "angry and tense",
            "excited and energetic", "scared, voice trembling", "nervous and hesitant",
            "whispering", "talking while laughing", "tearful, voice breaking",
            "confused and unsure", "surprised", "sarcastic", "relieved and relaxed"};

    static final int SHORT_PAUSE_MS = 500;
    static final int LONG_PAUSE_MS = 1200;

    private static final Pattern EMOTION_TAG = Pattern.compile("\\[\\s*([^\\]\\n]{1,30}?)\\s*\\]");
    private static final Pattern SPEAKER =
            Pattern.compile("^([^:：.!?।,<>\"“]{1,30})[:：]\\s*(.*)$");
    private static final Pattern EDGE_PAUSE_START =
            Pattern.compile("^<\\s*(short|long) pause\\s*>\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern EDGE_PAUSE_END =
            Pattern.compile("\\s*<\\s*(short|long) pause\\s*>$", Pattern.CASE_INSENSITIVE);

    static final class Line {
        int sourceLine;
        String speaker;
        String emotion = "Normal";
        /** Text sent to Gemini; empty when the line is only a pause. */
        String text;
        /** The line as written, without its emotion tag. */
        String written;
        int pauseBeforeMs;
        int pauseAfterMs;
        /** An unknown [tag], or null. */
        String unknownTag;

        String style() {
            for (int i = 0; i < EMOTIONS.length; i++) {
                if (EMOTIONS[i].equals(emotion)) {
                    return STYLES[i];
                }
            }
            return "";
        }
    }

    private StoryParser() {
    }

    static List<Line> parse(String story) {
        List<Line> lines = new ArrayList<>();
        String[] source = story.split("\n", -1);
        for (int i = 0; i < source.length; i++) {
            String rest = source[i].trim();
            if (rest.isEmpty()) {
                continue;
            }
            Line line = new Line();
            line.sourceLine = i;
            Matcher tag = EMOTION_TAG.matcher(rest);
            boolean found = false;
            while (tag.find()) {
                String known = emotion(tag.group(1));
                if (known == null) {
                    line.unknownTag = tag.group(1);
                } else if (!found) {
                    line.emotion = known;
                    found = true;
                }
            }
            // Bracket tags are directions; they must never be read aloud.
            rest = EMOTION_TAG.matcher(rest).replaceAll("").trim();
            if (rest.isEmpty()) {
                continue;
            }
            line.written = rest;
            Matcher speaker = SPEAKER.matcher(rest);
            if (speaker.matches() && speaker.group(1).trim().split("\\s+").length <= 4) {
                line.speaker = speaker.group(1).trim();
                rest = speaker.group(2).trim();
            } else {
                line.speaker = NARRATOR;
            }
            Matcher pause;
            while ((pause = EDGE_PAUSE_START.matcher(rest)).find()) {
                line.pauseBeforeMs += pauseMs(pause.group(1));
                rest = rest.substring(pause.end());
            }
            while ((pause = EDGE_PAUSE_END.matcher(rest)).find()) {
                line.pauseAfterMs += pauseMs(pause.group(1));
                rest = rest.substring(0, pause.start());
            }
            line.text = rest.trim();
            if (!line.text.isEmpty() || line.pauseBeforeMs + line.pauseAfterMs > 0) {
                lines.add(line);
            }
        }
        return lines;
    }

    private static int pauseMs(String kind) {
        return kind.equalsIgnoreCase("long") ? LONG_PAUSE_MS : SHORT_PAUSE_MS;
    }

    private static String emotion(String name) {
        for (String emotion : EMOTIONS) {
            if (emotion.equalsIgnoreCase(name)) {
                return emotion;
            }
        }
        return null;
    }
}
