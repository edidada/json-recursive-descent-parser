package io.github.edidada.expr.document;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Supported document formats, selected by file suffix.
 *
 * <p>JSON is the default for {@code .json} and for unrecognised suffixes, which keeps the
 * original {@code --doc-file} behaviour for extensionless files and plain text documents.</p>
 */
public enum DocumentFormat {
    JSON,
    XML,
    TOML,
    YAML;

    public static DocumentFormat fromFileName(String fileName) {
        if (fileName == null) {
            return JSON;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xml")) {
            return XML;
        }
        if (lower.endsWith(".toml")) {
            return TOML;
        }
        if (lower.endsWith(".yml") || lower.endsWith(".yaml")) {
            return YAML;
        }
        return JSON;
    }

    public static DocumentFormat fromPath(Path path) {
        Path name = path == null ? null : path.getFileName();
        return fromFileName(name == null ? null : name.toString());
    }
}