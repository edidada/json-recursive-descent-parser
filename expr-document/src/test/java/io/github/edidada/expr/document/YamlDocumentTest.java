package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Values;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YamlDocumentTest {

    @Test
    void mapsMappingsListsAndScalars() {
        String yaml = """
                service:
                  name: billing
                  port: 8080
                  enabled: true
                  ratio: 0.25
                  tags: [erp, finance]
                  database:
                    url: jdbc:postgresql://db/erp
                    pool: 10
                """;
        Object parsed = Documents.parse(DocumentFormat.YAML, yaml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of("service", Map.of(
                "name", "billing",
                "port", new BigDecimal("8080"),
                "enabled", true,
                "ratio", new BigDecimal("0.25"),
                "tags", List.of("erp", "finance"),
                "database", Map.of(
                        "url", "jdbc:postgresql://db/erp",
                        "pool", new BigDecimal("10"))));
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void resolvesAliasesAndTimestamps() {
        String yaml = """
                base: &base {host: localhost, port: 80}
                service: *base
                when: 2024-01-02T03:04:05Z
                """;
        Object parsed = Documents.parse(DocumentFormat.YAML, yaml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of(
                "base", Map.of("host", "localhost", "port", new BigDecimal("80")),
                "service", Map.of("host", "localhost", "port", new BigDecimal("80")),
                "when", "2024-01-02T03:04:05Z");
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void mergesAnchors() {
        String yaml = """
                defaults: &defaults
                  timeout: 30
                api:
                  <<: *defaults
                  path: /orders
                """;
        Object parsed = Documents.parse(DocumentFormat.YAML, yaml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of(
                "defaults", Map.of("timeout", new BigDecimal("30")),
                "api", Map.of("timeout", new BigDecimal("30"), "path", "/orders"));
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void loadsMultipleDocumentsAsAnArray() {
        Object parsed = Documents.parse(DocumentFormat.YAML,
                "name: one\n---\nname: two\n", Limits.DOCUMENT);
        assertEquals(List.of(Map.of("name", "one"), Map.of("name", "two")), parsed);
        assertNull(Documents.parse(DocumentFormat.YAML, "", Limits.DOCUMENT));
    }

    @Test
    void stringifiesScalarKeysAndRejectsComplexKeys() {
        Object parsed = Documents.parse(DocumentFormat.YAML, "1: one\ntrue: value\n", Limits.DOCUMENT);
        assertTrue(Values.deepEquals(Map.of("1", "one", "true", "value"), parsed),
                () -> Values.toJson(parsed));
        assertError("E_DOC_TYPE",
                () -> Documents.parse(DocumentFormat.YAML, "[a, b]: value\n", Limits.DOCUMENT));
    }

    @Test
    void rejectsDuplicateKeysWithLocation() {
        ExprException error = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.YAML, "a: 1\na: 2\n", Limits.DOCUMENT));
        assertTrue(error.span().isKnown(), error.render());
        assertEquals(2, error.span().line());
    }

    @Test
    void rejectsMalformedYamlAndUnsafeTags() {
        ExprException malformed = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.YAML, "a: [1, 2\n", Limits.DOCUMENT));
        assertTrue(malformed.span().isKnown(), malformed.render());
        assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.YAML, "x: !!com.example.Evil {}\n", Limits.DOCUMENT));
    }

    @Test
    void rejectsRecursiveAliases() {
        ExprException error = assertThrows(ExprException.class,
                () -> Documents.parse(DocumentFormat.YAML, "a: &a [*a]\n", Limits.DOCUMENT));
        assertEquals("E_DOC_PARSE", error.errorCode());
    }

    @Test
    void enforcesNestingDepth() {
        assertError("E_LIMIT",
                () -> Documents.parse(DocumentFormat.YAML,
                        "a:\n  b:\n    c:\n      d:\n        e: 1\n",
                        Limits.DOCUMENT.withMaxNestingDepth(4)));
    }

    @Test
    void boundsCollectionAliases() {
        StringBuilder yaml = new StringBuilder("base: &base [1]\n");
        for (int i = 0; i < 51; i++) {
            yaml.append("copy").append(i).append(": *base\n");
        }
        assertError("E_LIMIT",
                () -> Documents.parse(DocumentFormat.YAML, yaml.toString(), Limits.DOCUMENT));
    }

    private static ExprException assertError(String code, Executable executable) {
        ExprException error = assertThrows(ExprException.class, executable);
        assertEquals(code, error.errorCode());
        return error;
    }
}