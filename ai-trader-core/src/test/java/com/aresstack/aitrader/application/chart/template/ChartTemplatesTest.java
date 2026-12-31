package com.aresstack.aitrader.application.chart.template;

import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.port.ChartTemplateStore;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartTemplatesTest {
    private static final Set<Part> ALL = Set.of(Part.values());
    private static final OverlaySpec SMA = new OverlaySpec("SMA", Map.of("period", "50.0"), false, "#26C6DA", "");
    private static final ChartSettings WEEKS = ChartSettings.defaults().withRange(ChartRange.SIX_MONTHS).withPeriod(AggregationPeriod.ONE_DAY)
            .withStyle(ChartStyle.LINE).withOverlays(List.of(SMA)).withShowVolume(false).withComparisons(List.of(new ComparisonSpec("DAX", "DAX", "", false)))
            .withPatternsHidden(true).withContributions(true);

    private final Memory memory = new Memory();
    private final ChartTemplates templates = new ChartTemplates(memory);

    /** Keeps what was saved last. */
    private static final class Memory implements ChartTemplateStore {
        ChartTemplateSet kept = ChartTemplateSet.empty();
        RuntimeException failure;

        @Override public ChartTemplateSet load() {
            if (failure != null) throw failure;
            return kept;
        }

        @Override public void save(ChartTemplateSet set) {
            if (failure != null) throw failure;
            kept = set;
        }
    }

    private static Instrument of(String type) {
        return new Instrument("DEMOX", "Demo", "", "EUR", "", "DEMO0X", null, List.of(), "", type);
    }

    @Test void aTemplateReplacesTheWholeLookOfAChart() {
        ChartTemplate template = new ChartTemplate("a", " Einige Wochen ", ALL, WEEKS.withAnalysis(true).withProductPrices(true));
        assertEquals("Einige Wochen", template.name());

        ChartSettings before = ChartSettings.defaults().withAnalysis(true).withProductPrices(true)
                .withOverlays(List.of(new OverlaySpec("RSI", Map.of())));
        ChartSettings after = template.applyTo(before);
        assertEquals(WEEKS.withAnalysis(true).withProductPrices(true), after, "the view of the window and whose prices it shows stay");
        assertTrue(template.matches(after));
        assertFalse(template.matches(before));
        assertTrue(template.matches(WEEKS), "which view the window shows does not count");
        assertEquals(WEEKS, template.applyTo(null));
    }

    @Test void whatATemplateLeavesOutStaysInTheChart() {
        ChartSettings chart = ChartSettings.defaults().withRange(ChartRange.ONE_YEAR).withStyle(ChartStyle.BAR);
        ChartSettings indicators = new ChartTemplate("a", "Trend", Set.of(Part.INDICATORS), WEEKS).applyTo(chart);
        assertEquals(chart.withOverlays(List.of(SMA)).withShowVolume(false), indicators);

        ChartSettings time = new ChartTemplate("b", "Halbes Jahr", Set.of(Part.TIME), WEEKS).applyTo(chart);
        assertEquals(chart.withRange(ChartRange.SIX_MONTHS).withPeriod(AggregationPeriod.ONE_DAY), time);

        ChartSettings look = new ChartTemplate("c", "Vergleich", Set.of(Part.LOOK), WEEKS).applyTo(chart);
        assertEquals(chart.range(), look.range());
        assertEquals(List.of(), look.overlays());
        assertEquals(ChartStyle.LINE, look.style());
        assertEquals(WEEKS.comparisons(), look.comparisons());
        assertTrue(look.patternsHidden() && look.contributions() && look.showVolume());
        assertThrows(IllegalArgumentException.class, () -> new ChartTemplate("d", "Nichts", Set.of(), WEEKS));
    }

    @Test void everyRangeCanBeTakenOverWithItsPeriod() {
        // The period of a range is checked against the range: neither order of setting them may lose one of the two.
        for (ChartRange from : ChartRange.values()) for (ChartRange to : ChartRange.values()) for (AggregationPeriod period : to.periods()) {
            ChartSettings wanted = ChartSettings.defaults().withRange(to).withPeriod(period);
            assertEquals(wanted, new ChartTemplate("a", "A", Set.of(Part.TIME), wanted).applyTo(ChartSettings.defaults().withRange(from)), from + " to " + to + ", " + period);
        }
    }

    @Test void templatesAreKeptUnderNamesOfTheirOwn() {
        List<ChartTemplateSet> told = new ArrayList<>();
        var observing = templates.observe(told::add);
        ChartTemplate first = templates.create("Trend", ALL, WEEKS);
        ChartTemplate second = templates.create("trend", ALL, ChartSettings.defaults());
        assertEquals(List.of("Trend", "trend 2"), templates.all().stream().map(ChartTemplate::name).toList());
        assertEquals("Standard 2", templates.create("Standard", ALL, WEEKS).name(), "the standard's name is taken");
        assertEquals("Trend (Kopie)", templates.duplicate(first.id()).name());
        assertEquals(List.of("Trend", "Trend (Kopie)", "trend 2", "Standard 2"), templates.all().stream().map(ChartTemplate::name).toList(), "a copy stands behind the original");

        assertEquals("Trend", templates.rename(first.id(), "Trend").name(), "its own name is no clash");
        assertEquals("Trend 2 2", templates.rename(first.id(), "Trend 2").name());
        assertEquals(WEEKS, templates.update(second.id(), WEEKS).settings());
        assertThrows(IllegalArgumentException.class, () -> templates.create("  ", ALL, WEEKS));
        assertThrows(IllegalArgumentException.class, () -> templates.create("Leer", Set.of(), WEEKS));
        assertThrows(IllegalArgumentException.class, () -> templates.rename("weg", "Neu"));

        templates.delete(second.id());
        templates.delete("weg");
        assertEquals(memory.kept, templates.snapshot());
        assertEquals(memory.kept, told.getLast());
        assertEquals(8, told.size(), "one message for each change that happened");
        observing.close();
        templates.delete(first.id());
        assertEquals(8, told.size());
        assertEquals(templates.all(), new ChartTemplates(memory).all(), "the next start finds the same");
    }

    @Test void everyKindOfSecurityStartsWithATemplateOfItsOwn() {
        ChartTemplate trend = templates.create("Trend", ALL, WEEKS), day = templates.create("Tag", Set.of(Part.INDICATORS), WEEKS);
        ChartSettings line = ChartSettings.defaults().withStyle(ChartStyle.MOUNTAIN);
        for (String type : List.of("Aktie", "Index", "Optionsschein", "Fonds")) assertSame(line, templates.fresh(of(type), line), "without a choice a new chart stays as it is");

        templates.setStart(ChartedKind.INDEX, trend.id());
        templates.setStart(ChartedKind.PRODUCT, day.id());
        assertEquals(trend, templates.startOf(ChartedKind.INDEX));
        assertSame(ChartTemplate.STANDARD, templates.startOf(ChartedKind.SHARE));
        assertEquals(WEEKS, templates.fresh(of("Index"), line));
        assertEquals(line.withOverlays(List.of(SMA)).withShowVolume(false), templates.fresh(of("Optionsschein"), line), "only the indicators");
        assertSame(line, templates.fresh(of("Aktie"), line));
        assertSame(line, templates.fresh(null, line), "most charts show shares");

        templates.setStart(ChartedKind.INDEX, ChartTemplate.STANDARD.id());
        assertSame(line, templates.fresh(of("Index"), line));
        assertThrows(IllegalArgumentException.class, () -> templates.setStart(ChartedKind.INDEX, "weg"));

        templates.delete(day.id());
        assertSame(ChartTemplate.STANDARD, templates.startOf(ChartedKind.PRODUCT), "a template that is gone starts nothing");
        assertEquals(Map.of(), templates.snapshot().defaults());
    }

    @Test void whatCannotBeSavedDoesNotHappen() {
        templates.create("Trend", ALL, WEEKS);
        ChartTemplateSet before = templates.snapshot();
        List<ChartTemplateSet> told = new ArrayList<>();
        templates.observe(told::add);
        memory.failure = new IllegalStateException("Die Platte ist voll.");
        assertThrows(IllegalStateException.class, () -> templates.create("Zweite", ALL, WEEKS));
        assertEquals(before, templates.snapshot());
        assertTrue(told.isEmpty());
    }

    @Test void securitiesAreToldApart() {
        assertEquals(ChartedKind.SHARE, ChartedKind.of(of("Aktie")));
        assertEquals(ChartedKind.SHARE, ChartedKind.of(of("SHARE")));
        assertEquals(ChartedKind.INDEX, ChartedKind.of(of("Index")));
        assertEquals(ChartedKind.PRODUCT, ChartedKind.of(of("Optionsschein")));
        assertEquals(ChartedKind.PRODUCT, ChartedKind.of(of("Knock-Out")));
        assertEquals(ChartedKind.PRODUCT, ChartedKind.of(of("Zertifikat")));
        for (String type : List.of("Fonds", "ETF", "Anleihe", "Spot", "Kryptowährung", "")) assertEquals(ChartedKind.OTHER, ChartedKind.of(of(type)), type);
        assertEquals(ChartedKind.OTHER, ChartedKind.of(null));
    }

    @Test void aWindowChangesItsLookWithTheKindOfSecurityOnlyWhereATemplateWasChosen() {
        ChartSettings own = ChartSettings.defaults().withRange(ChartRange.THIRTY_DAYS);
        ChartTemplate trend = templates.create("Trend", ALL, WEEKS);
        try (TemplateTurns window = new TemplateTurns(templates)) {
            assertSame(own, window.turn(ChartedKind.SHARE, own), "what a window opens with is what it was left with");
            assertSame(own, window.turn(ChartedKind.INDEX, own), "nothing chosen, nothing changes");
            assertSame(own, window.turn(ChartedKind.SHARE, own));

            templates.setStart(ChartedKind.INDEX, trend.id());
            assertSame(own, window.turn(ChartedKind.SHARE, own), "another share");
            assertEquals(WEEKS, window.turn(ChartedKind.INDEX, own), "the index with its template");
            ChartSettings changed = WEEKS.withStyle(ChartStyle.BAR);
            assertEquals(own, window.turn(ChartedKind.SHARE, changed), "the share as it was left");
            assertEquals(changed, window.turn(ChartedKind.INDEX, own), "and the index as the user changed it");
            assertSame(changed, window.turn(null, changed), "nothing in the window: it stays");

            templates.setStart(ChartedKind.INDEX, templates.create("Tag", ALL, own.withStyle(ChartStyle.LINE)).id());
            window.turn(ChartedKind.SHARE, own);
            assertEquals(own.withStyle(ChartStyle.LINE), window.turn(ChartedKind.INDEX, own), "a new template counts more than what the window looked like");
        }
    }

    @Test void aShareLooksAsBeforeAlsoWithoutATemplateOfItsOwn() {
        ChartTemplate trend = templates.create("Trend", ALL, WEEKS);
        templates.setStart(ChartedKind.INDEX, trend.id());
        try (TemplateTurns window = new TemplateTurns(templates)) {
            window.turn(ChartedKind.INDEX, WEEKS);
            // The window opened with the index; what a share looks like nobody has said: like every new chart.
            assertEquals(ChartSettings.defaults(), window.turn(ChartedKind.SHARE, WEEKS));
        }
    }

    @Test void templatesThatCannotBeReadKeepNoChartFromOpening() {
        memory.failure = new IllegalStateException("aus einer neueren Version");
        ChartSettings own = ChartSettings.defaults();
        try (TemplateTurns window = new TemplateTurns(templates)) {
            assertSame(own, window.turn(ChartedKind.SHARE, own));
            assertSame(own, window.turn(ChartedKind.INDEX, own));
        }
        assertNotEquals(own, WEEKS);
    }
}
