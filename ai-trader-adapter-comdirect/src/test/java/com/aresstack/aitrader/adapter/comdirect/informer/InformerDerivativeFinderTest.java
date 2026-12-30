package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The finder against HTML fixtures shaped like the provider's form and result pages. */
class InformerDerivativeFinderTest {
    private static final String UNDERLYINGS_XML = "<?xml version=\"1.0\"?><soap:Envelope><soap:Body><response><replaceelement id=\"x\">"
            + "<![CDATA[<ul><li>BEISPIEL SE|163500</li><li>BEISPIEL HOLDING AG|999999</li></ul>]]></replaceelement></response></soap:Body></soap:Envelope>";

    private FixtureBrowser browser() {
        return new FixtureBrowser(url -> {
            if (url.contains("/inf/derivate/selector/selector.html") || url.contains("/inf/zertifikate/finder")) return "finder-hebel.html";
            if (url.contains("/trefferliste.html")) return "trefferliste.html";
            return null;
        }, Map.of(InformerDerivativeFinder.UNDERLYINGS, UNDERLYINGS_XML));
    }

    @Test void readsTheProvidersFormWithLabelsOptionsGroupsAndPresets() {
        InformerDerivativeFinder finder = new InformerDerivativeFinder(this::browser);
        FinderForm form = finder.form(FinderKind.CERTIFICATES, "HEBEL");
        assertEquals("HEBEL", form.productType());
        assertEquals(List.of("Alle Zertifikate", "Hebel (Knock-Out)", "Discount"), form.productTypes().stream().map(FinderOption::label).toList());
        assertEquals("https://www.comdirect.de/inf/zertifikate/selector/hebel/trefferliste.html", finder.action(FinderKind.CERTIFICATES, "HEBEL").orElseThrow());
        FinderField preselection = form.field("PRESELECTION").orElseThrow();
        assertEquals(FinderField.Type.CHOICE, preselection.type());
        assertEquals("Vorauswahl", preselection.label(), "a radio group is labelled by its row, not by its first option");
        assertEquals(List.of("", "BULL", "BEAR"), preselection.options().stream().map(FinderOption::value).toList());
        assertEquals("Bull (steigende Kurse)", preselection.options().get(1).label());
        assertEquals("", preselection.preset());
        FinderField action = form.field("ISSUER_ACTION").orElseThrow();
        assertEquals(FinderField.Type.FLAG, action.type());
        assertEquals("Außerbörsliche Aktion", action.label(), "tooltip text is not part of the label");
        FinderField underlying = form.underlyingField().orElseThrow();
        assertEquals("ID_NOTATION_UNDERLYING", underlying.name());
        assertEquals("Basiswert", underlying.label());
        FinderField knockOut = form.field("KNOCK_OUT_ABS").orElseThrow();
        assertEquals(FinderField.Type.RANGE, knockOut.type());
        assertEquals("Knock-Out", knockOut.label());
        assertTrue(form.field("KNOCK_OUT_ABS_TO").isEmpty(), "the pair is one range field");
        FinderField maturity = form.field("DATE_TIME_MATURITY_FROM").orElseThrow();
        assertEquals(FinderField.Type.CHOICE, maturity.type());
        assertEquals("Restlaufzeit von", maturity.label());
        assertEquals("Range_NOW", maturity.preset());
        assertEquals(FinderField.Type.DATE, form.field("DATE_TIME_MATURITY_FROM_CAL").orElseThrow().type());
        assertTrue(form.fields().stream().noneMatch(field -> field.name().startsWith("date-")), "datepicker radios are UI only");
        FinderField issuer = form.field("ID_GROUP_ISSUER").orElseThrow();
        assertEquals("Emittent", issuer.label());
        assertEquals("53882", issuer.options().get(2).value());
        FinderField gearing = form.field("GEARING_ASK_VALUE").orElseThrow();
        assertEquals(FinderField.Type.NUMBER, gearing.type());
        assertEquals("Hebel", gearing.label(), "visually hidden hints are no label text");
        assertEquals("Mehr Kriterien", gearing.group());
        assertEquals(List.of("gt", "lt", "eq"), gearing.options().stream().map(FinderOption::value).toList());
        assertEquals("gt", gearing.preset());
        FinderField search = form.field("SEARCH_VALUE").orElseThrow();
        assertEquals(FinderField.Type.TEXT, search.type(), "a _VALUE without comparator is plain text");
        assertEquals("Volltextsuche im Zertifikatnamen", search.label());
        assertTrue(form.field("FORM_NAME").map(field -> field.type() == FinderField.Type.HIDDEN && field.preset().equals("DerivativesSelectorHebelForm")).orElse(false));
        assertTrue(form.fields().stream().noneMatch(field -> field.name().equals("PRG_T")), "the action is not a field");
    }

    @Test void buildsTheProvidersStatelessUrlAndReadsTheResultPage() {
        InformerDerivativeFinder finder = new InformerDerivativeFinder(this::browser);
        finder.form(FinderKind.CERTIFICATES, "HEBEL");
        Map<String, String> values = new LinkedHashMap<>();
        values.put("FORM_NAME", "DerivativesSelectorHebelForm");
        values.put(InformerDerivativeFinder.UNDERLYING_ID, "163500");
        values.put(InformerDerivativeFinder.UNDERLYING_NAME, "BEISPIEL SE");
        values.put("PRESELECTION", "BULL");
        values.put("GEARING_ASK_COMPARATOR", "gt");
        values.put("GEARING_ASK_VALUE", "10,5");
        values.put("PREMIUM_COMPARATOR", "gt");
        FinderQuery query = new FinderQuery(FinderKind.CERTIFICATES, "HEBEL", values, 3, "GEARING_ASK:DESCENDING");
        String url = finder.url(finder.action(FinderKind.CERTIFICATES, "HEBEL").orElseThrow(), query);
        assertTrue(url.startsWith("https://www.comdirect.de/inf/zertifikate/selector/hebel/trefferliste.html?FORM_NAME=DerivativesSelectorHebelForm"), url);
        assertTrue(url.contains("SUBCATEGORY_APPLICATION=HEBEL"), url);
        assertTrue(url.contains("ID_NOTATION_UNDERLYING=163500"), url);
        assertTrue(url.contains("UNDERLYING_NAME_SEARCH=BEISPIEL+SE"), url);
        assertTrue(url.contains("GEARING_ASK_VALUE=10%2C5"), "German decimals are sent as typed: " + url);
        assertFalse(url.contains("PREMIUM_COMPARATOR"), "a comparator without a number is dropped: " + url);
        assertTrue(url.contains("SORT=GEARING_ASK&SORTDIR=DESCENDING"), url);
        assertTrue(url.endsWith("OFFSET=2"), "pages are zero-based offsets at the provider: " + url);
        assertFalse(url.contains("UNDERLYING_TYPE"), "the type switch belongs to the warrant finder only");

        FinderResultPage page = finder.search(query);
        assertNull(page.error(), page.error());
        assertEquals(List.of("ISIN", "WKN", "Fälligkeit", "Knock Out", "Hebel", "Emittent", "Geld", "Brief"), page.columns(),
                "single-value cells in the provider's order, combined desktop cells skipped");
        assertEquals(2, page.hits().size(), "the sponsored row is no hit");
        DerivativeHit first = page.hits().get(0);
        assertEquals("DE000TB2VYV3", first.isin());
        assertEquals("TB2VYV", first.wkn());
        assertEquals("15,06 EUR", first.cell("Knock Out"));
        assertEquals("endlos", first.cell("Fälligkeit"));
        assertEquals("1,22", first.cell("Brief"));
        assertEquals("https://www.comdirect.de/inf/zertifikate/DE000TB2VYV3", first.url());
        assertEquals("--", page.hits().get(1).cell("Hebel"));
        assertEquals(6000, page.totalHits());
        assertEquals(300, page.pageCount(), "the rounded count implies the page count at 20 rows per page");
        assertTrue(page.hasNext());
        assertTrue(page.summary().startsWith("ca. 6.000 Treffer · Ausprägung: Hebel | Vorauswahl: Bull"), page.summary());
        assertEquals("KNOCK_OUT_ABS", page.sortKeys().get("Knock Out"));
        assertEquals("GEARING_ASK", page.sortKeys().get("Hebel"));
        assertEquals("ISIN", page.sortKeys().get("ISIN"));
        assertEquals("NSIN", page.sortKeys().get("WKN"));
        assertEquals("DATETIME_MATURITY", page.sortKeys().get("Fälligkeit"));
        assertFalse(page.sortKeys().containsKey("Emittent"), "columns the provider does not sort by stay unsortable");
        assertEquals(3, page.page());
    }

    @Test void warrantQueriesCarryTheUnderlyingTypeSwitch() {
        InformerDerivativeFinder finder = new InformerDerivativeFinder(this::browser);
        String free = finder.url("https://www.comdirect.de/inf/optionsscheine/selector/trefferliste.html",
                new FinderQuery(FinderKind.WARRANTS, "", Map.of(InformerDerivativeFinder.UNDERLYING_ID, "20735"), 1, ""));
        assertTrue(free.contains("UNDERLYING_TYPE=FREI"), free);
        assertFalse(free.contains("OFFSET"), "the first page needs no offset");
        String predefined = finder.url("https://www.comdirect.de/inf/optionsscheine/selector/trefferliste.html",
                new FinderQuery(FinderKind.WARRANTS, "", Map.of("PREDEFINED_UNDERLYING", "DAX"), 1, ""));
        assertTrue(predefined.contains("UNDERLYING_TYPE=VORDEFINIERT"), predefined);
    }

    @Test void resolvesUnderlyingsFromTheAutocompleteSnippet() {
        InformerDerivativeFinder finder = new InformerDerivativeFinder(this::browser);
        List<FinderOption> options = finder.underlyings(FinderKind.CERTIFICATES, "Beispiel");
        assertEquals(2, options.size());
        assertEquals("163500", options.get(0).value());
        assertEquals("BEISPIEL SE", options.get(0).label());
        assertTrue(InformerDerivativeFinder.underlyings("").isEmpty());
        assertTrue(InformerDerivativeFinder.underlyings("<html>no match</html>").isEmpty());
    }

    /** A provider whose lists come with the page itself, only in the browser, or without prices until a script fills them in. */
    private static final class Provider {
        final List<String> shown = new ArrayList<>(), read = new ArrayList<>();
        String plain = "";

        InformerDerivativeFinder finder() {
            return new InformerDerivativeFinder(() -> new FixtureBrowser(url -> {
                if (url.contains("/trefferliste.html")) shown.add(url);
                return url.contains("/trefferliste.html") ? "trefferliste.html" : "finder-hebel.html";
            }, Map.of()) {
                @Override public String fetch(String url) {
                    read.add(url);
                    return plain;
                }
            });
        }
    }

    private static FinderQuery bulls(int page) {
        return new FinderQuery(FinderKind.CERTIFICATES, "HEBEL", Map.of("PRESELECTION", "BULL"), page, "");
    }

    @Test void aListThatComesWithThePageNeedsNoBrowserWindow() {
        Provider provider = new Provider();
        provider.plain = FixtureBrowser.load("trefferliste.html");
        InformerDerivativeFinder finder = provider.finder();
        assertEquals(2, finder.search(bulls(1)).hits().size());
        assertEquals("https://www.comdirect.de/inf/zertifikate/DE000TB2VYV3", finder.search(bulls(2)).hits().getFirst().url());
        provider.plain = "<html><body>0 Treffer</body></html>";
        FinderResultPage none = finder.search(bulls(3));
        assertFalse(none.failed(), "an empty list is an answer once the lists are known to come this way");
        assertTrue(none.hits().isEmpty());
        assertEquals(List.of(), provider.shown);
        assertEquals(3, provider.read.size());
    }

    @Test void aListThatNeedsTheBrowserIsNoticedOnce() {
        for (String plain : List.of("<html><body>Wird geladen</body></html>", "<html><body>0 Treffer</body></html>",
                FixtureBrowser.load("trefferliste.html").replaceAll("(data-label=\"(?:Geld|Brief)\"[^>]*>)[^<]*", "$1--"))) {
            Provider provider = new Provider();
            provider.plain = plain;
            InformerDerivativeFinder finder = provider.finder();
            assertEquals("1,22", finder.search(bulls(1)).hits().getFirst().cell("Brief"), plain);
            finder.search(bulls(2));
            assertEquals(1, provider.read.size(), "the second time nobody tries again");
            assertEquals(2, provider.shown.size());
        }
    }

    @Test void failuresBecomeAnErrorPageNotAnException() {
        InformerDerivativeFinder finder = new InformerDerivativeFinder(() -> {
            throw new IllegalStateException("Browser nicht gestartet");
        });
        assertThrows(IllegalStateException.class, () -> finder.form(FinderKind.WARRANTS, ""), "a form that cannot be read is a failure to report");
        // A result page without the table is an error page, not an exception; the UI shows it.
        InformerDerivativeFinder noTable = new InformerDerivativeFinder(() -> new FixtureBrowser(
                url -> url.contains("/trefferliste.html") ? null : "finder-hebel.html", Map.of()));
        FinderResultPage page = noTable.search(new FinderQuery(FinderKind.CERTIFICATES, "HEBEL", Map.of("PRESELECTION", "BULL"), 1, ""));
        assertTrue(page.failed());
        assertTrue(page.hits().isEmpty());
        assertEquals("Die Trefferliste wurde auf der Seite nicht gefunden.", page.error());
    }
}
