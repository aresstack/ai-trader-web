package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.SourceState;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the small sign at the top says about where the dates come from. */
class EventStandTest {
    private static final Instant NOW = Instant.parse("2027-01-19T17:00:00Z"), EARLIER = Instant.parse("2027-01-19T13:05:00Z");

    @Test void everySourceSaysHowManyDatesItNamesAndWhenItWasRead() {
        List<SourceState> states = List.of(new SourceState("comdirect", SourceState.Status.OK, NOW, EARLIER, ""),
                new SourceState("Finviz", SourceState.Status.FAILED, NOW, EARLIER.minusSeconds(24 * 3600), "Finviz antwortet nicht."),
                new SourceState("Destatis", SourceState.Status.FAILED, NOW, null, ""));
        Map<String, Integer> ahead = Map.of("comdirect", 212, "Finviz", 1, "Destatis", 0);

        assertEquals("""
                Woher die Termine kommen
                comdirect: 212 Termine ab heute, gelesen heute, 14:05 Uhr
                Finviz: Finviz antwortet nicht. Bekannt ist ein Termin ab heute, gelesen gestern, 14:05 Uhr.
                Destatis: hat nicht geantwortet""", EventStand.text(states, ahead::get, false, NOW));
        assertEquals("Noch keine Termine gelesen.", EventStand.text(List.of(), source -> 0, false, NOW));
    }
}
