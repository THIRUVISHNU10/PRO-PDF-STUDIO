package com.propdfstudio.app.models;

import android.net.Uri;

public class MergeFileItem {
    public final Uri uri;
    public final String fileName;
    public final String localPath;
    public final long fileSizeBytes;
    public final int pageCount;

    public MergeFileItem(Uri uri, String fileName, String localPath, long fileSizeBytes, int pageCount) {
        this.uri = uri;
        this.fileName = fileName;
        this.localPath = localPath;
        this.fileSizeBytes = fileSizeBytes;
        this.pageCount = pageCount;
    }
}
