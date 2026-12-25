package com.propdfstudio.app.models;

import android.net.Uri;

public class ConvertFileItem {
    public final Uri uri;
    public final String fileName;
    public final String localPath;
    public final String extension;
    public final long fileSizeBytes;
    public final boolean supportedOffline;
    public final String statusNote;

    public ConvertFileItem(Uri uri, String fileName, String localPath, String extension,
                           long fileSizeBytes, boolean supportedOffline, String statusNote) {
        this.uri = uri;
        this.fileName = fileName;
        this.localPath = localPath;
        this.extension = extension;
        this.fileSizeBytes = fileSizeBytes;
        this.supportedOffline = supportedOffline;
        this.statusNote = statusNote;
    }
}
