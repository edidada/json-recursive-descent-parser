package io.github.edidada.expr.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LiteralsTest {

    @Test
    void decodesDoubleQuotedLiterals() {
        assertEquals("a\nb", Literals.string("\"a\\nb\""));
        assertEquals("say \"hi\"", Literals.string("\"say \\\"hi\\\"\""));
        assertEquals("tab\there", Literals.string("\"tab\\there\""));
    }

    @Test
    void decodesSingleQuotedLiterals() {
        assertEquals("it's", Literals.string("'it\\'s'"));
        assertEquals("plain", Literals.string("'plain'"));
    }

    @Test
    void decodesUnicodeEscapes() {
        assertEquals("A", Literals.string("\"\\u0041\""));
    }

    @Test
    void rejectsUnknownEscapes() {
        assertThrows(IllegalArgumentException.class, () -> Literals.string("\"a\\qb\""));
    }

    @Test
    void keepsDecimalSemantics() {
        assertEquals(new java.math.BigDecimal("100.50"), Literals.number("100.50"));
        assertEquals(new java.math.BigDecimal("1.5E+2"), Literals.number("1.5e2"));
    }
}
