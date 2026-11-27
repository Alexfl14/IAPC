package com.example.demo.rag.config.service;

import com.example.demo.rag.config.exception.InvalidFilterException;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.filter.Filter;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Story 3, Task 1: validated metadata filters. */
class SearchFilterTest {

    @Test
    void noFilterMeansNullAndTheStandardFlow() {
        assertNull(SearchFilter.parse(null, null));
        assertNull(SearchFilter.parse(List.of(), "and"));
        assertNull(SearchFilter.parse(List.of(" "), null));
        assertNull(SearchFilter.toExpression(null));
    }

    @Test
    void singleFilterBecomesAnExpression() {
        Filter.Expression e = SearchFilter.toExpression(SearchFilter.parse(List.of("doc_id:eq:alpha"), null));

        assertNotNull(e);
        assertEquals(Filter.ExpressionType.EQ, e.type());
    }

    @Test
    void multipleFiltersCombineWithAndOr() {
        List<String> filters = List.of("source:eq:a.pdf", "page:lte:5");

        assertEquals(Filter.ExpressionType.AND,
                SearchFilter.toExpression(SearchFilter.parse(filters, "and")).type());
        assertEquals(Filter.ExpressionType.AND,
                SearchFilter.toExpression(SearchFilter.parse(filters, null)).type(), "and is the default");
        assertEquals(Filter.ExpressionType.OR,
                SearchFilter.toExpression(SearchFilter.parse(filters, "OR")).type());
    }

    @Test
    void inOperatorTakesCommaSeparatedValues() {
        SearchFilter.Parsed parsed = SearchFilter.parse(List.of("page:in:1,2,3"), null);

        assertEquals(List.of(1, 2, 3), parsed.conditions().get(0).values());
        assertEquals(Filter.ExpressionType.IN, SearchFilter.toExpression(parsed).type());
    }

    @Test
    void valueWithColonsIsKeptWhole() {
        SearchFilter.Parsed parsed = SearchFilter.parse(List.of("source_url:eq:https://example.org/a"), null);

        assertEquals("https://example.org/a", parsed.conditions().get(0).values().get(0));
    }

    @Test
    void unknownFieldIsRejected() {
        InvalidFilterException e = assertThrows(InvalidFilterException.class,
                () -> SearchFilter.parse(List.of("password:eq:x"), null));
        assertTrue(e.getMessage().contains("password"));
        assertTrue(SearchFilter.validFields().containsKey("doc_id"));
    }

    @Test
    void operatorNotAllowedForTheFieldTypeIsRejected() {
        assertThrows(InvalidFilterException.class, () -> SearchFilter.parse(List.of("doc_id:gt:abc"), null));
        assertThrows(InvalidFilterException.class, () -> SearchFilter.parse(List.of("page:like:1"), null));
    }

    @Test
    void badValuesAndMalformedFiltersAreRejected() {
        assertThrows(InvalidFilterException.class, () -> SearchFilter.parse(List.of("page:eq:abc"), null));
        assertThrows(InvalidFilterException.class, () -> SearchFilter.parse(List.of("page:eq"), null));
        assertThrows(InvalidFilterException.class, () -> SearchFilter.parse(List.of("doc_id:eq:a"), "xor"));
    }

    @Test
    void rawFilterExpressionStringsAreNotAccepted() {
        // The old style (a raw expression handed to the vector store) is just a malformed filter here.
        assertThrows(InvalidFilterException.class,
                () -> SearchFilter.parse(List.of("page > 3 || source == 'x'"), null));
        assertThrows(InvalidFilterException.class,
                () -> SearchFilter.parse(List.of("page:eq:1 OR doc_id == 'x'"), null));
    }
}
