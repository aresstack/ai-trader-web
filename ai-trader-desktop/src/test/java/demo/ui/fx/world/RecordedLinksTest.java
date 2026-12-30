package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.insight.CompanyCountries;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.insight.CountryLink;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RecordedLinksTest {
    private static final Instant ENTERED = Instant.parse("2026-12-01T10:00:00Z");
    private Instant now = Instant.parse("2026-12-30T10:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final CompanyCountries store = new CompanyCountries(new InMemoryInsightStore(), null, clock);
    private final RecordedLinks links = new RecordedLinks(() -> Optional.of(store), WorldCountries.bundled(HeadlinePlaces.bundled()), clock);

    private static CountryLink link(String subject, String country, CountryLink.Kind kind, String percent, String source) {
        return new CountryLink(subject, country, kind, percent == null ? null : new BigDecimal(percent), "", source, CountryLink.Origin.MANUAL, ENTERED);
    }

    @Test void salesAndSuppliesOfACompanyAreReadWithTheirSource() {
        store.enter(link("isin:US0378331005", "CN", CountryLink.Kind.SALES, "17", "https://www.demo.invalid/bericht.pdf"));
        store.enter(link("isin:US0378331005", "VN", CountryLink.Kind.SUPPLY, null, "Jahresbericht 2026"));
        store.enter(link("isin:US0378331005", "DE", CountryLink.Kind.SITE, null, "Jahresbericht 2026"));
        store.enter(link("instrument:123", "CN", CountryLink.Kind.SALES, "5", "ohne ISIN"));

        List<Exposure> found = links.apply("US0378331005");
        assertEquals(2, found.size(), found.toString());
        Exposure sales = found.stream().filter(exposure -> !exposure.supply()).findFirst().orElseThrow();
        assertEquals("CN", sales.country());
        assertEquals(17, sales.percent());
        assertEquals("demo.invalid (eingetragen 01.12.2026)", sales.source().describe());
        assertEquals("https://www.demo.invalid/bericht.pdf", sales.source().url());
        Exposure supply = found.stream().filter(Exposure::supply).findFirst().orElseThrow();
        assertEquals("Jahresbericht 2026 (eingetragen 01.12.2026)", supply.source().describe());
        assertEquals("", supply.source().url());
        assertEquals(List.of(), links.apply("DE0007164600"));
    }

    @Test void aNewEntryCountsAfterAMinuteAtTheLatest() {
        assertEquals(List.of(), links.apply("US0378331005"));
        store.enter(link("isin:US0378331005", "CN", CountryLink.Kind.SALES, "17", "Jahresbericht"));

        now = now.plusSeconds(61);
        assertEquals(1, links.apply("US0378331005").size());
    }
}
