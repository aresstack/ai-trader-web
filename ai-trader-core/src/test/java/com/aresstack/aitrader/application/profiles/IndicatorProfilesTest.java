package com.aresstack.aitrader.application.profiles;

import com.aresstack.aitrader.application.port.IndicatorProfileStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class IndicatorProfilesTest {
    private static final OverlaySpec SMA = new OverlaySpec("SMA", Map.of("period", "50.0"));
    private static final OverlaySpec RSI = new OverlaySpec("RSI", Map.of("period", "14.0"));
    private static final OverlaySpec MACD = new OverlaySpec("MACD", Map.of("fast", "12.0", "slow", "26.0", "signal", "9.0"));

    private final AtomicReference<IndicatorProfileSet> stored = new AtomicReference<>(IndicatorProfileSet.empty());
    private final IndicatorProfileStore store = new IndicatorProfileStore() {
        @Override public IndicatorProfileSet load() { return stored.get(); }
        @Override public void save(IndicatorProfileSet profiles) { stored.set(profiles); }
    };

    @Test void createRenameDuplicateUpdateAndDeletePersistEveryStep() {
        IndicatorProfiles profiles = new IndicatorProfiles(store);
        IndicatorProfile trend = profiles.create("  Trend  ", List.of(SMA, MACD));
        assertEquals("Trend", trend.name(), "name trimmed");
        assertEquals(List.of(SMA, MACD), stored.get().profiles().get(0).indicators(), "order kept");

        IndicatorProfile copy = profiles.duplicate(trend.id());
        assertEquals("Trend (Kopie)", copy.name());
        assertNotEquals(trend.id(), copy.id());
        IndicatorProfile other = profiles.create("Oszillatoren", List.of(RSI));
        assertEquals(List.of("Trend", "Trend (Kopie)", "Oszillatoren"),
                stored.get().profiles().stream().map(IndicatorProfile::name).toList(), "copy sits after its original");

        profiles.rename(copy.id(), "Swing");
        profiles.update(copy.id(), List.of(RSI, SMA));
        IndicatorProfile swing = new IndicatorProfiles(store).find(copy.id()).orElseThrow();
        assertEquals("Swing", swing.name());
        assertEquals(List.of(RSI, SMA), swing.indicators());
        assertEquals(List.of(SMA, MACD), profiles.find(trend.id()).orElseThrow().indicators(), "original untouched");

        profiles.delete(other.id());
        assertEquals(2, new IndicatorProfiles(store).all().size());
    }

    @Test void namesStayUniqueAndMustNotBeBlank() {
        IndicatorProfiles profiles = new IndicatorProfiles(store);
        IndicatorProfile first = profiles.create("Trend", List.of());
        assertEquals("trend 2", profiles.create("trend", List.of()).name());
        assertEquals("Trend", profiles.rename(first.id(), "Trend").name(), "own name is no clash");
        assertThrows(IllegalArgumentException.class, () -> profiles.create("  ", List.of()));
        assertThrows(IllegalArgumentException.class, () -> profiles.rename("missing", "X"));
    }

    @Test void defaultProfileIsClearedWhenItsProfileIsDeleted() {
        IndicatorProfiles profiles = new IndicatorProfiles(store);
        IndicatorProfile trend = profiles.create("Trend", List.of(SMA));
        profiles.setDefault(trend.id());
        assertEquals(trend.id(), new IndicatorProfiles(store).defaultProfile().orElseThrow().id());
        profiles.delete(trend.id());
        assertTrue(profiles.defaultProfile().isEmpty());
        assertNull(stored.get().defaultId());
        profiles.setDefault(null);
        assertThrows(IllegalArgumentException.class, () -> profiles.setDefault("missing"));
    }

    @Test void applyingKeepsRangePeriodStyleAndComparisons() {
        ChartSettings chart = new ChartSettings(ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, ChartStyle.LINE, false,
                List.of(RSI), List.of(new ComparisonSpec("DAX.IX", "DAX")));
        IndicatorProfile profile = new IndicatorProfile("p", "Trend", List.of(SMA, MACD));
        ChartSettings applied = profile.applyTo(chart);
        assertEquals(List.of(SMA, MACD), applied.overlays());
        assertEquals(chart.withOverlays(List.of()), applied.withOverlays(List.of()), "only indicators change");
        assertEquals(List.of(SMA, MACD), profile.applyTo(null).overlays());
    }

    @Test void observersSeeEveryChange() {
        IndicatorProfiles profiles = new IndicatorProfiles(store);
        List<IndicatorProfileSet> seen = new ArrayList<>();
        var subscription = profiles.observe(seen::add);
        IndicatorProfile trend = profiles.create("Trend", List.of(SMA));
        profiles.setDefault(trend.id());
        subscription.close();
        profiles.delete(trend.id());
        assertEquals(2, seen.size());
        assertEquals(trend.id(), seen.get(1).defaultId());
    }
}
