package com.propdfstudio.app.utils;

import com.propdfstudio.app.models.PageRange;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class PageRangeParser {
    private PageRangeParser() {
    }

    public static class ParseResult {
        public final List<PageRange> ranges;
        public final String errorMessage;

        private ParseResult(List<PageRange> ranges, String errorMessage) {
            this.ranges = ranges;
            this.errorMessage = errorMessage;
        }

        public boolean isValid() {
            return errorMessage == null && ranges != null && !ranges.isEmpty();
        }
    }

    /**
     * Parses expressions such as "1-5, 6-10, 12" into validated 1-based PageRange objects.
     */
    public static ParseResult parseRanges(String input, int totalPages) {
        if (totalPages <= 0) {
            return new ParseResult(null, "Document has no pages.");
        }
        if (input == null || input.trim().isEmpty()) {
            return new ParseResult(null, "Enter at least one page or range (e.g., 1-5, 8).");
        }
        String[] parts = input.split(",");
        List<PageRange> result = new ArrayList<>();
        for (String raw : parts) {
            String token = raw.trim();
            if (token.isEmpty()) continue;
            if (token.contains("-")) {
                String[] bounds = token.split("-");
                if (bounds.length != 2) {
                    return new ParseResult(null, "Invalid range format: \"" + token + "\".");
                }
                try {
                    int start = Integer.parseInt(bounds[0].trim());
                    int end = Integer.parseInt(bounds[1].trim());
                    if (start < 1 || end < 1 || start > totalPages || end > totalPages) {
                        return new ParseResult(null, "Range \"" + token + "\" is out of bounds (1-" + totalPages + ").");
                    }
                    if (start > end) {
                        return new ParseResult(null, "Range start cannot exceed end: \"" + token + "\".");
                    }
                    result.add(new PageRange(start, end));
                } catch (NumberFormatException e) {
                    return new ParseResult(null, "Invalid page number in \"" + token + "\".");
                }
            } else {
                try {
                    int page = Integer.parseInt(token);
                    if (page < 1 || page > totalPages) {
                        return new ParseResult(null, "Page " + page + " is out of bounds (1-" + totalPages + ").");
                    }
                    result.add(new PageRange(page, page));
                } catch (NumberFormatException e) {
                    return new ParseResult(null, "Invalid page number: \"" + token + "\".");
                }
            }
        }
        if (result.isEmpty()) {
            return new ParseResult(null, "Enter at least one page or range.");
        }
        return new ParseResult(result, null);
    }

    /**
     * Expands ranges into unique 0-based page indices preserving order.
     */
    public static List<Integer> expandToZeroBasedIndices(List<PageRange> ranges) {
        Set<Integer> unique = new LinkedHashSet<>();
        for (PageRange r : ranges) {
            for (int p = r.startPage; p <= r.endPage; p++) {
                unique.add(p - 1);
            }
        }
        return new ArrayList<>(unique);
    }
}
