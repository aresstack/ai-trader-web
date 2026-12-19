package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live proof against the public Comdirect finders: form fields as the provider offers them, a
 * real search with the provider's pagination and sorting, and the underlying lookup. Needs
 * network access and Microsoft Edge; runs only when AITRADER_LIVE_INFORMER=1.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_LIVE_INFORMER", matches = "1")
class InformerDerivativeFinderLiveTest {
    private final InformerDerivativeFinder finder = new InformerDerivativeFinder(PlaywrightBrowserBridge::new);

    @Test void readsTheWarrantFormAndSearchesDaxCallsAcrossTwoPages() {
        long started = System.nanoTime();
        FinderForm form = finder.form(FinderKind.WARRANTS, "");
        System.out.println("Warrant form read in " + (System.nanoTime() - started) / 1_000_000 + " ms: " + form.fields().size() + " fields");
        for (FinderField field : form.fields()) {
            System.out.println("  " + field.type() + " " + field.name() + " \"" + field.label() + "\" group=\"" + field.group() + "\" preset="
                    + field.preset() + " options=" + field.options().size() + (field.options().isEmpty() ? "" : " e.g. " + field.options().get(0)
                    + (field.options().size() > 1 ? ", " + field.options().get(1) : "")));
        }
        assertTrue(form.underlyingField().isPresent(), "underlying field");
        assertTrue(form.field("PRESELECTION").map(field -> field.options().stream().anyMatch(option -> option.value().equals("CALL"))).orElse(false), "Call/Put choice");
        assertTrue(form.field("ID_GROUP_ISSUER").map(field -> field.options().size() > 10).orElse(false), "issuers");
        assertTrue(form.field("GEARING_VALUE").map(field -> field.type() == FinderField.Type.NUMBER && !field.options().isEmpty()).orElse(false), "Hebel with comparator");
        assertTrue(form.field("STRIKE_ABS").map(field -> field.type() == FinderField.Type.RANGE).orElse(false), "Basispreis range");

        Map<String, String> values = new LinkedHashMap<>();
        values.put("PRESELECTION", "CALL");
        values.put("PREDEFINED_UNDERLYING", "DAX");
        values.put("ID_GROUP_ISSUER", "53881");
        values.put("GEARING_COMPARATOR", "gt");
        values.put("GEARING_VALUE", "10");
        FinderQuery query = new FinderQuery(FinderKind.WARRANTS, "", values, 1, "STRIKE_ABS:DESCENDING");
        started = System.nanoTime();
        FinderResultPage first = finder.search(query);
        System.out.println("Search in " + (System.nanoTime() - started) / 1_000_000 + " ms: " + first.summary() + " | hits=" + first.hits().size()
                + " total=" + first.totalHits() + " pages=" + first.pageCount() + " error=" + first.error());
        System.out.println("Columns: " + first.columns());
        System.out.println("Sort keys: " + first.sortKeys());
        first.hits().stream().limit(3).forEach(hit -> System.out.println("  " + hit.isin() + " " + hit.wkn() + " " + hit.cells()));
        assertNull(first.error(), first.error());
        assertFalse(first.hits().isEmpty(), "hits on page one");
        assertTrue(first.hits().stream().allMatch(hit -> hit.isin().matches("[A-Z]{2}[A-Z0-9]{10}")), "ISIN per row");
        assertTrue(first.hits().stream().allMatch(hit -> !hit.wkn().isEmpty()), "WKN per row");
        assertTrue(first.columns().stream().anyMatch(column -> column.toLowerCase().contains("basispreis")), "Basispreis column");
        assertTrue(first.hasNext(), "more than one page");
        FinderResultPage second = finder.search(query.withPage(2));
        assertNull(second.error(), second.error());
        assertFalse(second.hits().isEmpty(), "page two has rows");
        assertNotEquals(first.hits().get(0).isin(), second.hits().get(0).isin(), "page two differs from page one");
        assertEquals(2, second.page());
    }

    @Test void readsTheCertificateFormsAndSearchesKnockOutsOnSap() {
        FinderForm all = finder.form(FinderKind.CERTIFICATES, "");
        System.out.println("Certificate types: " + all.productTypes());
        assertTrue(all.productTypes().stream().anyMatch(type -> type.value().equals("HEBEL")), "Hebel type");
        assertTrue(all.productTypes().stream().anyMatch(type -> type.value().equals("DISCOUNT")), "Discount type");
        FinderForm hebel = finder.form(FinderKind.CERTIFICATES, "HEBEL");
        System.out.println("Hebel form: " + hebel.fields().size() + " fields, action " + finder.action(FinderKind.CERTIFICATES, "HEBEL").orElse("?"));
        hebel.fields().forEach(field -> System.out.println("  " + field.type() + " " + field.name() + " \"" + field.label() + "\" group=\"" + field.group() + "\""));
        assertEquals("HEBEL", hebel.productType());
        assertTrue(hebel.field("KNOCK_OUT_ABS").map(field -> field.type() == FinderField.Type.RANGE).orElse(false), "Knock-out range");
        assertTrue(hebel.field("PRESELECTION").map(field -> field.options().stream().anyMatch(option -> option.value().equals("BULL"))).orElse(false), "Bull/Bear");
        FinderForm discount = finder.form(FinderKind.CERTIFICATES, "DISCOUNT");
        assertTrue(discount.field("CAP_ABS").isPresent(), "Discount has a cap filter the Hebel form lacks");
        assertTrue(hebel.field("CAP_ABS").isEmpty());

        List<FinderOption> underlyings = finder.underlyings(FinderKind.CERTIFICATES, "SAP");
        System.out.println("Underlyings for SAP: " + underlyings);
        FinderOption sap = underlyings.stream().filter(option -> option.label().toUpperCase().startsWith("SAP")).findFirst().orElseThrow();
        List<FinderOption> byIsin = finder.underlyings(FinderKind.CERTIFICATES, "DE0007164600");
        System.out.println("Underlyings for the ISIN: " + byIsin);

        Map<String, String> values = new LinkedHashMap<>();
        values.put(InformerDerivativeFinder.UNDERLYING_ID, sap.value());
        values.put(InformerDerivativeFinder.UNDERLYING_NAME, sap.label());
        values.put("PRESELECTION", "BULL");
        FinderResultPage page = finder.search(new FinderQuery(FinderKind.CERTIFICATES, "HEBEL", values, 1, ""));
        System.out.println("Knock-outs on SAP: " + page.summary() + " | hits=" + page.hits().size() + " total=" + page.totalHits() + " error=" + page.error());
        System.out.println("Columns: " + page.columns());
        page.hits().stream().limit(3).forEach(hit -> System.out.println("  " + hit.isin() + " " + hit.wkn() + " " + hit.cells()));
        assertNull(page.error(), page.error());
        assertFalse(page.hits().isEmpty());
        assertTrue(page.summary().contains("SAP"), "the provider confirms the underlying: " + page.summary());
        assertTrue(page.columns().stream().anyMatch(column -> column.toLowerCase().contains("knock")), "Knock Out column");
        DerivativeHit hit = page.hits().get(0);
        assertTrue(hit.url().contains("/inf/zertifikate/"), hit.url());
    }
}
