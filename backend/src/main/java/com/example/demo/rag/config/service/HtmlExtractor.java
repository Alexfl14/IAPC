package com.example.demo.rag.config.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns an HTML page into plain text without the page furniture: navigation, headers, footers,
 * sidebars, cookie banners, scripts, forms and similar. Only the readable content blocks are kept.
 */
final class HtmlExtractor {
    private HtmlExtractor() {}

    record Extracted(String title, String text) {}

    private static final String JUNK_TAGS = "nav, header, footer, aside, script, style, noscript, form, iframe, "
            + "svg, canvas, button, dialog, select, template, "
            + "[role=navigation], [role=banner], [role=contentinfo], [role=dialog], [role=search], "
            + "[aria-hidden=true], [hidden]";

    /** class / id fragments that mark cookie banners, menus, sidebars, adverts, share bars ... */
    private static final Pattern JUNK_NAMES = Pattern.compile(
            "(?i)cookie|consent|gdpr|banner|newsletter|subscribe|popup|modal|sidebar|breadcrumb|navbar|"
                    + "(^|[-_ ])nav([-_ ]|$)|(^|[-_ ])menu|footer|advert|social|share|toc-")
            ;

    private static final String BLOCKS = "h1, h2, h3, h4, h5, h6, p, li, pre, blockquote, td, th, dt, dd";

    static Extracted extract(String html, String baseUrl) {
        Document doc = Jsoup.parse(html, baseUrl);
        String title = doc.title() == null ? "" : doc.title().trim();

        doc.select(JUNK_TAGS).remove();

        List<Element> junk = new ArrayList<>();
        for (Element e : doc.getAllElements()) {
            String tag = e.normalName();
            if (tag.equals("html") || tag.equals("body") || tag.equals("main") || tag.equals("article")) {
                continue;
            }
            if (JUNK_NAMES.matcher(e.className()).find() || JUNK_NAMES.matcher(e.id()).find()) {
                junk.add(e);
            }
        }
        junk.forEach(Element::remove);

        Element root = doc.selectFirst("main");
        if (root == null) root = doc.selectFirst("article");
        if (root == null) root = doc.selectFirst("[role=main]");
        if (root == null) root = doc.body();
        if (root == null) {
            return new Extracted(title, "");
        }

        StringBuilder text = new StringBuilder();
        for (Element block : root.select(BLOCKS)) {
            if (!block.children().select(BLOCKS).isEmpty()) {
                continue; // container block: its children are visited on their own
            }
            String t = block.normalName().equals("pre") ? block.wholeText() : block.text();
            t = t.strip();
            if (!t.isEmpty()) {
                text.append(t).append("\n");
            }
        }
        if (text.length() == 0) {
            text.append(root.text());
        }
        return new Extracted(title, text.toString().strip());
    }
}
