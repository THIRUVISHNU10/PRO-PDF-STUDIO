package com.propdfstudio.app.database;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

@Database(
        entities = {DocumentEntity.class, EditingHistoryEntity.class, ScanSessionEntity.class},
        version = 2,
        exportSchema = true
)
public abstract class ProPdfDatabase extends RoomDatabase {
    private static volatile ProPdfDatabase instance;

    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `scan_sessions` ("
                    + "`sessionId` TEXT NOT NULL, "
                    + "`documentName` TEXT NOT NULL, "
                    + "`pagesJson` TEXT, "
                    + "`pageCount` INTEGER NOT NULL, "
                    + "`fileSizeBytes` INTEGER NOT NULL, "
                    + "`previewThumbPath` TEXT, "
                    + "`exportedPdfPath` TEXT, "
                    + "`exportedUriString` TEXT, "
                    + "`isCompleted` INTEGER NOT NULL, "
                    + "`ocrEnabled` INTEGER NOT NULL, "
                    + "`pageSizeLabel` TEXT, "
                    + "`createdAt` INTEGER NOT NULL, "
                    + "`updatedAt` INTEGER NOT NULL, "
                    + "PRIMARY KEY(`sessionId`))");
        }
    };

    public abstract DocumentDao documentDao();

    public abstract EditingHistoryDao editingHistoryDao();

    public abstract ScanSessionDao scanSessionDao();

    public static ProPdfDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (ProPdfDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    ProPdfDatabase.class,
                                    "pro_pdf_studio.db")
                            .addMigrations(MIGRATION_1_2)
                            .build();
                }
            }
        }
        return instance;
    }
}
