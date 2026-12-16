package io.github.edidada.expr.document;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Mapping from XML to the JEX value model. */
final class XmlDocuments {

    private XmlDocuments() {
    }

    static Object parse(String source, io.github.edidada.expr.core.Limits limits) {
        Map<String, Object> wrapped = new LinkedHashMap<>();
        Frame root = new XmlReader(source, limits).read();
        wrapped.put(root.name, root.toValue());
        return wrapped;
    }

    static final class Frame {

        final String name;
        final Map<String, Object> attributes = new LinkedHashMap<>();
        final Map<String, Object> children = new LinkedHashMap<>();
        final StringBuilder text = new StringBuilder();

        Frame(String name) {
            this.name = Objects.requireNonNull(name);
        }

        void addChild(String childName, Object value) {
            if (!children.containsKey(childName)) {
                children.put(childName, value);
                return;
            }
            Object existing = children.get(childName);
            if (existing instanceof java.util.ArrayList<?> list) {
                @SuppressWarnings("unchecked")
                java.util.List<Object> target = (java.util.List<Object>) list;
                target.add(value);
            } else {
                java.util.List<Object> list = new java.util.ArrayList<>();
                list.add(existing);
                list.add(value);
                children.put(childName, list);
            }
        }

        Object toValue() {
            String body = text.toString().strip();
            if (attributes.isEmpty() && children.isEmpty()) {
                return body;
            }
            if (attributes.isEmpty() && body.isEmpty()) {
                return children;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.putAll(attributes);
            result.putAll(children);
            if (!body.isEmpty()) {
                result.put("#text", body);
            }
            return result;
        }
    }
}