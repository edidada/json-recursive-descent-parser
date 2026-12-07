package io.github.edidada.expr.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValuesTest {

    @Test
    void numbersCompareByValueNotScale() {
        assertTrue(Values.deepEquals(new BigDecimal("1"), new BigDecimal("1.0")));
        assertTrue(Values.deepEquals(new BigDecimal("100"), new BigDecimal("1e2")));
        assertFalse(Values.deepEquals(new BigDecimal("1"), new BigDecimal("2")));
    }

    @Test
    void containersCompareStructurally() {
        Object left = Map.of("a", List.of(new BigDecimal("1"), "x"));
        Object right = Map.of("a", List.of(new BigDecimal("1.0"), "x"));
        assertTrue(Values.deepEquals(left, right));
    }

    @Test
    void objectKeyOrderDoesNotMatter() {
        Object left = new java.util.LinkedHashMap<>(Map.of("a", 1, "b", 2));
        Object right = new java.util.LinkedHashMap<>(Map.of("b", 2, "a", 1));
        assertTrue(Values.deepEquals(left, right));
    }

    @Test
    void writesCompactJson() {
        Map<String, Object> value = new java.util.LinkedHashMap<>();
        value.put("id", new BigDecimal("7"));
        value.put("amount", new BigDecimal("100.50"));
        value.put("tags", List.of("a", "b"));
        value.put("ratio", new BigDecimal("0.5"));
        assertEquals("{\"id\":7,\"amount\":100.5,\"tags\":[\"a\",\"b\"],\"ratio\":0.5}", Values.toJson(value));
    }

    @Test
    void escapesControlCharacters() {
        assertEquals("\"a\\nb\\t\\\"c\\\"\"", Values.toJson("a\nb\t\"c\""));
    }

    @Test
    void reportsTypeNames() {
        assertEquals("null", Values.typeName(null));
        assertEquals("number", Values.typeName(new BigDecimal("1")));
        assertEquals("array", Values.typeName(List.of()));
        assertEquals("object", Values.typeName(Map.of()));
    }
}
