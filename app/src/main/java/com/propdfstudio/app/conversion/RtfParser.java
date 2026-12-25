package com.propdfstudio.app.conversion;

import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Pure-Java offline RTF parser extracting paragraphs with basic bold, italic, and font-size styling
 * (since javax.swing.text.rtf is unavailable on Android).
 */
public final class RtfParser {
    public static class StyledRun {
        public final String text;
        public final boolean bold;
        public final boolean italic;
        public final float fontSizePt;

        public StyledRun(String text, boolean bold, boolean italic, float fontSizePt) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.fontSizePt = fontSizePt;
        }
    }

    public static class RtfParagraph {
        public final List<StyledRun> runs = new ArrayList<>();
    }

    private static class State {
        boolean bold;
        boolean italic;
        float fontSizePt = 11f;
        int skipDepth = -1;
        int ucSkip = 1;

        State copy() {
            State s = new State();
            s.bold = this.bold;
            s.italic = this.italic;
            s.fontSizePt = this.fontSizePt;
            s.skipDepth = this.skipDepth;
            s.ucSkip = this.ucSkip;
            return s;
        }
    }

    private RtfParser() {
    }

    public static List<RtfParagraph> parse(String rtf) {
        List<RtfParagraph> paragraphs = new ArrayList<>();
        if (rtf == null || rtf.isEmpty()) return paragraphs;

        Charset cp1252;
        try {
            cp1252 = Charset.forName("windows-1252");
        } catch (Exception e) {
            cp1252 = Charset.forName("ISO-8859-1");
        }

        Deque<State> stack = new ArrayDeque<>();
        State cur = new State();
        int depth = 0;
        int skipUnicodeFallback = 0;

        RtfParagraph currentPara = new RtfParagraph();
        StringBuilder runBuf = new StringBuilder();

        int len = rtf.length();
        int i = 0;
        while (i < len) {
            char c = rtf.charAt(i);
            if (c == '{') {
                flushRun(currentPara, runBuf, cur);
                stack.push(cur.copy());
                depth++;
                i++;
                // Check for ignorable destination \*
                if (i + 1 < len && rtf.charAt(i) == '\\' && rtf.charAt(i + 1) == '*') {
                    cur.skipDepth = depth;
                    i += 2;
                }
            } else if (c == '}') {
                flushRun(currentPara, runBuf, cur);
                if (!stack.isEmpty()) {
                    cur = stack.pop();
                    depth--;
                }
                i++;
            } else if (c == '\\') {
                i++;
                if (i >= len) break;
                char next = rtf.charAt(i);
                if (next == '\\' || next == '{' || next == '}') {
                    if (cur.skipDepth < 0) {
                        if (skipUnicodeFallback > 0) skipUnicodeFallback--;
                        else runBuf.append(next);
                    }
                    i++;
                } else if (next == '\'') {
                    if (i + 2 < len) {
                        String hex = rtf.substring(i + 1, i + 3);
                        try {
                            byte b = (byte) Integer.parseInt(hex, 16);
                            if (cur.skipDepth < 0) {
                                if (skipUnicodeFallback > 0) skipUnicodeFallback--;
                                else runBuf.append(new String(new byte[]{b}, cp1252));
                            }
                        } catch (NumberFormatException ignored) {
                        }
                        i += 3;
                    } else {
                        i++;
                    }
                } else if (next == '~') {
                    if (cur.skipDepth < 0) runBuf.append(' ');
                    i++;
                } else if (next == '-' || next == '_') {
                    if (cur.skipDepth < 0 && next == '_') runBuf.append('-');
                    i++;
                } else if (next == '\r' || next == '\n') {
                    if (cur.skipDepth < 0) {
                        flushRun(currentPara, runBuf, cur);
                        paragraphs.add(copyPara(currentPara));
                        currentPara.runs.clear();
                    }
                    i++;
                } else if (Character.isLetter(next)) {
                    int wStart = i;
                    while (i < len && Character.isLetter(rtf.charAt(i))) i++;
                    String word = rtf.substring(wStart, i);

                    boolean hasParam = false;
                    int sign = 1;
                    int paramVal = 0;
                    if (i < len && rtf.charAt(i) == '-') {
                        sign = -1;
                        i++;
                    }
                    int pStart = i;
                    while (i < len && Character.isDigit(rtf.charAt(i))) i++;
                    if (i > pStart) {
                        hasParam = true;
                        try {
                            paramVal = sign * Integer.parseInt(rtf.substring(pStart, i));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    // Optional single space delimiter after control word
                    if (i < len && rtf.charAt(i) == ' ') i++;

                    if (isIgnoredDestination(word) && cur.skipDepth < 0) {
                        cur.skipDepth = depth;
                    } else if (cur.skipDepth < 0) {
                        switch (word) {
                            case "par":
                            case "line":
                                flushRun(currentPara, runBuf, cur);
                                paragraphs.add(copyPara(currentPara));
                                currentPara.runs.clear();
                                break;
                            case "tab":
                                runBuf.append("    ");
                                break;
                            case "b":
                                flushRun(currentPara, runBuf, cur);
                                cur.bold = !hasParam || paramVal != 0;
                                break;
                            case "i":
                                flushRun(currentPara, runBuf, cur);
                                cur.italic = !hasParam || paramVal != 0;
                                break;
                            case "plain":
                            case "pard":
                                flushRun(currentPara, runBuf, cur);
                                cur.bold = false;
                                cur.italic = false;
                                if ("plain".equals(word)) cur.fontSizePt = 11f;
                                break;
                            case "fs":
                                if (hasParam && paramVal > 4 && paramVal < 160) {
                                    flushRun(currentPara, runBuf, cur);
                                    cur.fontSizePt = paramVal / 2f;
                                }
                                break;
                            case "uc":
                                if (hasParam && paramVal >= 0) cur.ucSkip = paramVal;
                                break;
                            case "u":
                                if (hasParam) {
                                    int code = paramVal < 0 ? paramVal + 65536 : paramVal;
                                    runBuf.append((char) code);
                                    skipUnicodeFallback = cur.ucSkip;
                                }
                                break;
                            case "endash":
                                runBuf.append('-');
                                break;
                            case "emdash":
                                runBuf.append("--");
                                break;
                            case "lquote":
                            case "rquote":
                                runBuf.append('\'');
                                break;
                            case "ldblquote":
                            case "rdblquote":
                                runBuf.append('"');
                                break;
                            case "bullet":
                                runBuf.append("* ");
                                break;
                            default:
                                break;
                        }
                    }
                } else {
                    i++;
                }
            } else if (c == '\r' || c == '\n') {
                // Raw newlines in RTF are insignificant whitespace
                i++;
            } else {
                if (cur.skipDepth < 0) {
                    if (skipUnicodeFallback > 0) skipUnicodeFallback--;
                    else runBuf.append(c);
                }
                i++;
            }
        }
        flushRun(currentPara, runBuf, cur);
        if (!currentPara.runs.isEmpty()) {
            paragraphs.add(copyPara(currentPara));
        }
        return paragraphs;
    }

    private static void flushRun(RtfParagraph para, StringBuilder runBuf, State cur) {
        if (runBuf.length() > 0) {
            para.runs.add(new StyledRun(runBuf.toString(), cur.bold, cur.italic, cur.fontSizePt));
            runBuf.setLength(0);
        }
    }

    private static RtfParagraph copyPara(RtfParagraph src) {
        RtfParagraph p = new RtfParagraph();
        p.runs.addAll(src.runs);
        return p;
    }

    private static boolean isIgnoredDestination(String word) {
        switch (word) {
            case "fonttbl":
            case "colortbl":
            case "stylesheet":
            case "info":
            case "pict":
            case "header":
            case "footer":
            case "headerl":
            case "headerr":
            case "footerl":
            case "footerr":
            case "listtable":
            case "listoverridetable":
            case "revtbl":
            case "rsidtbl":
            case "generator":
            case "xmlnstbl":
            case "datastore":
            case "themedata":
            case "colorschememapping":
            case "latentstyles":
                return true;
            default:
                return false;
        }
    }
}
