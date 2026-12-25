package com.propdfstudio.app.models;

public class PageRange {
    public final int startPage; // 1-based inclusive
    public final int endPage;   // 1-based inclusive

    public PageRange(int startPage, int endPage) {
        this.startPage = startPage;
        this.endPage = endPage;
    }

    public int count() {
        return endPage - startPage + 1;
    }

    @Override
    public String toString() {
        return startPage == endPage ? String.valueOf(startPage) : startPage + "-" + endPage;
    }
}
