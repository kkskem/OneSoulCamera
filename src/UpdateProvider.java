package com.lingying.heying;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

/** Serves only the completed update. No part of the URI is used as a filesystem path. */
public final class UpdateProvider extends ContentProvider {
    @Override public boolean onCreate() {
        return true;
    }

    @Override public String getType(Uri uri) {
        return UpdateApk.uri(getContext()).equals(uri) ? UpdateApk.MIME_TYPE : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || !UpdateApk.uri(getContext()).equals(uri)) {
            throw new FileNotFoundException("仅允许读取更新包");
        }
        File apk = UpdateApk.file(getContext());
        if (!apk.isFile()) throw new FileNotFoundException("更新包不存在");
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        if (!UpdateApk.uri(getContext()).equals(uri)) {
            throw new IllegalArgumentException("无效的更新包地址");
        }
        if (projection == null) {
            projection = new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        }
        List<String> columns = new ArrayList<>(2);
        for (String column : projection) {
            if (OpenableColumns.DISPLAY_NAME.equals(column) || OpenableColumns.SIZE.equals(column)) {
                columns.add(column);
            }
        }
        MatrixCursor cursor = new MatrixCursor(columns.toArray(new String[0]), 1);
        File apk = UpdateApk.file(getContext());
        if (apk.isFile() && !columns.isEmpty()) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                row.add(OpenableColumns.DISPLAY_NAME.equals(column) ? apk.getName() : apk.length());
            }
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("更新包只读");
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("更新包只读");
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("更新包只读");
    }
}
