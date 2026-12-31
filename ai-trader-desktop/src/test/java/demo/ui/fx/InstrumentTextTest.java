package demo.ui.fx;

import com.aresstack.aitrader.application.port.NotConnected;
import com.aresstack.aitrader.application.search.InstrumentSearchFilter;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InstrumentTextTest {
    private static Instrument instrument(String id, String name, String isin, String wkn, String type) {
        return new Instrument(id, name, "", "", isin, wkn, null, List.of("XTR", "FRA"), "", type);
    }

    private static InstrumentSearchResult result(int instruments, int total, List<String> unresolved, int omitted) {
        List<Instrument> found = java.util.stream.IntStream.range(0, instruments)
                .mapToObj(number -> instrument("DEMO" + number, "Demo " + number, "", "", "Aktie")).toList();
        return new InstrumentSearchResult(found, total, unresolved, omitted);
    }

    @Test void aHitSaysWhatTellsItFromTheOthers() {
        Instrument index = instrument("DE0008469008", "GERMANY DAX(TR)", "", "846900", "Index");
        assertEquals("Index · 846900 · GERMANY DAX(TR)", InstrumentText.hit(index, "DAX"));
        Instrument share = instrument("DE0008404005", "ALLIANZ SE NA O.N.", "", "840400", "Aktie");
        assertEquals("Aktie · 840400", InstrumentText.hit(share, "Allianz"), "the same name is not said twice");
        assertEquals("Aktie · DE0008404005", InstrumentText.hit(instrument("DE0008404005", "Allianz", "", "", "Aktie"), "Allianz"),
                "without a WKN its ISIN, which the broker uses as its own number");
        assertEquals("", InstrumentText.hit(instrument("4711", "Demo", "", "", ""), "Demo"), "a number of the broker says nothing");
    }

    @Test void theDetailsNameTheIsinOnlyOnce() {
        assertEquals("Allianz\nTyp: Aktie\nWKN: 840400\nISIN: DE0008404005\nHandelsplätze: XTR, FRA",
                InstrumentText.details(instrument("DE0008404005", "Allianz", "", "840400", "Aktie")));
        assertEquals("Allianz\nISIN: DE0008404005\nKennung: 4711\nHandelsplätze: XTR, FRA",
                InstrumentText.details(instrument("4711", "Allianz", "DE0008404005", "", "")));
    }

    @Test void theLineBelowTheHitsIsShort() {
        assertEquals("Keine Treffer", InstrumentText.hitCount(result(0, 0, List.of(), 0)));
        assertEquals("1 Treffer ohne Angaben vom Broker", InstrumentText.hitCount(result(0, 1, List.of("DEMO1"), 0)), "it was found all the same");
        assertEquals("16 Treffer", InstrumentText.hitCount(result(16, 20, List.of("A", "B", "C", "D"), 0)));
        assertEquals("100 von 250 Treffern · Suchbegriff genauer eingeben", InstrumentText.hitCount(result(100, 250, List.of(), 150)));
        InstrumentSearchFilter funds = InstrumentSearchFilter.NONE.withType("Fonds");
        assertEquals("0 von 3 Treffern", InstrumentText.hitCount(funds.apply(result(3, 3, List.of(), 0), "demo")));
        assertEquals("0 von 100 Treffern · 150 weitere nicht geladen", InstrumentText.hitCount(funds.apply(result(100, 250, List.of(), 150), "demo")));
        assertEquals("3 Treffer", InstrumentText.hitCount(InstrumentSearchFilter.NONE.apply(result(3, 3, List.of(), 0), "demo")));
    }

    @Test void belowHitsWithTheirNumberAboveThemOnlyStandsWhatIsMissing() {
        assertEquals("", InstrumentText.hitNote(result(3, 3, List.of(), 0)));
        assertEquals("Keine Treffer", InstrumentText.hitNote(result(0, 0, List.of(), 0)));
        assertEquals("1 weiterer Treffer ohne Angaben vom Broker", InstrumentText.hitNote(result(3, 4, List.of("DEMO9"), 0)));
        assertEquals("4 weitere Treffer ohne Angaben vom Broker", InstrumentText.hitNote(result(16, 20, List.of("A", "B", "C", "D"), 0)));
        assertEquals("100 von 250 Treffern · Suchbegriff genauer eingeben", InstrumentText.hitNote(result(100, 250, List.of(), 150)));
    }

    @Test void aMissingConnectionIsSaidInTheWordsOfTheWindows() {
        assertEquals("Nicht verbunden", InstrumentText.failure(new NotConnected()));
        assertEquals("Broker antwortet nicht.", InstrumentText.failure(new IllegalStateException("TBMX antwortet nicht.")));
    }

    @Test void hitsTheBrokerSaysNothingAboutAreExplainedOnDemand() {
        assertEquals("", InstrumentText.missingHits(result(3, 3, List.of(), 0)));
        assertEquals("Ein weiterer Treffer fehlt, weil der Broker keine Angaben dazu liefert:\nDEMO9",
                InstrumentText.missingHits(result(3, 4, List.of("DEMO9"), 0)));
        assertEquals("2 weitere Treffer fehlen, weil der Broker keine Angaben dazu liefert:\nDEMO8, DEMO9",
                InstrumentText.missingHits(result(3, 5, List.of("DEMO8", "DEMO9"), 0)));
        assertEquals("Ein Treffer fehlt, weil der Broker keine Angaben dazu liefert:\nDEMO9",
                InstrumentText.missingHits(result(0, 1, List.of("DEMO9"), 0)));
    }
}
