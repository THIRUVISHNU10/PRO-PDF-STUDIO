package com.propdfstudio.app.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "scan_sessions")
public class ScanSessionEntity {
    @PrimaryKey
    @NonNull
    public String sessionId = "";

    @NonNull
    public String documentName = "Scan";

    public String pagesJson = "[]";

    public int pageCount;

    public long fileSizeBytes;

    public String previewThumbPath;

    public String exportedPdfPath;

    public String exportedUriString;

    public boolean isCompleted;

    public boolean ocrEnabled;

    public String pageSizeLabel;

    public long createdAt;

    public long updatedAt;

    public ScanSessionEntity() {
    }

    @Ignore
    public ScanSessionEntity(@NonNull String sessionId, @NonNull String documentName) {
        long now = System.currentTimeMillis();
        this.sessionId = sessionId;
        this.documentName = documentName;
        this.pagesJson = "[]";
        this.pageCount = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }
}
