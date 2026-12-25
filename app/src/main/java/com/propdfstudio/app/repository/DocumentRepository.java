package com.propdfstudio.app.repository;

import android.content.Context;

import androidx.lifecycle.LiveData;

import com.propdfstudio.app.database.DocumentDao;
import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.database.EditingHistoryDao;
import com.propdfstudio.app.database.EditingHistoryEntity;
import com.propdfstudio.app.database.ProPdfDatabase;
import com.propdfstudio.app.utils.AppExecutors;

import java.util.List;

public class DocumentRepository {
    private final DocumentDao documentDao;
    private final EditingHistoryDao historyDao;

    public DocumentRepository(Context context) {
        ProPdfDatabase db = ProPdfDatabase.getInstance(context);
        this.documentDao = db.documentDao();
        this.historyDao = db.editingHistoryDao();
    }

    public LiveData<List<DocumentEntity>> getAllDocuments() {
        return documentDao.getAllDocuments();
    }

    public LiveData<List<DocumentEntity>> getRecentDocuments(int limit) {
        return documentDao.getRecentDocuments(limit);
    }

    public LiveData<List<DocumentEntity>> getRecentlyEditedDocuments(int limit) {
        return documentDao.getRecentlyEditedDocuments(limit);
    }

    public LiveData<List<DocumentEntity>> getAllEditedDocuments() {
        return documentDao.getAllEditedDocuments();
    }

    public LiveData<List<DocumentEntity>> searchDocuments(String query) {
        return documentDao.searchDocuments(query);
    }

    public LiveData<List<EditingHistoryEntity>> getAllHistory() {
        return historyDao.getAllHistory();
    }

    public void recordDocumentOpened(String name, String uriString, String cachedPath, long sizeBytes, int pageCount) {
        AppExecutors.io().execute(() -> {
            DocumentEntity existing = null;
            if (uriString != null && !uriString.isEmpty()) {
                existing = documentDao.findByUri(uriString);
            }
            if (existing == null && cachedPath != null && !cachedPath.isEmpty()) {
                existing = documentDao.findByPath(cachedPath);
            }
            long now = System.currentTimeMillis();
            if (existing != null) {
                existing.displayName = name;
                existing.fileSizeBytes = sizeBytes > 0 ? sizeBytes : existing.fileSizeBytes;
                existing.pageCount = pageCount > 0 ? pageCount : existing.pageCount;
                existing.cachedPath = cachedPath != null ? cachedPath : existing.cachedPath;
                existing.lastOpenedAt = now;
                documentDao.update(existing);
            } else {
                DocumentEntity entity = new DocumentEntity(name, uriString, cachedPath, sizeBytes, pageCount, false, "Opened");
                documentDao.insert(entity);
            }
        });
    }

    public void recordDocumentEdited(String name, String uriString, String cachedPath,
                                     long inputSizeBytes, long outputSizeBytes, int pageCount,
                                     String operationType, String details) {
        AppExecutors.io().execute(() -> {
            DocumentEntity existing = null;
            if (uriString != null && !uriString.isEmpty()) {
                existing = documentDao.findByUri(uriString);
            }
            if (existing == null && cachedPath != null && !cachedPath.isEmpty()) {
                existing = documentDao.findByPath(cachedPath);
            }
            long now = System.currentTimeMillis();
            if (existing != null) {
                existing.displayName = name;
                existing.fileSizeBytes = outputSizeBytes;
                existing.pageCount = pageCount;
                existing.cachedPath = cachedPath != null ? cachedPath : existing.cachedPath;
                existing.lastOpenedAt = now;
                existing.lastModifiedAt = now;
                existing.isEdited = true;
                existing.lastOperation = operationType;
                documentDao.update(existing);
            } else {
                DocumentEntity entity = new DocumentEntity(name, uriString, cachedPath, outputSizeBytes, pageCount, true, operationType);
                documentDao.insert(entity);
            }
            EditingHistoryEntity history = new EditingHistoryEntity(
                    name, operationType, details, uriString, cachedPath,
                    inputSizeBytes, outputSizeBytes, pageCount);
            historyDao.insert(history);
        });
    }

    public void toggleFavorite(DocumentEntity entity) {
        AppExecutors.io().execute(() -> {
            entity.isFavorite = !entity.isFavorite;
            documentDao.update(entity);
        });
    }

    public void deleteDocument(DocumentEntity entity) {
        AppExecutors.io().execute(() -> documentDao.delete(entity));
    }

    public void clearRecentDocuments() {
        AppExecutors.io().execute(documentDao::deleteAll);
    }

    public void clearHistory() {
        AppExecutors.io().execute(historyDao::deleteAll);
    }

    public void deleteHistoryEntry(long id) {
        AppExecutors.io().execute(() -> historyDao.deleteById(id));
    }
}
