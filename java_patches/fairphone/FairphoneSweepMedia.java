package com.google.android.patch.cameralooks;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;

final class FairphoneSweepMedia {
    private FairphoneSweepMedia() {}

    static long latest(Context context, boolean video, long afterId, long takenSince) {
        Uri collection = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String id = MediaStore.MediaColumns._ID;
        Bundle query = new Bundle();
        String selection = MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=? AND " + MediaStore.MediaColumns.IS_PENDING
                + "=0 AND " + MediaStore.MediaColumns.SIZE + ">0 AND " + id + ">? AND "
                + MediaStore.MediaColumns.DATE_TAKEN + ">=?";
        if (video) selection += " AND " + MediaStore.Video.VideoColumns.DURATION + ">0";
        query.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection);
        query.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                new String[] {context.getPackageName(), Long.toString(afterId), Long.toString(takenSince)});
        query.putStringArray(ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[] {id});
        query.putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
        query.putInt(ContentResolver.QUERY_ARG_LIMIT, 1);
        try (var cursor = context.getContentResolver().query(collection, new String[] {id}, query, null)) {
            if (cursor == null) throw new IllegalStateException("MediaStore query did not return a cursor");
            return cursor.moveToFirst() ? cursor.getLong(0) : -1;
        }
    }
}
