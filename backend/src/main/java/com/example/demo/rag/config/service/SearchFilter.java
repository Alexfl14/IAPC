package com.example.demo.rag.config.service;

import com.example.demo.rag.config.exception.InvalidFilterException;

import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

import java.util.*;

/**
 * Story 3, Task 1: safe metadata filtering.
 *
 * URL parameters are parsed into a validated {@link Parsed} object, and only that object is turned into a
 * vector store filter expression. A raw string from the URL never reaches the vector database: field names and
 * operators come from the whitelist below, values are converted to their declared type.
 *
 * URL syntax:  filter=field:operator:value   (repeat the parameter for several conditions)
 *              logic=and|or                   (how the conditions are combined, default and)
 *              "in" takes comma-separated values, e.g. page:in:1,2,3
 */
public final class SearchFilter {
    private SearchFilter() {}

    public enum Type { STRING, INT }

    public enum Logic { AND, OR }

    /** field -> type. Only these metadata fields can be filtered on. */
    public static final Map<String, Type> FIELDS;
    static {
        Map<String, Type> f = new LinkedHashMap<>();
        f.put("doc_id", Type.STRING);
        f.put("source", Type.STRING);
        f.put("source_url", Type.STRING);
        f.put("checksum", Type.STRING);
        f.put("version", Type.INT);
        f.put("page", Type.INT);
        f.put("chunk_index", Type.INT);
        FIELDS = Collections.unmodifiableMap(f);
    }

    private static final List<String> STRING_OPS = List.of("eq", "ne", "in");
    private static final List<String> INT_OPS = List.of("eq", "ne", "gt", "gte", "lt", "lte", "in");
    private static final int MAX_CONDITIONS = 10;
    private static final int MAX_VALUES = 50;
    private static final int MAX_VALUE_LENGTH = 500;

    public record Condition(String field, String operator, List<Object> values) {}

    public record Parsed(Logic logic, List<Condition> conditions) {}

    /** field -> allowed operators, for the error message and the documentation. */
    public static Map<String, List<String>> validFields() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        FIELDS.forEach((name, type) -> out.put(name, type == Type.INT ? INT_OPS : STRING_OPS));
        return out;
    }

    /** Returns null when no filter was given (the standard, unfiltered flow). Throws InvalidFilterException otherwise. */
    public static Parsed parse(List<String> rawFilters, String rawLogic) {
        if (rawFilters == null || rawFilters.stream().allMatch(s -> s == null || s.isBlank())) {
            return null;
        }
        Logic logic = Logic.AND;
        if (rawLogic != null && !rawLogic.isBlank()) {
            switch (rawLogic.trim().toLowerCase(Locale.ROOT)) {
                case "and" -> logic = Logic.AND;
                case "or" -> logic = Logic.OR;
                default -> throw new InvalidFilterException("Invalid logic '" + rawLogic + "'. Use 'and' or 'or'.");
            }
        }
        List<Condition> conditions = new ArrayList<>();
        for (String raw : rawFilters) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            conditions.add(parseCondition(raw));
        }
        if (conditions.size() > MAX_CONDITIONS) {
            throw new InvalidFilterException("Too many filters (" + conditions.size() + "), the maximum is " + MAX_CONDITIONS + ".");
        }
        return new Parsed(logic, conditions);
    }

    private static Condition parseCondition(String raw) {
        String[] parts = raw.split(":", 3);
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
            throw new InvalidFilterException("Malformed filter '" + raw + "'. Expected field:operator:value.");
        }
        String field = parts[0].trim();
        String op = parts[1].trim().toLowerCase(Locale.ROOT);
        Type type = FIELDS.get(field);
        if (type == null) {
            throw new InvalidFilterException("Unknown filter field '" + field + "'.");
        }
        List<String> allowed = type == Type.INT ? INT_OPS : STRING_OPS;
        if (!allowed.contains(op)) {
            throw new InvalidFilterException("Operator '" + op + "' is not allowed for field '" + field + "'.");
        }
        List<String> rawValues = "in".equals(op) ? Arrays.asList(parts[2].split(",")) : List.of(parts[2]);
        if (rawValues.size() > MAX_VALUES) {
            throw new InvalidFilterException("Too many values for '" + field + "' (maximum " + MAX_VALUES + ").");
        }
        List<Object> values = new ArrayList<>();
        for (String v : rawValues) {
            String value = v.trim();
            if (value.isEmpty() || value.length() > MAX_VALUE_LENGTH) {
                throw new InvalidFilterException("Invalid value for '" + field + "': empty or longer than " + MAX_VALUE_LENGTH + " characters.");
            }
            if (type == Type.INT) {
                try {
                    values.add(Integer.parseInt(value));
                } catch (NumberFormatException e) {
                    throw new InvalidFilterException("Field '" + field + "' needs a whole number, got '" + value + "'.");
                }
            } else {
                values.add(value);
            }
        }
        return new Condition(field, op, values);
    }

    /** Builds the vector store expression from the validated object. Null in, null out. */
    public static Filter.Expression toExpression(Parsed parsed) {
        if (parsed == null || parsed.conditions().isEmpty()) {
            return null;
        }
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op combined = null;
        for (Condition c : parsed.conditions()) {
            FilterExpressionBuilder.Op op = toOp(b, c);
            if (combined == null) {
                combined = op;
            } else {
                combined = parsed.logic() == Logic.AND ? b.and(combined, op) : b.or(combined, op);
            }
        }
        return combined.build();
    }

    private static FilterExpressionBuilder.Op toOp(FilterExpressionBuilder b, Condition c) {
        Object first = c.values().get(0);
        return switch (c.operator()) {
            case "eq" -> b.eq(c.field(), first);
            case "ne" -> b.ne(c.field(), first);
            case "gt" -> b.gt(c.field(), first);
            case "gte" -> b.gte(c.field(), first);
            case "lt" -> b.lt(c.field(), first);
            case "lte" -> b.lte(c.field(), first);
            case "in" -> b.in(c.field(), c.values().toArray());
            default -> throw new InvalidFilterException("Unsupported operator '" + c.operator() + "'.");
        };
    }
}
