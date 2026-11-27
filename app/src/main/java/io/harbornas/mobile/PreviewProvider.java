package io.harbornas.mobile;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public final class PreviewProvider extends ContentProvider {
    private static final String AUTHORITY = "io.harbornas.mobile.preview";

    @Override public boolean onCreate() { return true; }

    static Uri uri(String folder, String name) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(folder).appendPath(name).build();
    }

    static File root(Context context) { return new File(context.getCacheDir(), "previews"); }

    private File resolve(Uri uri) throws FileNotFoundException {
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2 || !parts.get(0).matches("[a-f0-9-]{36}")) throw new FileNotFoundException();
        try { DsmNas.validName(parts.get(1)); }
        catch (Exception ex) { throw new FileNotFoundException(); }
        File target = new File(new File(root(getContext()), parts.get(0)), parts.get(1));
        if (!target.isFile()) throw new FileNotFoundException();
        return target;
    }

    @Override public String getType(Uri uri) {
        List<String> parts = uri.getPathSegments();
        return parts.size() == 2 ? mime(parts.get(1)) : "application/octet-stream";
    }

    static String mime(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0) return "application/octet-stream";
        String ext = fileName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (type == null && ("md".equals(ext) || "yaml".equals(ext) || "yml".equals(ext) || "log".equals(ext)
                || "conf".equals(ext) || "ini".equals(ext))) return "text/plain";
        return type == null ? "application/octet-stream" : type;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String sort) {
        String[] columns = projection == null ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        try {
            File file = resolve(uri);
            Object[] values = new Object[columns.length];
            for (int index = 0; index < columns.length; index++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[index])) values[index] = file.getName();
                else if (OpenableColumns.SIZE.equals(columns[index])) values[index] = file.length();
            }
            cursor.addRow(values);
        } catch (FileNotFoundException ignored) { }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] arguments) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] arguments) { throw new UnsupportedOperationException(); }
}
