package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Values;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentsTest {

    @TempDir
    Path tempDir;

    @Test
    void selectsFormatBySuffixCaseInsensitively() {
        assertEquals(DocumentFormat.XML, Documents.formatOf(Path.of("ORDER.XML")));
        assertEquals(DocumentFormat.TOML, Documents.formatOf(Path.of("config.toml")));
        assertEquals(DocumentFormat.YAML, Documents.formatOf(Path.of("config.yml")));
        assertEquals(DocumentFormat.YAML, Documents.formatOf(Path.of("config.yaml")));
        assertEquals(DocumentFormat.JSON, Documents.formatOf(Path.of("payload.json")));
        assertEquals(DocumentFormat.JSON, Documents.formatOf(Path.of("no-extension")));
    }

    @Test
    void loadsEachFormatFromDisk() throws IOException {
        Path xml = write("order.xml", "<order><amount>10</amount></order>");
        Path toml = write("config.toml", "[server]\nport = 8080\n");
        Path yml = write("service.yml", "service:\n  name: billing\n");
        Path yaml = write("service.yaml", "service:\n  name: billing\n");

        assertTrue(Values.deepEquals(Map.of("order", Map.of("amount", "10")),
                Documents.load(xml, Limits.DOCUMENT)));
        assertTrue(Values.deepEquals(Map.of("server", Map.of("port", new BigDecimal("8080"))),
                Documents.load(toml, Limits.DOCUMENT)));
        assertEquals(Map.of("service", Map.of("name", "billing")),
                Documents.load(yml, Limits.DOCUMENT));
        assertEquals(Map.of("service", Map.of("name", "billing")),
                Documents.load(yaml, Limits.DOCUMENT));
    }

    @Test
    void unknownSuffixFallsBackToJsonAndStripsBom() throws IOException {
        Path file = write("payload.txt", "\uFEFF{\"a\":1}");
        assertTrue(Values.deepEquals(Map.of("a", new BigDecimal("1")),
                Documents.load(file, Limits.DOCUMENT)));
        assertEquals(null, Documents.parse(DocumentFormat.JSON, "  \n", Limits.DOCUMENT));
    }

    @Test
    void rejectsInvalidUtf8AndOversizedFiles() throws IOException {
        Path invalid = tempDir.resolve("bad.yml");
        Files.write(invalid, new byte[]{(byte) 0xC3, (byte) 0x28});
        ExprException utf8 = assertThrows(ExprException.class, () -> Documents.load(invalid, Limits.DOCUMENT));
        assertEquals("E_DOC_PARSE", utf8.errorCode());

        Path big = write("big.json", "{\"a\":1}");
        ExprException length = assertThrows(ExprException.class,
                () -> Documents.load(big, Limits.DOCUMENT.withMaxSourceLength(4)));
        assertEquals("E_LIMIT", length.errorCode());
    }

    @Test
    void enforcesNodeBudgetForYamlAliases() {
        String yaml = """
                base: &base [1, 2, 3, 4, 5, 6, 7, 8]
                copy1: *base
                copy2: *base
                """;
        ExprException error = assertThrows(ExprException.class,
                () -> Documents.parse(DocumentFormat.YAML, yaml, Limits.DOCUMENT.withMaxNodes(12)));
        assertEquals("E_LIMIT", error.errorCode());
    }

    private Path write(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }
}