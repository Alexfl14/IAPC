package com.example.demo.rag.config.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlExtractorTest {

    @Test
    void removesBoilerplateEvenWithoutAMainElement() {
        String html = """
                <html><head><title>T</title><script>var tracking = 1;</script></head><body>
                  <div class="site-header"><ul class="navbar"><li>Home</li><li>Pricing</li></ul></div>
                  <div id="cookie-consent">This site uses cookies. Accept all.</div>
                  <div class="content">
                    <h1>Real title</h1>
                    <p>This paragraph is the actual content of the page.</p>
                    <ul><li>First real point</li><li>Second real point</li></ul>
                  </div>
                  <div class="sidebar"><p>Related links you do not need</p></div>
                  <footer><p>Terms of service and imprint</p></footer>
                </body></html>
                """;

        String text = HtmlExtractor.extract(html, "https://example.org/").text();

        assertTrue(text.contains("Real title"));
        assertTrue(text.contains("This paragraph is the actual content"));
        assertTrue(text.contains("First real point"));
        assertFalse(text.contains("Home"));
        assertFalse(text.contains("Pricing"));
        assertFalse(text.contains("cookies"));
        assertFalse(text.contains("Related links"));
        assertFalse(text.contains("Terms of service"));
        assertFalse(text.contains("tracking"));
    }
}
