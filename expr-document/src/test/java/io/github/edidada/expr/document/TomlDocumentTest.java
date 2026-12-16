package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Values;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TomlDocumentTest {

    @Test
    void mapsTablesArraysAndScalars() {
        String toml = """
                title = "TOML Example"
                enabled = true
                ratio = 0.5
                date = 1979-05-27
                stamp = 1979-05-27T07:32:00Z

                [owner]
                name = "Tom"

                [database]
                ports = [8000, 8001]

                [servers.alpha]
                ip = "10.0.0.1"

                [[products]]
                name = "Hammer"
                sku = 738594937

                [[products]]
                name = "Nail"
                sku = 284758393
                """;
        Object parsed = Documents.parse(DocumentFormat.TOML, toml, Limits.DOCUMENT);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("title", "TOML Example");
        expected.put("enabled", true);
        expected.put("ratio", new BigDecimal("0.5"));
        expected.put("date", "1979-05-27");
        expected.put("stamp", "1979-05-27T07:32Z");
        expected.put("owner", Map.of("name", "Tom"));
        expected.put("database", Map.of("ports", List.of(
                new BigDecimal("8000"), new BigDecimal("8001"))));
        expected.put("servers", Map.of("alpha", Map.of("ip", "10.0.0.1")));
        expected.put("products", List.of(
                Map.of("name", "Hammer", "sku", new BigDecimal("738594937")),
                Map.of("name", "Nail", "sku", new BigDecimal("284758393"))));
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void mapsInlineTablesAndMultilineStrings() {
        String toml = "point = { x = 1, y = 2.5 }\n"
                + "note = \"\"\"line one\nline two\"\"\"\n";
        Object parsed = Documents.parse(DocumentFormat.TOML, toml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of(
                "point", Map.of("x", new BigDecimal("1"), "y", new BigDecimal("2.5")),
                "note", "line one\nline two");
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void reportsInvalidSyntaxWithPosition() {
        ExprException error = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.TOML, "a = 1\nb = ", Limits.DOCUMENT));
        assertTrue(error.span().isKnown(), error.render());
        assertEquals(2, error.span().line());
        assertTrue(error.render().contains("^"), error.render());
    }

    @Test
    void rejectsDuplicateKeys() {
        ExprException error = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.TOML, "a = 1\na = 2\n", Limits.DOCUMENT));
        assertTrue(error.span().isKnown(), error.render());
        assertEquals(2, error.span().line());
    }

    @Test
    void rejectsNonFiniteNumbers() {
        assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.TOML, "x = inf\n", Limits.DOCUMENT));
    }

    @Test
    void enforcesNestingAndNumberBudgets() {
        assertError("E_LIMIT",
                () -> Documents.parse(DocumentFormat.TOML, "a = [[[[1]]]]", Limits.DOCUMENT.withMaxNestingDepth(3)));
        assertError("E_NUMBER_RANGE",
                () -> Documents.parse(DocumentFormat.TOML, "x = 0.001", Limits.DOCUMENT.withMaxNumberScale(2)));
    }

    private static ExprException assertError(String code, Executable executable) {
        ExprException error = assertThrows(ExprException.class, executable);
        assertEquals(code, error.errorCode());
        return error;
    }
}