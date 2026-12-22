package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRow;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Several screener providers side by side: every profile runs at the provider it belongs to. */
class ScreenersProvidersTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2031-03-10T21:30:00Z"), ZoneOffset.UTC);

    /** A provider that answers every run with one row named after itself. */
    private record Provider(String provider, boolean adopts) implements ScreenerPort {
        @Override public String providerName() { return "Anbieter " + provider; }
        @Override public List<ScreenerProfile> presets() {
            return List.of(new ScreenerProfile(provider + "-preset", "Vorgabe " + provider, provider, List.of("f1"), "", ""));
        }
        @Override public ScreenerProfile profileFromLink(String id, String name, String link) {
            return new ScreenerProfile(id, name, provider, List.of(link), "", "");
        }
        @Override public ScreenerProfile adopt(String id, String name, ScreenerProfile other) {
            if (!adopts) return ScreenerPort.super.adopt(id, name, other);
            return new ScreenerProfile(id, name, provider, other.filters(), "", other.order());
        }
        @Override public Description describe(ScreenerProfile profile) { return new Description(profile.filters(), "", "", ""); }
        @Override public String link(ScreenerProfile profile) { return "https://example.invalid/" + provider; }
        @Override public boolean directAccess() { return true; }
        @Override public ScreenerTable fetch(ScreenerProfile profile) {
            ScreenerRow row = new ScreenerRow(1, provider.toUpperCase(), "", "", null, Map.of());
            return new ScreenerTable(List.of("Ticker"), List.of(row), 1, true, false, ScreenerTable.Access.DIRECT, "", List.of());
        }
        @Override public ScreenerTable read(ScreenerProfile profile, String copiedText) { throw new ScreenerException("nicht vorgesehen"); }
    }

    @Test void everyProviderBringsItsPresetsAndRunsItsOwnProfiles() {
        InMemoryScreenerStore store = new InMemoryScreenerStore();
        Screeners screeners = new Screeners(List.of(new Provider("eins", false), new Provider("zwei", true)), store, CLOCK);
        assertEquals(List.of("eins-preset", "zwei-preset"), screeners.profiles().stream().map(ScreenerProfile::id).toList());
        ScreenerProfile second = screeners.profile("zwei-preset").orElseThrow();
        assertEquals("zwei", screeners.port(second).provider());
        assertEquals("ZWEI", screeners.refresh(second).current().orElseThrow().rows().get(0).symbol());
        assertEquals("EINS", screeners.refresh(screeners.profile("eins-preset").orElseThrow()).current().orElseThrow().rows().get(0).symbol());
        assertEquals("eins", screeners.port().provider(), "the first provider stays the default");
    }

    @Test void aProviderAddedLaterBringsItsPresetsToAnExistingInstallation() {
        InMemoryScreenerStore store = new InMemoryScreenerStore();
        Screeners before = new Screeners(new Provider("eins", false), store, CLOCK);
        before.createFrom(before.profiles().get(0), "Eigenes", List.of("f2"));
        Screeners after = new Screeners(List.of(new Provider("eins", false), new Provider("zwei", true)), store, CLOCK);
        assertEquals(List.of("Vorgabe eins", "Eigenes", "Vorgabe zwei"), after.profiles().stream().map(ScreenerProfile::name).toList());
        // Stored once: a new start does not add it a second time.
        assertEquals(3, new Screeners(List.of(new Provider("eins", false), new Provider("zwei", true)), store, CLOCK).profiles().size());
    }

    @Test void aProfileCanBeTakenOverByAnotherProvider() {
        Screeners screeners = new Screeners(List.of(new Provider("eins", false), new Provider("zwei", true)), new InMemoryScreenerStore(), CLOCK);
        ScreenerProfile source = screeners.profile("eins-preset").orElseThrow();
        ScreenerProfile copy = screeners.createFor("zwei", source, "Kopie");
        assertEquals("zwei", copy.provider());
        assertEquals(source.filters(), copy.filters());
        assertNotEquals(source.id(), copy.id());
        assertThrows(IllegalArgumentException.class, () -> screeners.createFor("eins", copy, "Zurück"));
        assertThrows(IllegalArgumentException.class, () -> screeners.createFor("drei", copy, "Unbekannt"));
        assertEquals(3, screeners.profiles().size(), "a refused take-over stores nothing");
    }

    @Test void anIsinStandingInForAMissingSymbolIsNoTicker() {
        Screeners screeners = new Screeners(List.of(new Provider("eins", false)), new InMemoryScreenerStore(), CLOCK);
        // A computed row without a broker symbol is listed under its ISIN.
        screeners.assign(new com.aresstack.aitrader.domain.research.screener.SymbolLink("US0000000A11|NYSE", "i-a", "Alphatest Corp",
                "US0000000A11", "", com.aresstack.aitrader.domain.research.screener.SymbolLink.Origin.INDEX));
        assertTrue(screeners.symbolOf("i-a", "US0000000A11").isEmpty());
        // A ticker from another run of the same security is still found.
        screeners.assign(new com.aresstack.aitrader.domain.research.screener.SymbolLink("AAAT|", "i-a", "Alphatest Corp",
                "US0000000A11", "", com.aresstack.aitrader.domain.research.screener.SymbolLink.Origin.INDEX));
        assertEquals("AAAT", screeners.symbolOf("i-a", "US0000000A11").orElseThrow());
    }

    @Test void aProfileOfAProviderThatIsNotInstalledFallsBackToTheDefault() {
        Screeners screeners = new Screeners(List.of(new Provider("eins", false)), new InMemoryScreenerStore(), CLOCK);
        ScreenerProfile foreign = new ScreenerProfile("x", "Fremd", "weg", List.of("f1"), "", "");
        assertEquals("eins", screeners.port(foreign).provider());
    }
}
