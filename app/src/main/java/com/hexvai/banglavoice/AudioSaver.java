package com.hexvai.banglavoice;

import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Saves WAV/M4A to Music/BanglaVoice, SRT to Download. Call off the main thread. */
final class AudioSaver {

    private AudioSaver() {
    }

    /** Returns the saved file name, or null on failure. */
    static String save(Context context, File source) {
        return saveFile(context, source, stamp() + ".wav", "audio/wav",
                Environment.DIRECTORY_MUSIC, true);
    }

    /** Encodes the WAV to M4A (AAC, far smaller) and saves that instead. */
    static String saveM4a(Context context, File wav) {
        File m4a = new File(context.getCacheDir(), "export.m4a");
        try {
            M4aEncoder.encode(wav, m4a);
        } catch (Exception e) {
            return null;
        }
        String name = saveFile(context, m4a, stamp() + ".m4a", "audio/mp4",
                Environment.DIRECTORY_MUSIC, true);
        m4a.delete();
        return name;
    }

    /** Saves subtitles to Download/BanglaVoice. */
    static String saveSrt(Context context, String srt) {
        File temp = new File(context.getCacheDir(), "export.srt");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(srt.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
        String name = saveFile(context, temp, stamp() + ".srt",
                "application/x-subrip", Environment.DIRECTORY_DOWNLOADS, false);
        temp.delete();
        return name;
    }

    private static String stamp() {
        return "Bolo_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date());
    }

    private static String saveFile(Context context, File source, String name,
            String mime, String directory, boolean audio) {
        Uri uri = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        directory + "/BanglaVoice");
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri collection = audio
                        ? MediaStore.Audio.Media.getContentUri(
                                MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Downloads.getContentUri(
                                MediaStore.VOLUME_EXTERNAL_PRIMARY);
                uri = context.getContentResolver().insert(collection, values);
                try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                    copy(source, out);
                }
                values.clear();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(uri, values, null, null);
            } else {
                File folder = new File(Environment.getExternalStoragePublicDirectory(
                        directory), "BanglaVoice");
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    return null;
                }
                File target = new File(folder, name);
                try (OutputStream out = new FileOutputStream(target)) {
                    copy(source, out);
                }
                MediaScannerConnection.scanFile(context,
                        new String[] {target.getAbsolutePath()},
                        new String[] {mime}, null);
            }
            return name;
        } catch (Exception e) {
            if (uri != null) {
                context.getContentResolver().delete(uri, null, null);
            }
            return null;
        }
    }

    private static void copy(File source, OutputStream out) throws IOException {
        try (InputStream in = new FileInputStream(source)) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) != -1) {
                out.write(chunk, 0, read);
            }
        }
    }
}
