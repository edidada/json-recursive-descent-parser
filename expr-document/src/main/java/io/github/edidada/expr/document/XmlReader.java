package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Span;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.Location;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Small, DTD-free XML reader.
 *
 * <p>Rules: the root element is wrapped under its own name; attributes become
 * {@code @name} entries; repeated sibling elements become an array; an element with only
 * text becomes a string; text next to attributes or children is stored under
 * {@code #text}. All scalar values stay strings because XML has no type information.</p>
 */
final class XmlReader {

    private final String source;
    private final Limits limits;

    XmlReader(String source, Limits limits) {
        this.source = source;
        this.limits = limits;
    }

    XmlDocuments.Frame read() {
        XMLInputFactory factory = newFactory();
        try (StringReader input = new StringReader(source)) {
            XMLStreamReader reader = factory.createXMLStreamReader(input);
            try {
                return drain(reader);
            } finally {
                try {
                    reader.close();
                } catch (XMLStreamException ignored) {
                    // The parse result or the original failure is already decided.
                }
            }
        } catch (XMLStreamException e) {
            throw toException(e);
        }
    }

    private XmlDocuments.Frame drain(XMLStreamReader reader) throws XMLStreamException {
        Deque<XmlDocuments.Frame> stack = new ArrayDeque<>();
        XmlDocuments.Frame root = null;
        boolean seenRoot = false;
        long textCharacters = 0;

        while (reader.hasNext()) {
            int event = reader.next();
            switch (event) {
                case XMLStreamConstants.START_ELEMENT -> {
                    if (stack.isEmpty()) {
                        if (seenRoot) {
                            throw syntax("multiple root elements are not allowed", reader.getLocation());
                        }
                        seenRoot = true;
                    }
                    if (stack.size() >= limits.maxNestingDepth()) {
                        throw DocumentErrors.limit(
                                "XML is nested more than " + limits.maxNestingDepth() + " levels deep", source);
                    }
                    XmlDocuments.Frame frame = new XmlDocuments.Frame(reader.getLocalName());
                    for (int i = 0; i < reader.getAttributeCount(); i++) {
                        String prefix = reader.getAttributePrefix(i);
                        String local = reader.getAttributeLocalName(i);
                        if ("xmlns".equals(prefix) || (prefix.isEmpty() && "xmlns".equals(local))) {
                            continue;
                        }
                        String name = prefix.isEmpty() ? local : prefix + ":" + local;
                        frame.attributes.put("@" + name, reader.getAttributeValue(i));
                    }
                    stack.push(frame);
                }
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                    if (!stack.isEmpty()) {
                        String text = reader.getText();
                        textCharacters += text.length();
                        if (textCharacters > limits.maxSourceLength()) {
                            throw DocumentErrors.limit("XML text exceeds the document budget", source);
                        }
                        stack.peek().text.append(text);
                    }
                }
                case XMLStreamConstants.END_ELEMENT -> {
                    XmlDocuments.Frame frame = stack.pop();
                    if (stack.isEmpty()) {
                        root = frame;
                    } else {
                        stack.peek().addChild(frame.name, frame.toValue());
                    }
                }
                case XMLStreamConstants.DTD -> throw syntax("DOCTYPE declarations are not allowed", reader.getLocation());
                case XMLStreamConstants.ENTITY_REFERENCE ->
                        throw syntax("entity references are not allowed", reader.getLocation());
                default -> {
                    // Comments, processing instructions and whitespace are ignored.
                }
            }
        }
        if (root == null) {
            throw DocumentErrors.syntax("XML document has no root element", Span.NONE, source);
        }
        return root;
    }

    private XMLInputFactory newFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        setProperty(factory, XMLInputFactory.SUPPORT_DTD, false);
        setProperty(factory, XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        setProperty(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
        setProperty(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setXMLResolver((publicID, systemID, baseURI, namespace) -> InputStream.nullInputStream());
        return factory;
    }

    private static void setProperty(XMLInputFactory factory, String name, Object value) {
        try {
            factory.setProperty(name, value);
        } catch (IllegalArgumentException ignored) {
            // Alternative StAX providers may not expose every security property.
        }
    }

    private RuntimeException toException(XMLStreamException e) {
        Location location = e.getLocation();
        Span span = location == null
                ? Span.NONE
                : DocumentErrors.spanFromLineColumn(location.getLineNumber(), location.getColumnNumber());
        String message = DocumentErrors.normalizeLineEndings(e.getMessage());
        int marker = message.indexOf("Message: ");
        if (marker >= 0) {
            message = message.substring(marker + "Message: ".length()).strip();
        } else if (message.startsWith("ParseError at")) {
            int newline = message.indexOf('\n');
            if (newline >= 0) {
                message = message.substring(newline + 1).strip();
            }
        }
        return DocumentErrors.syntax(message, span, source);
    }

    private ExprException syntax(String message, Location location) {
        Span span = location == null
                ? Span.NONE
                : DocumentErrors.spanFromLineColumn(location.getLineNumber(), location.getColumnNumber());
        return DocumentErrors.syntax(message, span, source);
    }
}