package com.propdfstudio.app.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "documents", indices = {@Index(value = {"uriString"}, unique = false)})
public class DocumentEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String displayName = "";

    public String uriString;

    public String cachedPath;

    public long fileSizeBytes;

    public int pageCount;

    public long lastOpenedAt;

    public long lastModifiedAt;

    public boolean isEdited;

    public String lastOperation;

    public boolean isFavorite;

    public DocumentEntity() {
    }

    @Ignore
    public DocumentEntity(@NonNull String displayName, String uriString, String cachedPath,
                          long fileSizeBytes, int pageCount, boolean isEdited, String lastOperation) {
        long now = System.currentTimeMillis();
        this.displayName = displayName;
        this.uriString = uriString;
        this.cachedPath = cachedPath;
        this.fileSizeBytes = fileSizeBytes;
        this.pageCount = pageCount;
        this.lastOpenedAt = now;
        this.lastModifiedAt = now;
        this.isEdited = isEdited;
        this.lastOperation = lastOperation;
        this.isFavorite = false;
    }
}
