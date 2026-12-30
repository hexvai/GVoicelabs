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

/** Copies a WAV to Music/BanglaVoice. Call off the main thread. */
final class AudioSaver {

    private AudioSaver() {
    }

    /** Returns the saved file name, or null on failure. */
    static String save(Context context, File source) {
        String name = "Bolo_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(new Date()) + ".wav";
        Uri uri = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav");
                values.put(MediaStore.Audio.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MUSIC + "/BanglaVoice");
                values.put(MediaStore.Audio.Media.IS_PENDING, 1);
                uri = context.getContentResolver().insert(MediaStore.Audio.Media
                        .getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                    copy(source, out);
                }
                values.clear();
                values.put(MediaStore.Audio.Media.IS_PENDING, 0);
                context.getContentResolver().update(uri, values, null, null);
            } else {
                File folder = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MUSIC), "BanglaVoice");
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    return null;
                }
                File target = new File(folder, name);
                try (OutputStream out = new FileOutputStream(target)) {
                    copy(source, out);
                }
                MediaScannerConnection.scanFile(context,
                        new String[] {target.getAbsolutePath()},
                        new String[] {"audio/wav"}, null);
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
