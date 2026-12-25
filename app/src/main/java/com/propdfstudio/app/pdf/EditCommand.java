package com.propdfstudio.app.pdf;

import com.propdfstudio.app.models.PageModel;

import java.util.List;

/**
 * Command interface for the Undo/Redo editing history system.
 * Operations mutate the in-memory session page list and NEVER overwrite the original PDF.
 */
public interface EditCommand {
    String getDescription();

    void execute(List<PageModel> pages);

    void undo(List<PageModel> pages);
}
