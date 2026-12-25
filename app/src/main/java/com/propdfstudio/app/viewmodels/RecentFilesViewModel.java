package com.propdfstudio.app.viewmodels;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.propdfstudio.app.database.DocumentEntity;
import com.propdfstudio.app.repository.DocumentRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class RecentFilesViewModel extends AndroidViewModel {
    public static final int FILTER_ALL = 0;
    public static final int FILTER_OPENED = 1;
    public static final int FILTER_EDITED = 2;

    public static final int SORT_RECENT = 0;
    public static final int SORT_NAME = 1;
    public static final int SORT_SIZE = 2;

    private final DocumentRepository repository;
    private final LiveData<List<DocumentEntity>> allDocuments;
    private final MutableLiveData<Integer> filterMode = new MutableLiveData<>(FILTER_ALL);
    private final MutableLiveData<Integer> sortMode = new MutableLiveData<>(SORT_RECENT);
    private final MutableLiveData<String> searchQuery = new MutableLiveData<>("");

    public RecentFilesViewModel(@NonNull Application application) {
        super(application);
        repository = new DocumentRepository(application);
        allDocuments = repository.getAllDocuments();
    }

    public LiveData<List<DocumentEntity>> getAllDocuments() {
        return allDocuments;
    }

    public LiveData<Integer> getFilterMode() {
        return filterMode;
    }

    public LiveData<Integer> getSortMode() {
        return sortMode;
    }

    public LiveData<String> getSearchQuery() {
        return searchQuery;
    }

    public void setFilterMode(int mode) {
        filterMode.setValue(mode);
    }

    public void setSortMode(int mode) {
        sortMode.setValue(mode);
    }

    public void setSearchQuery(String q) {
        searchQuery.setValue(q == null ? "" : q);
    }

    public List<DocumentEntity> applyFilterAndSort(List<DocumentEntity> input) {
        List<DocumentEntity> out = new ArrayList<>();
        if (input == null) return out;
        int fm = filterMode.getValue() == null ? FILTER_ALL : filterMode.getValue();
        int sm = sortMode.getValue() == null ? SORT_RECENT : sortMode.getValue();
        String q = searchQuery.getValue() == null ? "" : searchQuery.getValue().trim().toLowerCase(Locale.ROOT);

        for (DocumentEntity d : input) {
            if (fm == FILTER_EDITED && !d.isEdited) continue;
            if (fm == FILTER_OPENED && d.isEdited) continue;
            if (!q.isEmpty() && !d.displayName.toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(d);
        }
        if (sm == SORT_NAME) {
            out.sort(Comparator.comparing(a -> a.displayName.toLowerCase(Locale.ROOT)));
        } else if (sm == SORT_SIZE) {
            out.sort((a, b) -> Long.compare(b.fileSizeBytes, a.fileSizeBytes));
        } else {
            out.sort((a, b) -> Long.compare(
                    Math.max(b.lastOpenedAt, b.lastModifiedAt),
                    Math.max(a.lastOpenedAt, a.lastModifiedAt)));
        }
        return out;
    }

    public void deleteDocument(DocumentEntity entity) {
        repository.deleteDocument(entity);
    }
}
