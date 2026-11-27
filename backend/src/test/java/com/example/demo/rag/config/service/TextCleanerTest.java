package com.example.demo.rag.config.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextCleanerTest {

    @Test
    void repairsSplitDecimalsLigaturesAndHyphenation() {
        assertEquals("scores reach 40.7 and 38.6, exceeding 35.9",
                TextCleaner.clean("scores reach 40.7 and 38. 6, exceeding 35.9"));
        assertEquals("the field of study", TextCleaner.clean("the ﬁeld of study"));
        assertEquals("recovered decisions", TextCleaner.clean("recov-\nered decisions"));
        assertEquals("a b", TextCleaner.clean("a   b"));
    }

    @Test
    void leavesNormalSentencesAlone() {
        String s = "It improved in 2020. Later work (Table 3) confirmed it.";
        assertEquals(s, TextCleaner.clean(s));
        assertEquals("", TextCleaner.clean(null));
    }
}
