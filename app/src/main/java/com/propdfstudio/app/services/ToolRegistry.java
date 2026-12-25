package com.propdfstudio.app.services;

import android.content.Context;
import android.content.Intent;

import com.propdfstudio.app.R;
import com.propdfstudio.app.activities.AnnotateActivity;
import com.propdfstudio.app.activities.CompressPdfActivity;
import com.propdfstudio.app.activities.ConvertToPdfActivity;
import com.propdfstudio.app.activities.CropPdfActivity;
import com.propdfstudio.app.activities.MergePdfActivity;
import com.propdfstudio.app.activities.PageNumbersActivity;
import com.propdfstudio.app.activities.PdfEditorActivity;
import com.propdfstudio.app.activities.PdfToImagesActivity;
import com.propdfstudio.app.activities.ProtectPdfActivity;
import com.propdfstudio.app.activities.SignatureActivity;
import com.propdfstudio.app.activities.SplitPdfActivity;
import com.propdfstudio.app.activities.WatermarkActivity;
import com.propdfstudio.app.models.ToolItem;
import com.propdfstudio.app.scanner.activities.ScannerDashboardActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ToolRegistry {
    public static final String CAT_ORGANIZE = "Organize Pages";
    public static final String CAT_CONVERT = "Convert & Optimize";
    public static final String CAT_SIGN_SECURE = "Sign & Security";
    public static final String CAT_ENHANCE = "Annotate & Enhance";

    private ToolRegistry() {
    }

    public static List<ToolItem> getMainTools() {
        return Arrays.asList(
                new ToolItem(ToolItem.ToolId.SCAN_TO_PDF, R.string.tool_scan, R.string.tool_scan_desc,
                        R.drawable.ic_tool_scan, R.color.tint_blue_bg, R.color.tint_blue_fg, CAT_CONVERT),
                new ToolItem(ToolItem.ToolId.MERGE, R.string.tool_merge, R.string.tool_merge_desc,
                        R.drawable.ic_tool_merge, R.color.tint_blue_bg, R.color.tint_blue_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.SPLIT, R.string.tool_split, R.string.tool_split_desc,
                        R.drawable.ic_tool_split, R.color.tint_indigo_bg, R.color.tint_indigo_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.DELETE_PAGES, R.string.tool_delete, R.string.tool_delete_desc,
                        R.drawable.ic_tool_delete, R.color.tint_rose_bg, R.color.tint_rose_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.DUPLICATE_PAGES, R.string.tool_duplicate, R.string.tool_duplicate_desc,
                        R.drawable.ic_tool_duplicate, R.color.tint_blue_bg, R.color.tint_blue_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.REORDER_PAGES, R.string.tool_reorder, R.string.tool_reorder_desc,
                        R.drawable.ic_tool_reorder, R.color.tint_teal_bg, R.color.tint_teal_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.ROTATE_PAGES, R.string.tool_rotate, R.string.tool_rotate_desc,
                        R.drawable.ic_tool_rotate, R.color.tint_amber_bg, R.color.tint_amber_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.COMPRESS, R.string.tool_compress, R.string.tool_compress_desc,
                        R.drawable.ic_tool_compress, R.color.tint_green_bg, R.color.tint_green_fg, CAT_CONVERT),
                new ToolItem(ToolItem.ToolId.CONVERT_TO_PDF, R.string.tool_convert, R.string.tool_convert_desc,
                        R.drawable.ic_tool_convert, R.color.tint_indigo_bg, R.color.tint_indigo_fg, CAT_CONVERT),
                new ToolItem(ToolItem.ToolId.EXTRACT_PAGES, R.string.tool_extract, R.string.tool_extract_desc,
                        R.drawable.ic_tool_extract, R.color.tint_teal_bg, R.color.tint_teal_fg, CAT_ORGANIZE),
                new ToolItem(ToolItem.ToolId.PDF_TO_IMAGES, R.string.tool_pdf_to_images, R.string.tool_pdf_to_images_desc,
                        R.drawable.ic_tool_image, R.color.tint_purple_bg, R.color.tint_purple_fg, CAT_CONVERT),
                new ToolItem(ToolItem.ToolId.WATERMARK, R.string.tool_watermark, R.string.tool_watermark_desc,
                        R.drawable.ic_tool_watermark, R.color.tint_blue_bg, R.color.tint_blue_fg, CAT_ENHANCE),
                new ToolItem(ToolItem.ToolId.PAGE_NUMBERS, R.string.tool_page_numbers, R.string.tool_page_numbers_desc,
                        R.drawable.ic_tool_numbers, R.color.tint_slate_bg, R.color.tint_slate_fg, CAT_ENHANCE),
                new ToolItem(ToolItem.ToolId.PROTECT, R.string.tool_protect, R.string.tool_protect_desc,
                        R.drawable.ic_tool_protect, R.color.tint_green_bg, R.color.tint_green_fg, CAT_SIGN_SECURE),
                new ToolItem(ToolItem.ToolId.SIGNATURE, R.string.tool_signature, R.string.tool_signature_desc,
                        R.drawable.ic_tool_signature, R.color.tint_purple_bg, R.color.tint_purple_fg, CAT_SIGN_SECURE),
                new ToolItem(ToolItem.ToolId.ANNOTATE, R.string.tool_annotate, R.string.tool_annotate_desc,
                        R.drawable.ic_tool_annotate, R.color.tint_amber_bg, R.color.tint_amber_fg, CAT_ENHANCE)
        );
    }

    public static List<ToolItem> getAllTools() {
        List<ToolItem> list = new ArrayList<>(getMainTools());
        list.add(new ToolItem(ToolItem.ToolId.CROP, R.string.tool_crop, R.string.tool_crop_desc,
                R.drawable.ic_tool_crop, R.color.tint_slate_bg, R.color.tint_slate_fg, CAT_ENHANCE));
        list.add(new ToolItem(ToolItem.ToolId.INSERT_BLANK, R.string.tool_insert_blank, R.string.tool_insert_blank_desc,
                R.drawable.ic_tool_insert, R.color.tint_blue_bg, R.color.tint_blue_fg, CAT_ORGANIZE));
        list.add(new ToolItem(ToolItem.ToolId.IMAGE_TO_PDF, R.string.tool_image_to_pdf, R.string.tool_image_to_pdf_desc,
                R.drawable.ic_tool_image, R.color.tint_green_bg, R.color.tint_green_fg, CAT_CONVERT));
        list.add(new ToolItem(ToolItem.ToolId.UNLOCK, R.string.tool_unlock, R.string.tool_unlock_desc,
                R.drawable.ic_tool_unlock, R.color.tint_rose_bg, R.color.tint_rose_fg, CAT_SIGN_SECURE));
        return list;
    }

    public static void launchTool(Context context, ToolItem.ToolId id) {
        Intent intent;
        switch (id) {
            case SCAN_TO_PDF:
                intent = new Intent(context, ScannerDashboardActivity.class);
                break;
            case MERGE:
                intent = new Intent(context, MergePdfActivity.class);
                break;
            case SPLIT:
                intent = new Intent(context, SplitPdfActivity.class);
                intent.putExtra(SplitPdfActivity.EXTRA_MODE, SplitPdfActivity.MODE_RANGES);
                break;
            case EXTRACT_PAGES:
                intent = new Intent(context, SplitPdfActivity.class);
                intent.putExtra(SplitPdfActivity.EXTRA_MODE, SplitPdfActivity.MODE_EXTRACT);
                break;
            case DELETE_PAGES:
                intent = new Intent(context, PdfEditorActivity.class);
                intent.putExtra(PdfEditorActivity.EXTRA_INITIAL_MODE, "DELETE");
                break;
            case DUPLICATE_PAGES:
                intent = new Intent(context, PdfEditorActivity.class);
                intent.putExtra(PdfEditorActivity.EXTRA_INITIAL_MODE, "DUPLICATE");
                break;
            case REORDER_PAGES:
                intent = new Intent(context, PdfEditorActivity.class);
                intent.putExtra(PdfEditorActivity.EXTRA_INITIAL_MODE, "REORDER");
                break;
            case ROTATE_PAGES:
                intent = new Intent(context, PdfEditorActivity.class);
                intent.putExtra(PdfEditorActivity.EXTRA_INITIAL_MODE, "ROTATE");
                break;
            case INSERT_BLANK:
                intent = new Intent(context, PdfEditorActivity.class);
                intent.putExtra(PdfEditorActivity.EXTRA_INITIAL_MODE, "INSERT");
                break;
            case COMPRESS:
                intent = new Intent(context, CompressPdfActivity.class);
                break;
            case CONVERT_TO_PDF:
                intent = new Intent(context, ConvertToPdfActivity.class);
                break;
            case IMAGE_TO_PDF:
                intent = new Intent(context, ConvertToPdfActivity.class);
                intent.putExtra(ConvertToPdfActivity.EXTRA_IMAGES_ONLY, true);
                break;
            case PDF_TO_IMAGES:
                intent = new Intent(context, PdfToImagesActivity.class);
                break;
            case WATERMARK:
                intent = new Intent(context, WatermarkActivity.class);
                break;
            case PAGE_NUMBERS:
                intent = new Intent(context, PageNumbersActivity.class);
                break;
            case PROTECT:
                intent = new Intent(context, ProtectPdfActivity.class);
                intent.putExtra(ProtectPdfActivity.EXTRA_UNLOCK_MODE, false);
                break;
            case UNLOCK:
                intent = new Intent(context, ProtectPdfActivity.class);
                intent.putExtra(ProtectPdfActivity.EXTRA_UNLOCK_MODE, true);
                break;
            case SIGNATURE:
                intent = new Intent(context, SignatureActivity.class);
                break;
            case ANNOTATE:
                intent = new Intent(context, AnnotateActivity.class);
                break;
            case CROP:
                intent = new Intent(context, CropPdfActivity.class);
                break;
            default:
                return;
        }
        context.startActivity(intent);
    }
}
