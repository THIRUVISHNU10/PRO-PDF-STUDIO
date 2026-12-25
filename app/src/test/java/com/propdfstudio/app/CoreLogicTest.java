package com.propdfstudio.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.propdfstudio.app.conversion.CsvParser;
import com.propdfstudio.app.conversion.RtfParser;
import com.propdfstudio.app.models.PageModel;
import com.propdfstudio.app.pdf.UndoRedoManager;
import com.propdfstudio.app.utils.FormatUtils;
import com.propdfstudio.app.utils.PageRangeParser;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class CoreLogicTest {

    @Test
    public void testPageRangeParserValidAndInvalid() {
        PageRangeParser.ParseResult ok = PageRangeParser.parseRanges("1-5, 6-10, 12", 20);
        assertTrue(ok.isValid());
        assertEquals(3, ok.ranges.size());
        assertEquals("1-5", ok.ranges.get(0).toString());
        assertEquals("12", ok.ranges.get(2).toString());
        assertEquals(11, PageRangeParser.expandToZeroBasedIndices(ok.ranges).size());

        assertFalse(PageRangeParser.parseRanges("5-2", 10).isValid());
        assertFalse(PageRangeParser.parseRanges("1-25", 20).isValid());
        assertFalse(PageRangeParser.parseRanges("0", 10).isValid());
        assertFalse(PageRangeParser.parseRanges("", 10).isValid());
    }

    @Test
    public void testUndoRedoAllOperations() {
        List<PageModel> pages = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            pages.add(new PageModel("/fake/doc.pdf", i, 0, "Page " + (i + 1), false));
        }
        UndoRedoManager mgr = new UndoRedoManager();
        assertFalse(mgr.canUndo());
        assertFalse(mgr.canRedo());

        // 1. Duplicate page 2 right after page 2
        List<PageModel> b1 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> a1 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        a1.add(2, a1.get(1).duplicate("Page 2 Copy"));
        mgr.executeCommand(new UndoRedoManager.SnapshotCommand("Duplicate page 2", b1, a1), pages);
        assertEquals(5, pages.size());
        assertTrue(pages.get(2).isCopy);
        assertEquals(1, pages.get(2).sourcePageIndex);

        // 2. Delete page 4 (index 3)
        List<PageModel> b2 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> a2 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        a2.remove(3);
        mgr.executeCommand(new UndoRedoManager.SnapshotCommand("Delete page 4", b2, a2), pages);
        assertEquals(4, pages.size());

        // 3. Rotate page 1 by 90 deg
        List<PageModel> b3 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> a3 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        a3.get(0).rotationOffset = 90;
        mgr.executeCommand(new UndoRedoManager.SnapshotCommand("Rotate page 1", b3, a3), pages);
        assertEquals(90, pages.get(0).rotationOffset);

        // 4. Reorder page 1 to end
        List<PageModel> b4 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        List<PageModel> a4 = UndoRedoManager.SnapshotCommand.cloneList(pages);
        PageModel moved = a4.remove(0);
        a4.add(moved);
        mgr.executeCommand(new UndoRedoManager.SnapshotCommand("Reorder pages", b4, a4), pages);
        assertEquals(90, pages.get(3).rotationOffset);

        // Undo all 4 steps
        assertNotNull(mgr.undo(pages)); // undo reorder
        assertEquals(90, pages.get(0).rotationOffset);
        assertNotNull(mgr.undo(pages)); // undo rotate
        assertEquals(0, pages.get(0).rotationOffset);
        assertNotNull(mgr.undo(pages)); // undo delete
        assertEquals(5, pages.size());
        assertNotNull(mgr.undo(pages)); // undo duplicate
        assertEquals(4, pages.size());
        assertFalse(mgr.canUndo());
        assertTrue(mgr.canRedo());

        // Redo 2 steps
        assertNotNull(mgr.redo(pages)); // redo duplicate
        assertEquals(5, pages.size());
        assertNotNull(mgr.redo(pages)); // redo delete
        assertEquals(4, pages.size());
    }

    @Test
    public void testCsvParserQuotedFields() {
        String csv = "Name,Role,Note\n\"Alice, M.\",Engineer,\"Said \"\"Hi\"\"\"\nBob,PM,Active\n";
        List<List<String>> rows = CsvParser.parse(csv);
        assertEquals(3, rows.size());
        assertEquals("Alice, M.", rows.get(1).get(0));
        assertEquals("Said \"Hi\"", rows.get(1).get(2));
        assertEquals("Bob", rows.get(2).get(0));
    }

    @Test
    public void testRtfParserBasicFormatting() {
        String rtf = "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}}\\b Hello\\b0  world\\par Second line}";
        List<RtfParser.RtfParagraph> paras = RtfParser.parse(rtf);
        assertEquals(2, paras.size());
        assertTrue(paras.get(0).runs.get(0).bold);
        assertEquals("Hello", paras.get(0).runs.get(0).text);
        assertEquals("Second line", paras.get(1).runs.get(0).text);
    }

    @Test
    public void testFormatUtils() {
        assertEquals("1-3, 5, 7-8", FormatUtils.formatSelectedPages(Arrays.asList(1, 2, 3, 5, 7, 8)));
        assertEquals(40.0, FormatUtils.calculateReductionPercent(1000, 600), 0.01);
        assertEquals(0.0, FormatUtils.calculateReductionPercent(1000, 1200), 0.01);
        assertEquals("1 page", FormatUtils.formatPageCount(1));
        assertEquals("5 pages", FormatUtils.formatPageCount(5));
        assertEquals("report", FormatUtils.stripExtension("report.pdf"));
        assertEquals("None", FormatUtils.formatSelectedPages(Collections.emptyList()));
    }
}
