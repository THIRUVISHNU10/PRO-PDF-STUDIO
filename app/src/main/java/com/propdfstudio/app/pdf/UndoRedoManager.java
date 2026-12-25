package com.propdfstudio.app.pdf;

import com.propdfstudio.app.models.PageModel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Command-based multi-step Undo/Redo history manager.
 * Memory-efficient for large PDFs because commands store lightweight PageModel snapshots,
 * never duplicating the source PDF bytes on disk.
 */
public class UndoRedoManager {
    private static final int MAX_HISTORY_DEPTH = 60;

    private final Deque<EditCommand> undoStack = new ArrayDeque<>();
    private final Deque<EditCommand> redoStack = new ArrayDeque<>();

    public void executeCommand(EditCommand command, List<PageModel> pages) {
        command.execute(pages);
        undoStack.push(command);
        while (undoStack.size() > MAX_HISTORY_DEPTH) {
            undoStack.removeLast();
        }
        redoStack.clear();
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public String undo(List<PageModel> pages) {
        if (undoStack.isEmpty()) return null;
        EditCommand cmd = undoStack.pop();
        cmd.undo(pages);
        redoStack.push(cmd);
        return cmd.getDescription();
    }

    public String redo(List<PageModel> pages) {
        if (redoStack.isEmpty()) return null;
        EditCommand cmd = redoStack.pop();
        cmd.execute(pages);
        undoStack.push(cmd);
        return cmd.getDescription();
    }

    public void clear() {
        undoStack.clear();
        redoStack.clear();
    }

    public int getUndoCount() {
        return undoStack.size();
    }

    public int getRedoCount() {
        return redoStack.size();
    }

    public String peekUndoDescription() {
        return undoStack.isEmpty() ? null : undoStack.peek().getDescription();
    }

    public String peekRedoDescription() {
        return redoStack.isEmpty() ? null : redoStack.peek().getDescription();
    }

    /**
     * Snapshot-based EditCommand that guarantees exact order, rotation, crop, and labels
     * across delete, duplicate, reorder, rotate, insert, and crop operations.
     */
    public static class SnapshotCommand implements EditCommand {
        private final String description;
        private final List<PageModel> before;
        private final List<PageModel> after;

        public SnapshotCommand(String description, List<PageModel> before, List<PageModel> after) {
            this.description = description;
            this.before = cloneList(before);
            this.after = cloneList(after);
        }

        @Override
        public String getDescription() {
            return description;
        }

        @Override
        public void execute(List<PageModel> pages) {
            pages.clear();
            pages.addAll(cloneList(after));
        }

        @Override
        public void undo(List<PageModel> pages) {
            pages.clear();
            pages.addAll(cloneList(before));
        }

        public static List<PageModel> cloneList(List<PageModel> source) {
            List<PageModel> copy = new ArrayList<>(source.size());
            for (PageModel p : source) {
                copy.add(p.deepCopyWithSameId());
            }
            return copy;
        }
    }
}
