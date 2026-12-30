// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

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

/**
 * Minimal zero-dependency ContentProvider exposing only the cached update APK
 * to the system PackageInstaller via FLAG_GRANT_READ_URI_PERMISSION.
 */
public final class UpdateFileProvider extends ContentProvider {
    public static final String AUTHORITY = "tenaya.korg1ch.remote.updateprovider";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY + "/apk");
    private static final String APK_NAME = "tenaya-remote-update.apk";

    public static File getApkFile(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, APK_NAME);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (uri == null || !"/apk".equals(uri.getPath()) || !"r".equals(mode)) {
            throw new FileNotFoundException("Unsupported URI or mode");
        }
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("No context");
        File apk = getApkFile(ctx);
        if (!apk.exists() || !apk.isFile()) {
            throw new FileNotFoundException("Update APK not cached");
        }
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (uri == null || !"/apk".equals(uri.getPath())) return null;
        Context ctx = getContext();
        if (ctx == null) return null;
        File apk = getApkFile(ctx);
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = APK_NAME;
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = apk.exists() ? apk.length() : 0L;
            }
        }
        MatrixCursor mc = new MatrixCursor(cols, 1);
        mc.addRow(row);
        return mc;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException(); }
}
