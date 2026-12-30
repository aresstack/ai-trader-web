package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.ProductQueries.Aim;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderField.Type;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the search fills into the provider's forms, whose fields it knows partly by name and partly by label only. */
class ProductQueriesTest {
    private static final LocalDate TODAY = LocalDate.parse("2026-03-02");
    private static final FinderOption UNDERLYING = new FinderOption("4711", "Demo Industrie AG");

    @Test
    void aWarrantIsLookedForNearThePriceWithEnoughTimeLeft() {
        FinderQuery query = query(ProductFamily.WARRANT, warrants(), View.RISES, "Demo Bank", "SPREAD_ASK_PCT:ASCENDING", Limits.NONE, false);
        Map<String, String> values = query.values();
        assertEquals("4711", values.get("ID_NOTATION_UNDERLYING"));
        assertEquals("CALL", values.get("PRESELECTION"));
        assertEquals("7", values.get("ID_GROUP_ISSUER"));
        assertEquals("fest", values.get("VERSION"), "the provider's own constants are sent along");
        // Held for four weeks, a warrant runs twelve at least; the last day counts from a Monday on.
        assertEquals("Range_CHOOSE_DATE", values.get("DATE_TIME_MATURITY_FROM"));
        assertEquals("25.05.2026", values.get("DATE_TIME_MATURITY_FROM_CAL"));
        double low = number(values.get("STRIKE_ABS_FROM"));
        double high = number(values.get("STRIKE_ABS_TO"));
        assertTrue(low > 80 && low < 96 && high > 100 && high < 112, low + " – " + high);
        assertEquals("SPREAD_ASK_PCT:ASCENDING", query.sort());

        Map<String, String> falling = query(ProductFamily.WARRANT, warrants(), View.FALLS, "", "", Limits.NONE, false).values();
        assertEquals("PUT", falling.get("PRESELECTION"));
        assertTrue(number(falling.get("STRIKE_ABS_FROM")) > 90 && number(falling.get("STRIKE_ABS_TO")) > 108, falling.toString());
        assertNull(falling.get("ID_GROUP_ISSUER"));
    }

    @Test
    void aPriceThatMovesALittleMostlyAsksTheSameQuestion() {
        Set<FinderQuery> asked = new HashSet<>();
        for (double price = 100; price < 101; price += 0.05) {
            asked.add(ProductQueries.query(ProductFamily.WARRANT, warrants(), UNDERLYING, new Aim(price, 0.3, expectation(View.RISES), TODAY, Limits.NONE), "", "", false).orElseThrow());
        }
        assertTrue(asked.size() <= 3, asked.size() + " questions for twenty prices within one percent");
        assertTrue(ProductQueries.grid(100, 0.025, false) <= 100 && ProductQueries.grid(100, 0.025, true) >= 100);
    }

    @Test
    void aBarrierLiesOutsideTheUsualFluctuationAndBehindTheStop() {
        Map<String, String> rising = query(ProductFamily.KNOCK_OUT, leverage(), View.RISES, "", "", Limits.NONE, false).values();
        assertEquals("BULL", rising.get("PRESELECTION"));
        assertTrue(number(rising.get("KNOCK_OUT_ABS_TO")) < 94.3, rising.toString());
        assertNull(rising.get("DATE_TIME_MATURITY_TO_CAL"), "endless products count as well");
        Map<String, String> falling = query(ProductFamily.KNOCK_OUT, leverage(), View.FALLS, "", "", Limits.NONE, false).values();
        assertEquals("BEAR", falling.get("PRESELECTION"));
        assertTrue(number(falling.get("KNOCK_OUT_ABS_FROM")) > 105.7, falling.toString());
        // A successor whose barrier is to be further away than that of the present product.
        Map<String, String> far = query(ProductFamily.KNOCK_OUT, leverage(), View.RISES, "", "", new Limits(null, null, 0.25), false).values();
        assertTrue(number(far.get("KNOCK_OUT_ABS_TO")) < 77, far.toString());
    }

    @Test
    void aSuccessorEndsLaterThanTheProductItReplaces() {
        LocalDate end = LocalDate.parse("2026-12-18");
        Map<String, String> values = query(ProductFamily.WARRANT, warrants(), View.RISES, "", "", new Limits(end, null, null), false).values();
        assertEquals("19.12.2026", values.get("DATE_TIME_MATURITY_FROM_CAL"));
        assertTrue(LocalDate.of(2027, 3, 1).isBefore(day(values.get("DATE_TIME_MATURITY_TO_CAL"))));
    }

    @Test
    void factorCertificatesAreFoundByTheirNameWhereTheFormHasNoChoiceForThem() {
        assertEquals("Faktor", query(ProductFamily.FACTOR, leverage(), View.RISES, "", "", Limits.NONE, false).values().get("SEARCH_VALUE"));
        FinderForm own = form(FinderKind.CERTIFICATES, "HEBEL", underlying(), choice("KIND", "Ausprägung", "", "TURBO_LONG:Turbo Long", "FACTOR_LONG:Faktor Long", "FACTOR_SHORT:Faktor Short"));
        assertEquals("FACTOR_SHORT", query(ProductFamily.FACTOR, own, View.FALLS, "", "", Limits.NONE, false).values().get("KIND"));
    }

    @Test
    void aFieldWithAnUnknownNameIsFoundByItsLabel() {
        FinderForm bonus = form(FinderKind.CERTIFICATES, "BONUS", underlying(), field("ABS_17", "Kursschwelle", Type.RANGE),
                choice("DATE_TIME_MATURITY_FROM", "Restlaufzeit von", "", "Range_NOW:jetzt", "Range_3M:3 Monate", "Range_1Y:1 Jahr"),
                choice("DATE_TIME_MATURITY_TO", "Restlaufzeit bis", "", "Range_3M:3 Monate", "Range_1Y:1 Jahr", "Range_2Y:2 Jahre"));
        Map<String, String> values = query(ProductFamily.BONUS, bonus, View.RISES, "", "", Limits.NONE, false).values();
        assertTrue(number(values.get("ABS_17_TO")) < 93 && number(values.get("ABS_17_FROM")) > 40, values.toString());
        // Without a field for a day the next longer span counts; nothing is shorter than four weeks.
        assertEquals("Range_NOW", values.get("DATE_TIME_MATURITY_FROM"));
        assertEquals("Range_2Y", values.get("DATE_TIME_MATURITY_TO"));
    }

    @Test
    void anIssuerIsRecognisedWithoutTheNumberOfItsProducts() {
        assertEquals("BNP Paribas", FormIssuers.name(new FinderOption("1", "BNP Paribas (190713)")));
        assertEquals("HSBC", FormIssuers.name(new FinderOption("2", "HSBC (62.960)")));
        FormFiller filler = new FormFiller(warrants());
        assertEquals(List.of("Demo Bank", "Muster Securities"), List.copyOf(FormIssuers.names(warrants()).values()));
        assertTrue(filler.issuer("demo bank") && filler.issuer("Muster") && filler.issuer(""));
        assertFalse(filler.issuer("Dem"), "half a word is no name");
        assertFalse(filler.issuer("Dritte Bank"));
    }

    @Test
    void aFormThatCannotAskForTheKindAsksNothing() {
        FinderForm bare = form(FinderKind.CERTIFICATES, "HEBEL", field("X", "Hebel", Type.NUMBER));
        assertTrue(ProductQueries.query(ProductFamily.KNOCK_OUT, bare, UNDERLYING, aim(View.RISES, Limits.NONE), "", "", false).isEmpty());
        assertTrue(ProductQueries.open(bare, UNDERLYING).isEmpty());
        assertTrue(ProductQueries.query(ProductFamily.WARRANT, warrants(), UNDERLYING, aim(View.RISES, Limits.NONE), "Dritte Bank", "", false).isEmpty());
    }

    private static FinderQuery query(ProductFamily family, FinderForm form, View view, String issuer, String sort, Limits limits, boolean wide) {
        return ProductQueries.query(family, form, UNDERLYING, aim(view, limits), issuer, sort, wide).orElseThrow();
    }

    private static Aim aim(View view, Limits limits) {
        return new Aim(100, 0.25, expectation(view), TODAY, limits);
    }

    private static Expectation expectation(View view) {
        return new Expectation(view, new BigDecimal(view == View.RISES ? "107" : view == View.FALLS ? "93" : "100"), 28, Money.eur("2000"), Money.eur("100"), new BigDecimal(view == View.FALLS ? "105" : "95"));
    }

    private static FinderForm warrants() {
        return form(FinderKind.WARRANTS, "", underlying(), new FinderField("VERSION", "", Type.HIDDEN, List.of(), "", "", "fest"),
                choice("PRESELECTION", "Vorauswahl", "", "DISCOUNT_CALL:Discount-Call", "CALL:Call", "PUT:Put"), field("STRIKE_ABS", "Basispreis", Type.RANGE),
                choice("ID_GROUP_ISSUER", "Emittent", "", ":--", "7:Demo Bank (190713)", "8:Muster Securities (12)"),
                choice("DATE_TIME_MATURITY_FROM", "Fälligkeit von", "", "Range_NOW:jetzt", "Range_CHOOSE_DATE:Eigener Zeitraum"), field("DATE_TIME_MATURITY_FROM_CAL", "", Type.DATE),
                choice("DATE_TIME_MATURITY_TO", "Fälligkeit bis", "", "Range_ENDLESS:endlos", "Range_CHOOSE_DATE:Eigener Zeitraum"), field("DATE_TIME_MATURITY_TO_CAL", "", Type.DATE));
    }

    private static FinderForm leverage() {
        return form(FinderKind.CERTIFICATES, "HEBEL", underlying(), choice("PRESELECTION", "Vorauswahl", "", "BULL:Bull", "BEAR:Bear"), field("KNOCK_OUT_ABS", "Knock-Out-Schwelle", Type.RANGE),
                field("SEARCH_VALUE", "Volltextsuche im Zertifikatnamen", Type.TEXT),
                choice("DATE_TIME_MATURITY_FROM", "Fälligkeit von", "", "Range_NOW:jetzt", "Range_CHOOSE_DATE:Eigener Zeitraum"), field("DATE_TIME_MATURITY_FROM_CAL", "", Type.DATE),
                choice("DATE_TIME_MATURITY_TO", "Fälligkeit bis", "Range_ENDLESS", "Range_ENDLESS:endlos", "Range_CHOOSE_DATE:Eigener Zeitraum"), field("DATE_TIME_MATURITY_TO_CAL", "", Type.DATE));
    }

    private static FinderForm form(FinderKind kind, String type, FinderField... fields) {
        return new FinderForm(kind, type, List.of(), List.of(fields), null, "Test", "");
    }

    private static FinderField underlying() {
        return field("ID_NOTATION_UNDERLYING", "Basiswert", Type.UNDERLYING);
    }

    private static FinderField field(String name, String label, Type type) {
        return new FinderField(name, label, type, List.of(), "", "", "");
    }

    /** @param options written as value:label */
    private static FinderField choice(String name, String label, String preset, String... options) {
        return new FinderField(name, label, Type.CHOICE, Arrays.stream(options).map(text -> new FinderOption(text.substring(0, text.indexOf(':')), text.substring(text.indexOf(':') + 1))).toList(), "", "", preset);
    }

    private static double number(String typed) {
        return Double.parseDouble(typed.replace(',', '.'));
    }

    private static LocalDate day(String typed) {
        return LocalDate.parse(typed, java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }
}
