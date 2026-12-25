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
public interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC")
    LiveData<List<DocumentEntity>> getAllDocuments();

    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC LIMIT :limit")
    LiveData<List<DocumentEntity>> getRecentDocuments(int limit);

    @Query("SELECT * FROM documents WHERE isEdited = 1 ORDER BY lastModifiedAt DESC LIMIT :limit")
    LiveData<List<DocumentEntity>> getRecentlyEditedDocuments(int limit);

    @Query("SELECT * FROM documents WHERE isEdited = 1 ORDER BY lastModifiedAt DESC")
    LiveData<List<DocumentEntity>> getAllEditedDocuments();

    @Query("SELECT * FROM documents WHERE displayName LIKE '%' || :query || '%' ORDER BY lastOpenedAt DESC")
    LiveData<List<DocumentEntity>> searchDocuments(String query);

    @Query("SELECT * FROM documents WHERE uriString = :uriString LIMIT 1")
    DocumentEntity findByUri(String uriString);

    @Query("SELECT * FROM documents WHERE cachedPath = :path LIMIT 1")
    DocumentEntity findByPath(String path);

    @Query("SELECT * FROM documents WHERE displayName = :name AND fileSizeBytes = :size LIMIT 1")
    DocumentEntity findByNameAndSize(String name, long size);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(DocumentEntity entity);

    @Update
    void update(DocumentEntity entity);

    @Delete
    void delete(DocumentEntity entity);

    @Query("DELETE FROM documents")
    void deleteAll();

    @Query("SELECT COUNT(*) FROM documents")
    int countAll();
}
