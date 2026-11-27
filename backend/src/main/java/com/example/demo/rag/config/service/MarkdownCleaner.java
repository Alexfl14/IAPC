package com.example.demo.rag.config.service;

import java.util.regex.Pattern;

/** Strips the noise from README/doc markdown: front matter, badges, images, raw HTML/JSX tags, link targets. */
final class MarkdownCleaner {
    private MarkdownCleaner() {}

    private static final Pattern FRONT_MATTER = Pattern.compile("\\A---\\s*\\n.*?\\n---\\s*\\n", Pattern.DOTALL);
    private static final Pattern HTML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
    private static final Pattern REF_DEF = Pattern.compile("(?m)^\\[[^\\]]+\\]:\\s*\\S+.*$");
    private static final Pattern TAG = Pattern.compile("</?[A-Za-z][^>]*>");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

    static String clean(String markdown) {
        if (markdown == null) {
            return "";
        }
        String t = markdown.replace("\r\n", "\n");
        t = FRONT_MATTER.matcher(t).replaceFirst("");
        t = HTML_COMMENT.matcher(t).replaceAll("");
        t = IMAGE.matcher(t).replaceAll("");
        t = LINK.matcher(t).replaceAll("$1");
        t = REF_DEF.matcher(t).replaceAll("");
        t = TAG.matcher(t).replaceAll("");
        t = BLANK_LINES.matcher(t).replaceAll("\n\n");
        return t.strip();
    }
}
