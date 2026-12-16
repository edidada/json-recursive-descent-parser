package io.github.edidada.expr.document;

import io.github.edidada.expr.core.ExprException;
import io.github.edidada.expr.core.Limits;
import io.github.edidada.expr.core.Values;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XmlDocumentTest {

    @Test
    void mapsElementsAttributesAndRepeatedSiblings() {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <order id="100" xmlns="urn:erp">
                  <!-- comment -->
                  <customer>ACME</customer>
                  <lines>
                    <line><sku>A</sku><qty>2</qty></line>
                    <line><sku>B</sku><qty>1</qty></line>
                  </lines>
                  <memo>rush</memo>
                </order>
                """;
        Object parsed = Documents.parse(DocumentFormat.XML, xml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of("order", obj(
                "@id", "100",
                "customer", "ACME",
                "lines", Map.of("line", List.of(
                        Map.of("sku", "A", "qty", "2"),
                        Map.of("sku", "B", "qty", "1"))),
                "memo", "rush"));
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void storesMixedTextUnderHashTextAndKeepsAttributes() {
        Object parsed = Documents.parse(DocumentFormat.XML,
                "<note lang=\"en\">hello <b>world</b></note>", Limits.DOCUMENT);
        Map<String, Object> expected = Map.of("note", Map.of(
                "@lang", "en",
                "b", "world",
                "#text", "hello"));
        assertEquals(true, Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void handlesCdataEntitiesEmptyElementsAndPrefixes() {
        String xml = "<ns:order xmlns:ns=\"urn:x\" ns:id=\"7\">"
                + "<ns:item><![CDATA[a<b]]>&amp;</ns:item><ns:empty/><ns:blank></ns:blank>"
                + "</ns:order>";
        Object parsed = Documents.parse(DocumentFormat.XML, xml, Limits.DOCUMENT);
        Map<String, Object> expected = Map.of("order", obj(
                "@ns:id", "7",
                "item", "a<b&",
                "empty", "",
                "blank", ""));
        assertTrue(Values.deepEquals(expected, parsed), () -> Values.toJson(parsed));
    }

    @Test
    void rejectsDoctypeAndExternalEntities() {
        String xml = "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<a>&xxe;</a>";
        ExprException error = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.XML, xml, Limits.DOCUMENT));
        assertTrue(error.getMessage().toLowerCase().contains("doctype")
                || error.getMessage().toLowerCase().contains("entity"), error.getMessage());
    }

    @Test
    void reportsMalformedXmlWithLocation() {
        ExprException error = assertError("E_DOC_PARSE",
                () -> Documents.parse(DocumentFormat.XML, "<a><b></a>", Limits.DOCUMENT));
        assertTrue(error.span().isKnown(), error.render());
        assertTrue(error.span().line() >= 1);
        assertTrue(error.render().contains("^"), error.render());
    }

    @Test
    void enforcesNestingDepth() {
        String xml = "<a><b><c><d><e>1</e></d></c></b></a>";
        ExprException error = assertError("E_LIMIT",
                () -> Documents.parse(DocumentFormat.XML, xml, Limits.DOCUMENT.withMaxNestingDepth(4)));
        assertTrue(error.getMessage().contains("nested"), error.getMessage());

        Object exact = Documents.parse(DocumentFormat.XML,
                "<a><b><c><d>1</d></c></b></a>", Limits.DOCUMENT.withMaxNestingDepth(4));
        assertTrue(Values.deepEquals(Map.of("a", Map.of("b", Map.of("c", Map.of("d", "1")))), exact),
                () -> Values.toJson(exact));
    }

    @Test
    void enforcesNodeBudget() throws Exception {
        StringBuilder xml = new StringBuilder("<root>");
        for (int i = 0; i < 20; i++) {
            xml.append("<item>").append(i).append("</item>");
        }
        xml.append("</root>");
        assertError("E_LIMIT",
                () -> Documents.parse(DocumentFormat.XML, xml.toString(), Limits.DOCUMENT.withMaxNodes(10)));
    }

    private static Map<String, Object> obj(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static ExprException assertError(String code, Executable executable) {
        ExprException error = assertThrows(ExprException.class, executable);
        assertEquals(code, error.errorCode());
        return error;
    }
}