package com.aresstack.aitrader.adapter.comdirect.informer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against the markup of a real filter of comdirect, the one of the finder for knock-outs. */
class InformerFormTest {
    private static final URI PAGE = URI.create("https://www.comdirect.de/inf/zertifikate/selector/hebel/index.html");

    private static InformerForm form(String label) throws IOException {
        try (var in = Objects.requireNonNull(InformerFormTest.class.getResourceAsStream("/informer/html/finder-hebel.html"))) {
            return InformerForm.on(new InformerPages.Page(200, new String(in.readAllBytes(), StandardCharsets.UTF_8), PAGE), label).orElseThrow();
        }
    }

    @Test
    void choicesAreMadeByTheWordsNextToTheFields() throws IOException {
        InformerForm form = form("Bull (steigende Kurse)").pick("Bull (steigende Kurse)").tick(List.of("Außerbörsliche Aktion")).pick("BNP Paribas (190713)")
                .write("Volltextsuche", "Demo & Co");

        assertEquals(List.of(), form.missing());
        String address = form.address(2).toString();
        assertTrue(address.startsWith("https://www.comdirect.de/inf/zertifikate/selector/hebel/trefferliste.html?FORM_NAME=DerivativesSelectorHebelForm&"), address);
        for (String part : List.of("&PRESELECTION=BULL&", "&ISSUER_ACTION=true&", "&ID_GROUP_ISSUER=53881&", "&SEARCH_VALUE=Demo+%26+Co", "&OFFSET=2")) {
            assertTrue(address.contains(part), part + " in " + address);
        }
        // What the page has preset stays, a button that is not chosen does not travel.
        assertTrue(address.contains("SUBCATEGORY_APPLICATION=HEBEL") && !address.contains("PRESELECTION=&") && !address.contains("PRG_T"), address);
    }

    @Test
    void aLabelThePageDoesNotHaveIsNamed() throws IOException {
        InformerForm form = form("All").pick("Bull", "Call").tick(List.of("Börsliche Aktion")).write("ISIN oder Name", "Demo");
        assertEquals(List.of("Bull / Call", "Börsliche Aktion", "ISIN oder Name"), form.missing());
        assertTrue(InformerForm.on(new InformerPages.Page(200, "<form><input name=\"q\"></form>", PAGE), "All").isEmpty());
        assertTrue(form.describe().contains("radio PRESELECTION=BULL „Bull (steigende Kurse)“"), form.describe());
    }
}
