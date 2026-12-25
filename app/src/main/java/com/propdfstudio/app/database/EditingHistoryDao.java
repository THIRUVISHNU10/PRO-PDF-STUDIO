package com.propdfstudio.app.database;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface EditingHistoryDao {
    @Query("SELECT * FROM editing_history ORDER BY timestamp DESC LIMIT 200")
    LiveData<List<EditingHistoryEntity>> getAllHistory();

    @Insert
    long insert(EditingHistoryEntity entity);

    @Query("DELETE FROM editing_history WHERE id = :id")
    void deleteById(long id);

    @Query("DELETE FROM editing_history")
    void deleteAll();
}
