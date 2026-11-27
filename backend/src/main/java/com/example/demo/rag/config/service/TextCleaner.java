package com.example.demo.rag.config.service;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Repairs the usual PDF extraction damage before the text is chunked and embedded:
 * ligatures (fi, fl), non-breaking spaces, soft hyphens, control characters,
 * words hyphenated across line breaks and decimals split by a space ("38. 6" -> "38.6").
 *
 * Known trade-off: a sentence that ends in a number and the next one starting with a 1-2 digit number
 * ("see Table 3. 5 models ...") would also be joined. Rare, and better than broken figures.
 */
final class TextCleaner {
    private TextCleaner() {}

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]|\\u00AD|\\u200B|\\uFEFF");
    private static final Pattern HYPHEN_BREAK = Pattern.compile("(\\p{L})-[ \\t]*\\n[ \\t]*(\\p{Ll})");
    private static final Pattern SPLIT_DECIMAL = Pattern.compile("(?<!\\d)(\\d{1,3})\\.[ \\t](\\d{1,2})(?=[\\s,;:)%]|$)");
    private static final Pattern SPACES = Pattern.compile("[ \\t]{2,}");

    static String clean(String text) {
        if (text == null) {
            return "";
        }
        String t = Normalizer.normalize(text, Normalizer.Form.NFKC); // ligatures, NBSP, full-width forms
        t = CONTROL.matcher(t).replaceAll("");
        t = HYPHEN_BREAK.matcher(t).replaceAll("$1$2");
        t = SPLIT_DECIMAL.matcher(t).replaceAll("$1.$2");
        t = SPACES.matcher(t).replaceAll(" ");
        return t.strip();
    }
}
