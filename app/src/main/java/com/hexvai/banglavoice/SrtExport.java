package com.hexvai.banglavoice;

import java.util.List;
import java.util.Locale;

/** Builds an .srt subtitle file from merged story line timings. */
final class SrtExport {

    private SrtExport() {
    }

    static String build(List<StoryParser.Line> lines, int[] starts, int[] ends,
            boolean withSpeaker) {
        StringBuilder srt = new StringBuilder();
        int number = 0;
        for (int i = 0; i < lines.size(); i++) {
            StoryParser.Line line = lines.get(i);
            String text = line.text.replaceAll("<[^>]*>", " ")
                    .replaceAll("\\s+", " ").trim();
            if (text.isEmpty() || starts == null || i >= starts.length) {
                continue;
            }
            int start = starts[i] + line.pauseBeforeMs;
            int end = ends != null && i < ends.length ? ends[i] : start + 1000;
            if (end <= start) {
                end = start + 500;
            }
            number++;
            srt.append(number).append('\n');
            srt.append(timestamp(start)).append(" --> ").append(timestamp(end)).append('\n');
            if (withSpeaker) {
                srt.append(line.speaker).append(": ");
            }
            srt.append(text).append("\n\n");
        }
        return srt.toString();
    }

    private static String timestamp(int millis) {
        int hours = millis / 3_600_000;
        int minutes = millis % 3_600_000 / 60_000;
        int seconds = millis % 60_000 / 1000;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d",
                hours, minutes, seconds, millis % 1000);
    }
}
