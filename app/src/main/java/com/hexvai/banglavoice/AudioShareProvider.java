package com.hexvai.banglavoice;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Read-only access to the one shared WAV in the cache; used only by Share. */
public class AudioShareProvider extends ContentProvider {

    static final String FILE_NAME = "Bolo_voice.wav";
    static final Uri URI = Uri.parse("content://com.hexvai.banglavoice.share/" + FILE_NAME);

    static final String STORY_NAME = "Bolo_story.wav";
    static final Uri STORY_URI =
            Uri.parse("content://com.hexvai.banglavoice.share/" + STORY_NAME);

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Only the two known files can ever be read. */
    private File file(Uri uri) throws FileNotFoundException {
        if (URI.equals(uri) || STORY_URI.equals(uri)) {
            return new File(getContext().getCacheDir(), uri.getLastPathSegment());
        }
        throw new FileNotFoundException("Not available");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Not available");
        }
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) {
        String[] columns = projection != null ? projection
                : new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) {
                row.add(uri.getLastPathSegment());
            } else if (OpenableColumns.SIZE.equals(column)) {
                try {
                    row.add(file(uri).length());
                } catch (FileNotFoundException e) {
                    row.add(null);
                }
            } else {
                row.add(null);
            }
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "audio/wav";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
