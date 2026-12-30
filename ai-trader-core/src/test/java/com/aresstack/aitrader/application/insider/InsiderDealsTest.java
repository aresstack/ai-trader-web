package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.list.ListOrder;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.GRANT;
import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.OPTION_EXERCISE;
import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.OTHER;
import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.PLANNED_SALE;
import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.PURCHASE;
import static com.aresstack.aitrader.domain.insider.InsiderTransactionType.SALE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The report lines of invented insiders become deals, a sentence and a list that can be sorted. */
class InsiderDealsTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    /** One line of a report, filled in only as far as a test needs it. */
    private record Line(String filing, int number, String person, String id, InsiderTransactionType type, String code, int daysAgo, String shares, String price, String after, boolean derivative) {
        static Line of(String filing, String person, InsiderTransactionType type, int daysAgo) {
            return new Line(filing, 1, person, "", type, "", daysAgo, "100", "10", null, false);
        }

        Line number(int next) {
            return new Line(filing, next, person, id, type, code, daysAgo, shares, price, after, derivative);
        }

        Line id(String next) {
            return new Line(filing, number, person, next, type, code, daysAgo, shares, price, after, derivative);
        }

        Line code(String next) {
            return new Line(filing, number, person, id, type, next, daysAgo, shares, price, after, derivative);
        }

        Line trade(String count, String each) {
            return new Line(filing, number, person, id, type, code, daysAgo, count, each, after, derivative);
        }

        Line after(String next) {
            return new Line(filing, number, person, id, type, code, daysAgo, shares, price, next, derivative);
        }

        Line options() {
            return new Line(filing, number, person, id, type, code, daysAgo, shares, price, after, true);
        }

        InsiderTransaction transaction() {
            LocalDate day = TODAY.minusDays(daysAgo);
            return new InsiderTransaction(filing, number, "DEMO", person, id, "Director", type, code, shares == null ? null : new BigDecimal(shares),
                    price == null ? null : new BigDecimal(price), null, "USD", after == null ? null : new BigDecimal(after), day,
                    day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(), "", false, null, derivative);
        }
    }

    private static InsiderDeals deals(Line... lines) {
        return InsiderDeals.of(new InsiderLedger(List.of(lines).stream().map(Line::transaction).toList()).records(), TODAY);
    }

    private static String text(InsiderDeals deals, InsiderPeriod period) {
        return deals.tally(period.from(TODAY), period.span()).text();
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> expected + " statt " + actual);
    }

    // ── Deals ─────────────────────────────────────────────────

    @Test void theLinesOfOneOrderAreOneDealAtTheAveragePrice() {
        Line sale = Line.of("F1", "Test A", SALE, 10);
        InsiderDeals deals = deals(sale.trade("100", "10").after("900"), sale.number(2).trade("300", "12").after("600"),
                Line.of("F1", "Test A", OTHER, 10).number(3).code("F").trade("50", "12").after("550"), Line.of("F2", "Test B", SALE, 11).trade("10", "11").after("0"));
        assertEquals(List.of("F1#1", "F1#3", "F2#1"), deals.all().stream().map(InsiderDeal::id).toList(), "another kind and another report are deals of their own");
        InsiderDeal joined = deals.all().getFirst();
        assertEquals(2, joined.parts().size());
        same("400", joined.shares());
        same("4600", joined.value());
        same("11.5", joined.price());
        assertEquals(-40, joined.change().orElseThrow(), 0.001, "400 of 1.000 are gone");
        assertEquals(-100, deals.all().getLast().change().orElseThrow(), 0.001, "everything sold");
        assertTrue(deals.all().get(1).change().isEmpty(), "shares kept back for taxes are no decision of the person");
    }

    @Test void whatAReportLeavesOutIsNotGuessed() {
        Line buy = Line.of("F1", "Test A", PURCHASE, 10);
        InsiderDeal gap = deals(buy.trade("100", "10").after("100"), buy.number(2).trade("100", null).after("5000")).all().getFirst();
        assertNull(gap.value());
        assertNull(gap.price(), "the price of one part is not the price of all");
        same("200", gap.shares());
        assertTrue(gap.change().isEmpty(), "holdings that do not follow from one another are held in different ways");
        assertTrue(deals(buy.trade("100", "10").after("100")).all().getFirst().change().isEmpty(), "before that there was nothing to compare with");
        InsiderDeal given = deals(Line.of("F1", "Test A", GRANT, 10).trade("100", "0")).all().getFirst();
        assertNull(given.price(), "nothing was paid");
        InsiderTransaction dayless = new InsiderTransaction("F9", 1, "DEMO", "Test A", "", "", SALE, "S", null, null, null, "USD", null, null,
                TODAY.atStartOfDay(ZoneOffset.UTC).toInstant(), "", false, null, false);
        assertEquals(TODAY.minusDays(1), InsiderDeals.of(new InsiderLedger(List.of(dayless)).records(), TODAY).all().getFirst().day(), "midnight in London is the evening before in New York");
    }

    @Test void anExerciseIsCountedOnceThoughItIsReportedTwice() {
        Line exercise = Line.of("F1", "Test A", OPTION_EXERCISE, 5).code("M");
        InsiderDeals deals = deals(exercise.trade("100", "2"), exercise.number(2).trade("100", null).options(), Line.of("F2", "Test B", OPTION_EXERCISE, 6).code("X").options());
        assertEquals(List.of("F1#1", "F2#1"), deals.all().stream().map(InsiderDeal::id).toList(), "the shares stand for it, unless only the options are named");
    }

    // ── Announced sales ───────────────────────────────────────

    @Test void anAnnouncedSaleCountsUntilItIsDone() {
        Line notice = Line.of("N1", "Anna M. Demo", PLANNED_SALE, 20).code("Form 144");
        Line done = Line.of("F1", "DEMO ANNA M", SALE, 19).id("4711");
        assertTrue(deals(notice).ahead(deals(notice).all().getFirst()));
        InsiderDeals sold = deals(notice, done);
        assertFalse(sold.ahead(sold.all().getLast()), "the same person has sold since, though the other report writes the name differently");
        InsiderDeals another = deals(notice, Line.of("F1", "MUSTER ANNA", SALE, 19));
        assertTrue(another.ahead(another.all().getLast()), "one word in common is another person");
        InsiderDeals before = deals(notice, Line.of("F1", "DEMO ANNA M", SALE, 21));
        assertTrue(before.ahead(before.all().getFirst()), "a sale from before is not the one announced");
        InsiderDeals old = deals(Line.of("N1", "Anna M. Demo", PLANNED_SALE, 91));
        assertFalse(old.ahead(old.all().getFirst()), "after ninety days it is no longer valid");
    }

    @Test void othersOfTheSamePerson() {
        InsiderDeals deals = deals(Line.of("F1", "DEMO ANNA M", SALE, 5).id("1"), Line.of("F2", "DEMO ANNA M", GRANT, 50).id("1"), Line.of("N1", "Anna Demo Jr.", PLANNED_SALE, 6),
                Line.of("F3", "Demo Anna", SALE, 7).id("2"));
        assertEquals(List.of("N1#1", "F2#1"), deals.others(deals.all().getFirst()).stream().map(InsiderDeal::id).toList(), "with an id on both sides the names do not matter");
    }

    // ── The sentence ──────────────────────────────────────────

    @Test void thePeriodIsOneSentence() {
        Line buyA = Line.of("F1", "Test Anna", PURCHASE, 10).trade("100000", "10"), againA = Line.of("F2", "Test Anna", PURCHASE, 40).trade("20000", "10"),
                buyB = Line.of("F3", "Test Bernd", PURCHASE, 20).trade("30000", "10"), sellC = Line.of("F4", "Test Carla", SALE, 5).trade("12345", "10"),
                notice = Line.of("N5", "Carla Test", PLANNED_SALE, 1), small = Line.of("F6", "Test David", SALE, 3).trade("123", "10.55");
        assertEquals("In 90 Tagen haben 2 Insider für zusammen 1,5 Mio. $ gekauft, einer hat für 123.000 $ verkauft", text(deals(buyA, againA, buyB, sellC), InsiderPeriod.QUARTER));
        assertEquals("In 30 Tagen haben 2 Insider für zusammen 1,3 Mio. $ gekauft, 2 haben für zusammen 125.000 $ verkauft", text(deals(buyA, againA, buyB, sellC, small), InsiderPeriod.MONTH));
        assertEquals("In einem Jahr hat ein Insider für 1 Mio. $ gekauft, niemand hat verkauft", text(deals(buyA), InsiderPeriod.YEAR));
        assertEquals("Bisher hat ein Insider für 1.298 $ verkauft, niemand hat gekauft. Ein Verkauf ist angekündigt", text(deals(small, notice), InsiderPeriod.ALL));
        assertEquals("In 30 Tagen hat kein Insider gekauft oder verkauft. Ein Verkauf ist angekündigt", text(deals(notice), InsiderPeriod.MONTH));
        assertEquals("In 30 Tagen hat kein Insider gekauft oder verkauft", text(deals(againA), InsiderPeriod.MONTH), "forty days ago is before the period");
        assertEquals("In 90 Tagen haben 2 Insider verkauft, niemand hat gekauft", text(deals(sellC, Line.of("F7", "Test Erik", SALE, 5).trade("5", null)), InsiderPeriod.QUARTER),
                "no sum where one of them is not known");
        assertTrue(deals(Line.of("F8", "Test Anna", GRANT, 5), Line.of("F9", "Test Anna", PURCHASE, 5).options()).tally(LocalDate.MIN, "").isEmpty(), "pay and options are no purchase");
    }

    // ── The list ──────────────────────────────────────────────

    private static DailyBar bar(int daysAgo, String close) {
        BigDecimal price = new BigDecimal(close);
        return new DailyBar(TODAY.minusDays(daysAgo), price, price, price, price, BigDecimal.ONE);
    }

    @Test void theMoveSinceIsMeasuredFromTheCloseOfThatDay() {
        List<DailyBar> bars = List.of(bar(30, "80"), bar(12, "100"), bar(9, "110"), bar(1, "118"));
        InsiderDeals deals = deals(Line.of("F1", "Test A", SALE, 0), Line.of("F2", "Test A", SALE, 9), Line.of("F3", "Test A", PURCHASE, 10).trade("5", "1000"), Line.of("F4", "Test A", GRANT, 31),
                Line.of("N1", "Test A", PLANNED_SALE, 0));
        List<InsiderRow> rows = InsiderRow.of(deals, bars, new BigDecimal("120"));
        assertEquals(List.of("F1#1", "N1#1", "F2#1", "F3#1", "F4#1"), rows.stream().map(row -> row.deal().id()).toList());
        assertNull(rows.get(0).since(), "nothing lies behind a deal of today");
        assertEquals(9.1, rows.get(2).since(), "rounded, so that a row does not change with every price");
        assertEquals(20, rows.get(3).since(), "a day without trading counts from the close before; what the report calls the price does not matter, a split may lie between");
        assertNull(rows.get(4).since(), "no price is known from before");
        assertNull(InsiderRow.of(deals, bars, null).get(2).since());
        assertNull(InsiderRow.of(deals, List.of(), BigDecimal.TEN).get(2).since());
    }

    @Test void whichReportsAreShown() {
        InsiderDeals deals = deals(Line.of("F1", "Test A", PURCHASE, 1), Line.of("F2", "Test B", SALE, 2), Line.of("F3", "Test B", GRANT, 3), Line.of("F4", "Test A", PURCHASE, 4).options(),
                Line.of("N1", "Test C", PLANNED_SALE, 5), Line.of("N2", "Test B", PLANNED_SALE, 6));
        List<InsiderRow> rows = InsiderRow.of(deals, List.of(), null);
        assertEquals(List.of("F1#1", "F2#1", "N1#1"), ids(rows, InsiderChoice.TRADES), "an announcement whose sale is reported would be the same thing twice");
        assertEquals(List.of("F1#1"), ids(rows, InsiderChoice.PURCHASES));
        assertEquals(6, ids(rows, InsiderChoice.ALL).size());
    }

    private static List<String> ids(List<InsiderRow> rows, InsiderChoice choice) {
        return rows.stream().filter(choice::takes).map(row -> row.deal().id()).toList();
    }

    @Test void everyColumnSortsBothWaysAndWhatIsMissingStaysAtTheEnd() {
        InsiderDeals deals = deals(Line.of("F1", "Cem Test", SALE, 1).trade("5", "30"), Line.of("F2", "Ada Test", PURCHASE, 2).trade("9", "10"), Line.of("F3", "Bob Test", GRANT, 3).trade("7", null),
                Line.of("F4", "Dora Test", InsiderTransactionType.UNKNOWN, 4).trade(null, null));
        List<InsiderRow> rows = InsiderRow.of(deals, List.of(), null);
        assertEquals("Cem Ada Bob Dora", sorted(rows, InsiderColumn.DATE, false));
        assertEquals("Dora Bob Ada Cem", sorted(rows, InsiderColumn.DATE, true));
        assertEquals("Ada Bob Cem Dora", sorted(rows, InsiderColumn.PERSON, false));
        assertEquals("Ada Cem Bob Dora", sorted(rows, InsiderColumn.KIND, false));
        assertEquals("Bob Cem Ada Dora", sorted(rows, InsiderColumn.KIND, true));
        assertEquals("Ada Bob Cem Dora", sorted(rows, InsiderColumn.SHARES, false));
        assertEquals("Cem Ada Bob Dora", sorted(rows, InsiderColumn.PRICE, false));
        assertEquals("Ada Cem Bob Dora", sorted(rows, InsiderColumn.VALUE, true));
        assertEquals("Cem Ada Bob Dora", sorted(rows, InsiderColumn.SINCE, true), "without any price the newest comes first");
        for (InsiderColumn column : InsiderColumn.values()) {
            ListOrder<InsiderRow, InsiderColumn> order = new ListOrder<>(column, true);
            assertEquals(order, InsiderColumn.order(order.key()));
        }
        assertEquals(InsiderColumn.USUAL, InsiderColumn.order("kaputt"));
    }

    private static String sorted(List<InsiderRow> rows, InsiderColumn column, boolean reversed) {
        List<InsiderRow> shuffled = new ArrayList<>(rows.reversed());
        return String.join(" ", InsiderColumn.sorted(shuffled, new ListOrder<>(column, reversed)).stream().map(row -> row.deal().line().person().split(" ")[0]).toList());
    }

    // ── Plain words ───────────────────────────────────────────

    @Test void kindsAreSaidInPlainWords() {
        assertEquals("Kauf", kind(Line.of("F", "A", PURCHASE, 1)));
        assertEquals("Optionen gekauft", kind(Line.of("F", "A", PURCHASE, 1).options()));
        assertEquals("Aktien erhalten", kind(Line.of("F", "A", GRANT, 1)));
        assertEquals("Optionen erhalten", kind(Line.of("F", "A", GRANT, 1).options()));
        assertEquals("Steuern bezahlt", kind(Line.of("F", "A", OTHER, 1).code("f")));
        assertEquals("Anderer Vorgang", kind(Line.of("F", "A", OTHER, 1).code("K")));
        InsiderTransaction unknown = Line.of("F", "A", InsiderTransactionType.UNKNOWN, 1).code("Q").transaction();
        assertEquals("Unklar", InsiderWords.kind(unknown));
        assertTrue(InsiderWords.meaning(unknown).contains("„Q“"), "what is not known is shown as it was delivered");
        for (InsiderTransactionType type : InsiderTransactionType.values()) assertFalse(InsiderWords.meaning(Line.of("F", "A", type, 1).transaction()).isBlank(), type.name());
    }

    private static String kind(Line line) {
        return InsiderWords.kind(line.transaction());
    }

    @Test void functionsBecomeGermanAndUnknownOnesStay() {
        assertEquals("Verwaltungsrat", InsiderWords.function("Director"));
        assertEquals("Vorstandsvorsitz, Verwaltungsrat", InsiderWords.function("Director, President and CEO"));
        assertEquals("Finanzvorstand", InsiderWords.function("EVP, Chief Financial Officer"));
        assertEquals("Führungskraft", InsiderWords.function("SVP, North America"));
        assertEquals("Führungskraft", InsiderWords.function("See Remarks"));
        assertEquals("Großaktionär", InsiderWords.function("10% Owner"));
        assertEquals("Verwaltungsrat, Großaktionär", InsiderWords.function("Director, 10% Owner"));
        assertEquals("Vorsitz Verwaltungsrat", InsiderWords.function("Director, Executive Chairman"));
        assertEquals("Der Firma verbunden", InsiderWords.function("Affiliate"));
        assertEquals("Aufsichtsrätin", InsiderWords.function("Aufsichtsrätin"));
        assertEquals("", InsiderWords.function(null));
        assertEquals("Führungskraft", InsiderWords.function("Managing Director, Vice President"), "a director within an office is no seat on the board");
    }

    @Test void namesNoLongerShout() {
        assertEquals("Muster Erika M", InsiderWords.person("MUSTER ERIKA M"));
        assertEquals("O'Demo Jean-Paul II", InsiderWords.person("O'DEMO JEAN-PAUL II"));
        assertEquals("Demo Capital LLC / Muster Erika", InsiderWords.person("DEMO CAPITAL LLC / Muster Erika"));
        assertEquals("Demo, Anna", InsiderWords.person("Demo, Anna"), "a readable name stays as it is");
    }

    @Test void whatIsLeftOutIsNamed() {
        InsiderDeals deals = deals(Line.of("F1", "Test A", PURCHASE, 1), Line.of("F2", "Test B", GRANT, 3), Line.of("F3", "Test C", OTHER, 4).code("F"), Line.of("F4", "Test B", OTHER, 5).code("F"),
                Line.of("F5", "Test B", OPTION_EXERCISE, 6), Line.of("F6", "Test D", OTHER, 7).code("G"), Line.of("F7", "Test D", GRANT, 200));
        List<InsiderRow> rows = InsiderRow.of(deals, List.of(), null);
        InsiderList list = InsiderList.of(rows, InsiderPeriod.QUARTER, InsiderChoice.TRADES, InsiderColumn.USUAL, TODAY);
        assertEquals(List.of("F1#1"), list.shown().stream().map(row -> row.deal().id()).toList());
        assertEquals("5 weitere Meldungen: Steuern bezahlt, Aktien erhalten, Geschenk und anderes", list.restText(), "the most frequent first, and what is older belongs to another period");
        assertEquals("1 weitere Meldung: Aktien erhalten", InsiderList.of(rows.subList(0, 2), InsiderPeriod.QUARTER, InsiderChoice.TRADES, InsiderColumn.USUAL, TODAY).restText());
        assertEquals("", InsiderList.of(rows, InsiderPeriod.ALL, InsiderChoice.ALL, InsiderColumn.USUAL, TODAY).restText());
    }

    @Test void aLongerPeriodIsOfferedWhereItHasMoreToShow() {
        List<InsiderRow> rows = InsiderRow.of(deals(Line.of("F1", "Test A", GRANT, 45), Line.of("F2", "Test A", SALE, 200), Line.of("F3", "Test A", PURCHASE, 400)), List.of(), null);
        assertEquals(Optional.of(InsiderPeriod.YEAR), wider(rows, InsiderPeriod.MONTH, InsiderChoice.TRADES), "the grant within 90 days is no trade");
        assertEquals(Optional.of(InsiderPeriod.QUARTER), wider(rows, InsiderPeriod.MONTH, InsiderChoice.ALL));
        assertEquals(Optional.of(InsiderPeriod.ALL), wider(rows, InsiderPeriod.MONTH, InsiderChoice.PURCHASES));
        assertEquals(Optional.empty(), wider(rows, InsiderPeriod.ALL, InsiderChoice.ALL));
        assertEquals(Optional.empty(), wider(rows.subList(0, 1), InsiderPeriod.MONTH, InsiderChoice.PURCHASES));
    }

    private static Optional<InsiderPeriod> wider(List<InsiderRow> rows, InsiderPeriod period, InsiderChoice choice) {
        return InsiderList.of(rows, period, choice, InsiderColumn.USUAL, TODAY).wider();
    }

    @Test void nobodyKnowsYetWhatAnAnnouncedSaleWillBring() {
        InsiderDeal announced = deals(Line.of("N1", "Test A", PLANNED_SALE, 1)).all().getFirst();
        assertNull(announced.price());
        assertEquals(0, new BigDecimal("1000").compareTo(announced.value()));
    }
}
