package com.propdfstudio.app.viewmodels;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.repository.DocumentRepository;

import java.util.List;

public class HomeViewModel extends AndroidViewModel {
    private final DocumentRepository repository;
    private final MutableLiveData<String> searchQuery = new MutableLiveData<>("");
    private final LiveData<List<DocumentEntity>> recentDocuments;
    private final LiveData<List<DocumentEntity>> recentlyEditedDocuments;
    private final LiveData<List<DocumentEntity>> searchResults;

    public HomeViewModel(@NonNull Application application) {
        super(application);
        repository = new DocumentRepository(application);
        recentDocuments = repository.getRecentDocuments(6);
        recentlyEditedDocuments = repository.getRecentlyEditedDocuments(6);
        searchResults = Transformations.switchMap(searchQuery, q -> {
            if (q == null || q.trim().isEmpty()) {
                return repository.getRecentDocuments(6);
            }
            return repository.searchDocuments(q.trim());
        });
    }

    public LiveData<List<DocumentEntity>> getRecentDocuments() {
        return recentDocuments;
    }

    public LiveData<List<DocumentEntity>> getRecentlyEditedDocuments() {
        return recentlyEditedDocuments;
    }

    public LiveData<List<DocumentEntity>> getSearchResults() {
        return searchResults;
    }

    public void setSearchQuery(String query) {
        searchQuery.setValue(query == null ? "" : query);
    }

    public DocumentRepository getRepository() {
        return repository;
    }
}
