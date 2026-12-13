package io.github.ankissa.yueji;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;

/** Read-only installer grant for one verified APK. Never resolve paths from a URI. */
public final class UpdateProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://io.github.ankissa.yueji.update/Yueji.apk");
    static final String TYPE = "application/vnd.android.package-archive";
    static File apk(Context context) { return new File(context.getCacheDir(), "Yueji.apk"); }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return URI.equals(uri) ? TYPE : null; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!URI.equals(uri) || !"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(apk(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri, String[] projection, String where, String[] args, String order) {
        if (!URI.equals(uri)) return null;
        if (projection==null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        ArrayList<String> columns = new ArrayList<>();
        ArrayList<Object> values = new ArrayList<>();
        for (String column : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) values.add("Yueji.apk");
            else if (OpenableColumns.SIZE.equals(column)) values.add(apk(getContext()).length());
            else continue;
            columns.add(column);
        }
        MatrixCursor cursor = new MatrixCursor(columns.toArray(new String[0]));
        cursor.addRow(values);
        return cursor;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
