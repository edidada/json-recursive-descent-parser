package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Span;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Entry point for loading documents into the JEX value model.
 *
 * <p>Format selection is by file suffix: {@code .xml}, {@code .toml}, {@code .yml} and
 * {@code .yaml}; everything else, including {@code .json}, goes through the JEX/JSON
 * parser. Files are read as limited UTF-8 and every format shares {@link Limits}.</p>
 */
public final class Documents {

    private Documents() {
    }

    public static DocumentFormat formatOf(Path path) {
        return DocumentFormat.fromPath(path);
    }

    public static Object load(Path path, Limits limits) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(limits, "limits");
        byte[] data;
        try (InputStream in = Files.newInputStream(path)) {
            data = in.readNBytes(limits.maxSourceLength() + 1);
        }
        if (data.length > limits.maxSourceLength()) {
            throw ExprException.parse("E_LIMIT", "input is larger than "
                    + limits.maxSourceLength() + " bytes", Span.NONE, null);
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data))
                    .toString();
        } catch (CharacterCodingException e) {
            throw ExprException.parse("E_DOC_PARSE", "document is not valid UTF-8", Span.NONE, null);
        }
        return parse(formatOf(path), text, limits);
    }

    public static Object parse(DocumentFormat format, String source, Limits limits) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(limits, "limits");
        String text = source == null ? "" : source;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.length() > limits.maxSourceLength()) {
            throw ExprException.parse("E_LIMIT", "document is " + text.length() + " characters, the limit is "
                    + limits.maxSourceLength(), Span.NONE, text);
        }
        if (format == DocumentFormat.JSON && text.isBlank()) {
            return null;
        }
        String effectiveSource = text;
        Object result;
        try {
            result = switch (format) {
                case JSON -> JsonDocuments.parse(text, limits);
                case XML -> XmlDocuments.parse(text, limits);
                case TOML -> TomlDocuments.parse(text, limits);
                case YAML -> YamlDocuments.parse(text, limits);
            };
        } catch (StackOverflowError e) {
            throw ExprException.parse("E_LIMIT", "document is nested too deeply", Span.NONE, text);
        }
        return DocumentGuard.validate(result, limits, effectiveSource);
    }
}