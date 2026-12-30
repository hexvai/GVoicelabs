package com.hexvai.banglavoice;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Saves the last crash to a private file so the next launch can show it.
 * The user has no PC, so this is how a crash report reaches the developer:
 * reopen the app, screenshot the dialog, send the screenshot.
 */
final class CrashLog {

    private static final String FILE_NAME = "last_crash.txt";

    private CrashLog() {
    }

    static void install(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter text = new StringWriter();
                error.printStackTrace(new PrintWriter(text));
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(text.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {
                // Never mask the original crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }

    /** Returns the saved crash text, or null when there is none. */
    static String read(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists()) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) != -1 && out.size() < 8000) {
                out.write(chunk, 0, read);
            }
            String text = new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? null : text;
        } catch (IOException e) {
            return null;
        }
    }

    static void clear(Context context) {
        new File(context.getFilesDir(), FILE_NAME).delete();
    }
}
