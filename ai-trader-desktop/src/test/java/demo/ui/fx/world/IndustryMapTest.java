package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.CaseMoves;
import com.aresstack.aitrader.application.impact.CasePrices;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.CountryIndustries;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.impact.WorldImpact.Own;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import demo.ui.fx.ui.IndustryIcons;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the globe says about industries: colours, signs, the words under the pointer and the card of a country. */
class IndustryMapTest {
    private static final Industries INDUSTRIES = Industries.bundled();
    private static final Companies COMPANIES = Companies.bundled(INDUSTRIES);
    private static final CountryIndustries WORLD = CountryIndustries.bundled(COMPANIES, new StockSectors());
    private static final Instant NOW = Instant.parse("2026-12-30T17:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);

    private final IndustryMap map = new IndustryMap(WORLD, firm -> true, () -> TODAY);

    private static IndustryChoice industry(String words) {
        return IndustryGroups.bundled().named(words).orElseThrow();
    }

    /** Every share stood at 100 yesterday and stands at 102 today. */
    private static CaseMoves.Reaction prices() {
        long[] days = {TODAY.minusDays(1).toEpochDay(), TODAY.toEpochDay()};
        return new CaseMoves(company -> Optional.of(new CasePrices.Closes("EUR", days, new double[] {100, 102})), COMPANIES,
                Clock.fixed(NOW, ZoneOffset.UTC)).since(NOW, List.of());
    }

    private static List<String> headings(List<CountryCard.Section> sections) {
        return sections.stream().map(CountryCard.Section::heading).toList();
    }

    private static <L> List<L> lines(CountryCard.Section section, Class<L> type) {
        return section.lines().stream().filter(type::isInstance).map(type::cast).toList();
    }

    // ── The map ─────────────────────────────────────────────────

    @Test void withoutAChoiceEveryCountryCarriesTheSignsOfWhatItIsKnownFor() {
        GlobeSigns.Sign germany = map.signs().stream().filter(sign -> sign.code().equals("DE")).findFirst().orElseThrow();
        assertEquals(3, germany.icons().size());
        assertEquals(IndustryIcons.of(IndustryGroups.bundled().find("autos").orElseThrow()), germany.icons().get(0));
        assertEquals("US", map.signs().get(0).code(), "the largest market has the first choice of a place");
        assertNull(map.scale(), "nothing is coloured, so there is no scale");
        assertNull(map.colour("DE"));
        assertTrue(map.hint("DE").startsWith("Autos, "), map.hint("DE"));
    }

    @Test void aChosenIndustryColoursTheCountriesByItsWeight() {
        map.choose(industry("Halbleiter"));
        int taiwan = map.colour("TW").getGreen(), germany = map.colour("DE").getGreen();
        assertTrue(taiwan > germany, "Taiwan " + taiwan + " is brighter than Germany " + germany);
        assertNull(map.colour("DK"), "a country without a company of the industry stays plain land");
        assertEquals("share", map.scale().look());
        assertTrue(map.scale().meaning().startsWith("Halbleiter: Je heller"), map.scale().meaning());
        assertTrue(map.hint("DE").matches("Halbleiter: \\d+\u00a0% der großen Firmen"), map.hint("DE"));
        assertEquals("Halbleiter: keine der großen Firmen", map.hint("DK"));
        map.choose(null);
        assertNull(map.scale());
    }

    @Test void aCountryNobodyListsSaysSoAndIsNotEstimated() {
        assertEquals("keine Firmenliste vorhanden", map.hint("IR"));
        assertFalse(map.signs().stream().anyMatch(sign -> sign.code().equals("IR")));
        map.choose(industry("Öl"));
        assertEquals("keine Firmenliste vorhanden", map.hint("IR"));
        assertEquals(map.colour("IR"), map.colour("AF"), "both in the grey of the unknown");
        assertTrue(map.sections("IR").isEmpty());
    }

    @Test void priceMovesStandOnlyWherePricesAre() {
        map.choose(industry("Autos"));
        assertTrue(map.signs().isEmpty(), "no prices, no numbers");
        map.prices(prices());
        List<GlobeSigns.Sign> signs = map.signs();
        assertTrue(signs.stream().anyMatch(sign -> sign.code().equals("DE") && sign.text().equals("+2,0\u00a0%") && sign.look().equals("up")), signs.toString());
        assertFalse(signs.stream().anyMatch(sign -> sign.code().equals("KR")), "no prices are stored for Korean shares");
        assertTrue(map.hint("DE").endsWith(", heute +2,0\u00a0%"), map.hint("DE"));
        assertFalse(map.hint("KR").contains("heute"), map.hint("KR"));
    }

    // ── The card of a country ───────────────────────────────────

    @Test void theCardShowsIndustriesAndTheLargestCompanies() {
        List<CountryCard.Section> card = map.sections("DE");
        assertEquals(List.of("Branchen", "Große Firmen"), headings(card));
        List<CountryCard.Bar> bars = lines(card.get(0), CountryCard.Bar.class);
        assertEquals(6, bars.size());
        assertEquals(1, bars.stream().mapToDouble(CountryCard.Bar::fill).max().orElse(0), 1e-9, "the largest fills its track");
        assertTrue(bars.stream().anyMatch(bar -> bar.text().equals("Autos") && bar.strong()), "Germany is known for its cars");
        CountryCard.Row rest = lines(card.get(0), CountryCard.Row.class).get(0);
        assertTrue(rest.text().matches("und \\d+ weitere, zusammen \\d+\u00a0%"), rest.text());
        map.more(rest.id());
        assertTrue(lines(map.sections("DE").get(0), CountryCard.Bar.class).size() > 15);
        List<CountryCard.Share> firms = lines(card.get(1), CountryCard.Share.class);
        assertEquals("SAP", firms.get(0).name());
        assertEquals(8, firms.size());
        // The others are a click away, of a long list the first forty.
        CountryCard.Row more = lines(card.get(1), CountryCard.Row.class).get(0);
        map.more(more.id());
        CountryCard.Section all = map.sections("DE").get(1);
        assertEquals(40, lines(all, CountryCard.Share.class).size());
        assertEquals("nur die größten", lines(all, CountryCard.Row.class).get(0).text());
        map.more(more.id());
        assertEquals(card.get(1), map.sections("DE").get(1));
    }

    @Test void theUsersOwnSharesComeFirst() {
        Company small = COMPANIES.all().stream().filter(company -> company.home().equals("DE") && company.size() == 3).findFirst().orElseThrow();
        Company outside = COMPANIES.outside("DE000DEMO001", "Demo Klein", "Fahrzeugbau");
        map.own(List.of(new Own(small, true, false), new Own(outside, false, true)));
        assertEquals(List.of("Branchen", "Deine Werte", "Große Firmen"), headings(map.sections("DE")));
        CountryCard.Section mine = map.sections("DE").get(1);
        assertFalse(lines(map.sections("DE").get(2), CountryCard.Share.class).stream().anyMatch(line -> line.name().equals(small.name())), "named once");
        assertEquals(2, mine.lines().size());
        assertFalse(headings(map.sections("FR")).contains("Deine Werte"));
        CountryCard.Share line = lines(mine, CountryCard.Share.class).get(1);
        assertEquals("Demo Klein", line.name());
        assertEquals("DE000DEMO001", map.firm(line.id()).orElseThrow().isin(), "a share outside the lists is found as well");
    }

    @Test void withAChoiceTheCardBeginsWithItsCompanies() {
        map.choose(industry("Autos"));
        map.prices(prices());
        List<CountryCard.Section> card = map.sections("DE");
        assertTrue(card.get(0).heading().matches("Autos · \\d+\u00a0% der großen Firmen"), card.get(0).heading());
        assertTrue(card.get(0).about().contains("Im Durchschnitt aller Länder"), card.get(0).about());
        assertEquals("Im Schnitt +2,0\u00a0% heute", lines(card.get(0), CountryCard.Row.class).get(0).text());
        CountryCard.Share first = lines(card.get(0), CountryCard.Share.class).get(0);
        assertEquals(1, first.direction());
        assertEquals("+2,0\u00a0%", first.move());
        CountryCard.Bar cars = lines(card.get(1), CountryCard.Bar.class).stream().filter(CountryCard.Bar::strong).findFirst().orElseThrow();
        assertEquals("Autos", cars.text());
        assertEquals(IndustryMap.INDUSTRY, cars.id(), "a click on the chosen one leads back to all");
        CountryCard.Section none = map.sections("LU").isEmpty() ? null : map.sections("LU").get(0);
        if (none != null) assertEquals("Autos", none.heading());
    }

    @Test void aCompanyThatCannotBeOpenedIsNoLink() {
        IndustryMap demo = new IndustryMap(WORLD, firm -> false, () -> TODAY);
        assertTrue(lines(demo.sections("JP").get(1), CountryCard.Share.class).stream().allMatch(firm -> firm.id().isEmpty()));
        CountryCard.Share toyota = lines(map.sections("JP").get(1), CountryCard.Share.class).get(0);
        CountryIndustries.Firm firm = map.firm(toyota.id()).orElseThrow();
        map.remark(firm, "wird gesucht …");
        assertEquals("wird gesucht …", lines(map.sections("JP").get(1), CountryCard.Share.class).get(0).detail());
        map.remark(firm, "");
        assertEquals(toyota, lines(map.sections("JP").get(1), CountryCard.Share.class).get(0));
    }

    @Test void smallSharesAreNotWrittenAsZero() {
        assertEquals("unter 1\u00a0%", IndustryMap.percent(0.4));
        assertEquals("0\u00a0%", IndustryMap.percent(0));
        assertEquals("12\u00a0%", IndustryMap.percent(12.4));
    }
}
