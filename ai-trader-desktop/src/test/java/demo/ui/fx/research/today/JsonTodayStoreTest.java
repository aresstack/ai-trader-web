package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodaySettings;
import com.aresstack.aitrader.application.today.TodayStore;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the start page finds again at the next start. */
class JsonTodayStoreTest {
    private static final Instant AT = Instant.parse("2026-03-04T15:00:00Z");
    @TempDir Path folder;

    @Test void everythingOnACardComesBack() {
        Instrument share = instrument();
        TodayLine head = TodayLine.of("total", "Depot").value("1.000,00 €").change("+1,00 %", TodayLine.Trend.UP);
        TodayLine line = TodayLine.of("DEMO1", "Demo Alpha AG").lead("Stärkster").note("Neue Zahlen").value("10,00 €")
                .change("+2,00 %", TodayLine.Trend.UP).course(new TodayLine.Course(List.of(0.0, 0.5), List.of(9.8, 10.0), 9.8))
                .detail("Mehr dazu").past(true).own(true)
                .target(TodayTarget.chart(share, new Listing(new ListingId("DEMO1.DEMO"), "DEMO1", "DEMO", "Demo Börse", "EUR", BigDecimal.ONE)));
        TodayContent content = new TodayContent("Heute und morgen", "Ein Satz.", head, List.of(line), "", false);
        TodayContent quiet = TodayContent.nothing("Heute nichts, was sich aufdrängt.");
        new JsonTodayStore(folder).save(Map.of("depot", new TodayStore.Stored(content, AT), "ideas", new TodayStore.Stored(quiet, AT.plusSeconds(5))));

        Map<String, TodayStore.Stored> back = new JsonTodayStore(folder).contents();
        assertEquals(new TodayStore.Stored(content, AT), back.get("depot"));
        assertEquals(new TodayStore.Stored(quiet, AT.plusSeconds(5)), back.get("ideas"));
    }

    @Test void whatTheUserArrangedComesBack() {
        assertTrue(new JsonTodayStore(folder).settings().isEmpty());
        TodaySettings settings = TodaySettings.NONE.ordered(List.of("news", "depot")).hide("events", true)
                .choose("markets", List.of("dax", "gold")).welcomed();
        new JsonTodayStore(folder).save(settings);
        assertEquals(settings, new JsonTodayStore(folder).settings().orElseThrow());
    }

    @Test void theLastContentsAreNotPartOfTheBackupAndABrokenFileHurtsNobody() throws Exception {
        JsonTodayStore store = new JsonTodayStore(folder);
        store.save(TodaySettings.NONE.welcomed());
        store.save(Map.of("news", new TodayStore.Stored(TodayContent.nothing("Nichts Neues."), AT)));
        assertTrue(Files.exists(folder.resolve("page.json")));
        // The daily backup leaves folders of this name out, because everything in them can be read again.
        assertTrue(Files.exists(folder.resolve("cache").resolve("contents.json")));

        Files.writeString(folder.resolve("cache").resolve("contents.json"), "{ not json");
        assertTrue(new JsonTodayStore(folder).contents().isEmpty());
        assertFalse(new JsonTodayStore(folder).settings().isEmpty());
    }

    private static Instrument instrument() {
        return new Instrument("DEMO1", "Demo Alpha AG", "Demo Börse", "EUR", "XX000DEMO016", "DEMO01", BigDecimal.ONE, List.of("DEMO"), "ALP", "STOCK", "");
    }
}
