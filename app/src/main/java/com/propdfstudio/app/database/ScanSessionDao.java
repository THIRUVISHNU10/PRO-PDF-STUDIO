package com.propdfstudio.app.database;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface ScanSessionDao {
    @Query("SELECT * FROM scan_sessions WHERE isCompleted = 1 ORDER BY updatedAt DESC LIMIT 50")
    LiveData<List<ScanSessionEntity>> getCompletedScans();

    @Query("SELECT * FROM scan_sessions WHERE isCompleted = 0 AND pageCount > 0 ORDER BY updatedAt DESC LIMIT 1")
    LiveData<ScanSessionEntity> getLatestDraftScan();

    @Query("SELECT * FROM scan_sessions WHERE isCompleted = 0 AND pageCount > 0 ORDER BY updatedAt DESC LIMIT 1")
    ScanSessionEntity getLatestDraftScanSync();

    @Query("SELECT * FROM scan_sessions WHERE sessionId = :sessionId LIMIT 1")
    ScanSessionEntity findByIdSync(String sessionId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(ScanSessionEntity entity);

    @Update
    void update(ScanSessionEntity entity);

    @Delete
    void delete(ScanSessionEntity entity);

    @Query("DELETE FROM scan_sessions WHERE sessionId = :sessionId")
    void deleteById(String sessionId);
}
