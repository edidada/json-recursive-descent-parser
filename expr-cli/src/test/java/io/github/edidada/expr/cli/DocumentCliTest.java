package io.github.edidada.expr.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentCliTest {

    @TempDir
    Path tempDir;

    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    private int run(String... args) {
        return Main.run(args,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
    }

    private String out() {
        return stdout.toString(StandardCharsets.UTF_8).strip();
    }

    private String err() {
        return stderr.toString(StandardCharsets.UTF_8).strip();
    }

    @Test
    void queriesXmlByFileSuffix() throws IOException {
        Path file = write("order.xml", """
                <order id="100">
                  <customer>ACME</customer>
                  <lines>
                    <line><sku>A</sku><qty>2</qty></line>
                    <line><sku>B</sku><qty>1</qty></line>
                  </lines>
                </order>
                """);
        assertEquals(0, run("-e", "[$.order[\"@id\"], $.order.customer, $.order.lines.line[1].sku]",
                "-D", file.toString()));
        assertEquals("[\"100\",\"ACME\",\"B\"]", out());
    }

    @Test
    void queriesTomlByFileSuffix() throws IOException {
        Path file = write("config.toml", """
                [server]
                port = 8080
                [features]
                enabled = true
                """);
        assertEquals(0, run("-e", "{port: $.server.port * 2, on: $.features.enabled}",
                "-D", file.toString()));
        assertEquals("{\"port\":16160,\"on\":true}", out());
    }

    @Test
    void queriesYmlByFileSuffixAndJsonFallback() throws IOException {
        Path yml = write("service.yml", """
                service:
                  name: billing
                  replicas: 3
                """);
        assertEquals(0, run("-e", "$.service.name + ':' + $.service.replicas", "-D", yml.toString()));
        assertEquals("\"billing:3\"", out());

        stdout.reset();
        stderr.reset();
        Path json = write("payload.txt", "{\"items\":[1,2,3]}");
        assertEquals(0, run("-e", "sum($.items)", "-D", json.toString()));
        assertEquals("6", out());
    }

    @Test
    void reportsDocumentErrorsWithExitCodeTwo() throws IOException {
        Path xml = write("bad.xml", "<order><amount></order>");
        assertEquals(2, run("-e", "$", "-D", xml.toString()));
        assertTrue(err().contains("E_DOC_PARSE"), err());
        assertTrue(err().contains("^"), err());
    }

    private Path write(String name, String content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }
}