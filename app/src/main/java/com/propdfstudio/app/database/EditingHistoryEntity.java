package com.propdfstudio.app.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;

@Entity(tableName = "editing_history")
public class EditingHistoryEntity {
    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String documentName = "";

    @NonNull
    public String operationType = "";

    public String details;

    public String outputUriString;

    public String outputPath;

    public long inputSizeBytes;

    public long outputSizeBytes;

    public int pageCount;

    public long timestamp;

    public EditingHistoryEntity() {
    }

    @Ignore
    public EditingHistoryEntity(@NonNull String documentName, @NonNull String operationType,
                                String details, String outputUriString, String outputPath,
                                long inputSizeBytes, long outputSizeBytes, int pageCount) {
        this.documentName = documentName;
        this.operationType = operationType;
        this.details = details;
        this.outputUriString = outputUriString;
        this.outputPath = outputPath;
        this.inputSizeBytes = inputSizeBytes;
        this.outputSizeBytes = outputSizeBytes;
        this.pageCount = pageCount;
        this.timestamp = System.currentTimeMillis();
    }
}
