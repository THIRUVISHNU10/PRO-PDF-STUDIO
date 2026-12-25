package com.propdfstudio.app.viewmodels;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;

import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.pdf.UndoRedoManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Holds the live editing session page list, selection state, and Command-based Undo/Redo stack.
 */
public class PdfEditorViewModel extends AndroidViewModel {
    private final List<PageModel> pages = new ArrayList<>();
    private final Set<String> selectedIds = new LinkedHashSet<>();
    private final UndoRedoManager undoRedoManager = new UndoRedoManager();
    private String sourceFilePath;
    private String documentName = "document.pdf";
    private String password;
    private long originalSizeBytes;
    private boolean hasUnsavedChanges;

    public PdfEditorViewModel(@NonNull Application application) {
        super(application);
    }

    public void startSession(String filePath, String name, String password, long sizeBytes, int pageCount) {
        this.sourceFilePath = filePath;
        this.documentName = name != null ? name : "document.pdf";
        this.password = password;
        this.originalSizeBytes = sizeBytes;
        this.hasUnsavedChanges = false;
        this.pages.clear();
        this.selectedIds.clear();
        this.undoRedoManager.clear();
        for (int i = 0; i < pageCount; i++) {
            pages.add(new PageModel(filePath, i, 0, "Page " + (i + 1), false));
        }
    }

    public List<PageModel> getPages() {
        return pages;
    }

    public Set<String> getSelectedIds() {
        return selectedIds;
    }

    public String getSourceFilePath() {
        return sourceFilePath;
    }

    public String getDocumentName() {
        return documentName;
    }

    public String getPassword() {
        return password;
    }

    public long getOriginalSizeBytes() {
        return originalSizeBytes;
    }

    public boolean hasUnsavedChanges() {
        return hasUnsavedChanges;
    }

    public boolean canUndo() {
        return undoRedoManager.canUndo();
    }

    public boolean canRedo() {
        return undoRedoManager.canRedo();
    }

    public String getUndoDescription() {
        return undoRedoManager.peekUndoDescription();
    }

    public String getRedoDescription() {
        return undoRedoManager.peekRedoDescription();
    }

    public void toggleSelection(String uniqueId) {
        if (selectedIds.contains(uniqueId)) selectedIds.remove(uniqueId);
        else selectedIds.add(uniqueId);
    }

    public void selectAll() {
        selectedIds.clear();
        for (PageModel p : pages) selectedIds.add(p.uniqueId);
    }

    public void deselectAll() {
        selectedIds.clear();
    }

    public List<Integer> getSelectedOneBasedPositions() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            if (selectedIds.contains(pages.get(i).uniqueId)) list.add(i + 1);
        }
        return list;
    }

    public List<Integer> getSelectedZeroBasedIndices() {
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            if (selectedIds.contains(pages.get(i).uniqueId)) list.add(i);
        }
        return list;
    }

    public boolean deleteSelected() {
        if (selectedIds.isEmpty()) return false;
        if (selectedIds.size() >= pages.size()) return false; // prevent empty PDF
        List<PageModel> before = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> after = UndoRedoManager.SnapshotCommand.cloneList(pages);
        after.removeIf(p -> selectedIds.contains(p.uniqueId));
        String desc = "Delete " + selectedIds.size() + (selectedIds.size() == 1 ? " page" : " pages");
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand(desc, before, after), pages);
        selectedIds.clear();
        hasUnsavedChanges = true;
        return true;
    }

    /**
     * Duplicates selected pages N times.
     * insertMode: 0 = immediately after each original page, 1 = end of document, 2 = custom 1-based position.
     */
    public boolean duplicateSelected(int copies, int insertMode, int customOneBasedPos) {
        if (selectedIds.isEmpty() || copies < 1) return false;
        List<PageModel> before = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> after = new ArrayList<>();

        if (insertMode == 0) {
            for (PageModel p : pages) {
                after.add(p.deepCopyWithSameId());
                if (selectedIds.contains(p.uniqueId)) {
                    for (int c = 1; c <= copies; c++) {
                        String copyLbl = copies == 1 ? (p.label + " Copy") : (p.label + " Copy " + c);
                        after.add(p.duplicate(copyLbl));
                    }
                }
            }
        } else {
            List<PageModel> clones = new ArrayList<>();
            for (PageModel p : pages) {
                after.add(p.deepCopyWithSameId());
                if (selectedIds.contains(p.uniqueId)) {
                    for (int c = 1; c <= copies; c++) {
                        String copyLbl = copies == 1 ? (p.label + " Copy") : (p.label + " Copy " + c);
                        clones.add(p.duplicate(copyLbl));
                    }
                }
            }
            int insertIdx = insertMode == 1
                    ? after.size()
                    : Math.max(0, Math.min(after.size(), customOneBasedPos - 1));
            after.addAll(insertIdx, clones);
        }

        String desc = "Duplicate " + selectedIds.size() + " page(s) x" + copies;
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand(desc, before, after), pages);
        hasUnsavedChanges = true;
        return true;
    }

    public boolean rotateSelected(int degreesCw) {
        if (selectedIds.isEmpty()) return false;
        List<PageModel> before = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> after = UndoRedoManager.SnapshotCommand.cloneList(pages);
        for (PageModel p : after) {
            if (selectedIds.contains(p.uniqueId)) {
                p.rotationOffset = ((p.rotationOffset + degreesCw) % 360 + 360) % 360;
            }
        }
        String desc = "Rotate " + selectedIds.size() + " page(s) " + degreesCw + "°";
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand(desc, before, after), pages);
        hasUnsavedChanges = true;
        return true;
    }

    public void commitReorder(List<PageModel> beforeSnapshot, List<PageModel> currentOrder) {
        if (beforeSnapshot == null || currentOrder == null) return;
        boolean changed = beforeSnapshot.size() != currentOrder.size();
        if (!changed) {
            for (int i = 0; i < beforeSnapshot.size(); i++) {
                if (!beforeSnapshot.get(i).uniqueId.equals(currentOrder.get(i).uniqueId)) {
                    changed = true;
                    break;
                }
            }
        }
        if (!changed) return;
        List<PageModel> after = UndoRedoManager.SnapshotCommand.cloneList(currentOrder);
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand("Reorder pages", beforeSnapshot, after), pages);
        hasUnsavedChanges = true;
    }

    public boolean moveSelectedToPosition(int targetOneBasedPos) {
        if (selectedIds.isEmpty()) return false;
        List<PageModel> before = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> moving = new ArrayList<>();
        List<PageModel> staying = new ArrayList<>();
        for (PageModel p : before) {
            if (selectedIds.contains(p.uniqueId)) moving.add(p);
            else staying.add(p);
        }
        int idx = Math.max(0, Math.min(staying.size(), targetOneBasedPos - 1));
        staying.addAll(idx, moving);
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand("Move " + moving.size() + " page(s)", before, staying), pages);
        hasUnsavedChanges = true;
        return true;
    }

    public void insertBlankPage(float widthPt, float heightPt, int insertOneBasedPos) {
        List<PageModel> before = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> after = UndoRedoManager.SnapshotCommand.cloneList(pages);
        int idx = Math.max(0, Math.min(after.size(), insertOneBasedPos - 1));
        after.add(idx, PageModel.createBlank(widthPt, heightPt));
        undoRedoManager.executeCommand(new UndoRedoManager.SnapshotCommand("Insert blank page", before, after), pages);
        hasUnsavedChanges = true;
    }

    public String undo() {
        String desc = undoRedoManager.undo(pages);
        if (desc != null) {
            cleanStaleSelections();
            hasUnsavedChanges = undoRedoManager.canUndo();
        }
        return desc;
    }

    public String redo() {
        String desc = undoRedoManager.redo(pages);
        if (desc != null) {
            cleanStaleSelections();
            hasUnsavedChanges = true;
        }
        return desc;
    }

    private void cleanStaleSelections() {
        Set<String> valid = new LinkedHashSet<>();
        for (PageModel p : pages) valid.add(p.uniqueId);
        selectedIds.retainAll(valid);
    }

    public void swapPagesInMemory(int from, int to) {
        if (from < 0 || to < 0 || from >= pages.size() || to >= pages.size()) return;
        Collections.swap(pages, from, to);
    }

    public void markSaved() {
        this.hasUnsavedChanges = false;
    }
}
