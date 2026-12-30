package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.application.watchlist.many.ValueLookup.Answer;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which security is meant by what was written down, and when the user has to look again. */
class ValueLookupTest {
    private static Instrument share(String id, String name, String isin, String wkn, String symbol) {
        return new Instrument(id, name, "Demo", "EUR", isin, wkn, BigDecimal.ONE, List.of(), symbol, "Aktie");
    }

    private static final Instrument CHEMISTRY = share("1", "Demo Chemie AG", "XX000DEMO1A4", "DEMO1A", "DCH");
    private static final Instrument PIPES = share("2", "Demo Chemie Rohre AG", "XX000DEMO1B2", "DEMO1B", "DCR");
    private static final Instrument ORDINARY = share("3", "Demo Zwilling AG St.", "", "DEMOT1", "DZW");
    private static final Instrument PREFERRED = share("4", "Demo Zwilling AG Vz.", "", "DEMOT2", "DZW3");

    private final List<String> asked = new ArrayList<>();
    private final ValueLookup lookup = new ValueLookup(new ValueLookup.Search() {
        @Override public List<Instrument> find(String text) {
            asked.add(text);
            String wanted = text.toLowerCase(Locale.ROOT);
            return List.of(CHEMISTRY, PIPES, ORDINARY, PREFERRED).stream().filter(each -> each.name().toLowerCase(Locale.ROOT).contains(wanted)
                    || each.isin().equalsIgnoreCase(text) || each.wkn().equalsIgnoreCase(text) || each.symbol().equalsIgnoreCase(text)).toList();
        }

        @Override public boolean means(String text, Instrument instrument) {
            return text.equalsIgnoreCase(instrument.wkn()) || text.equalsIgnoreCase(instrument.isin()) || text.equalsIgnoreCase(instrument.symbol());
        }

        @Override public String name(Instrument instrument) {
            return instrument.name();
        }
    });

    private Answer find(String text) {
        return lookup.find(WrittenValue.of(text));
    }

    @Test void aNumberLeavesNoDoubt() {
        assertEquals(CHEMISTRY, find("DEMO1A").best().orElseThrow());
        assertTrue(find("DEMO1A").sure());
        assertEquals(PIPES, find("XX000DEMO1B2").best().orElseThrow());
        asked.clear();
        assertTrue(find("Ein ganz anderer Name (DEMO1A)").sure());
        assertEquals(List.of("DEMO1A"), asked, "with a number that is known nobody asks for the name");
    }

    @Test void theNameOfOneAloneIsEnough() {
        Answer answer = find("Demo Chemie");
        assertEquals(CHEMISTRY, answer.best().orElseThrow());
        assertTrue(answer.sure(), "the pipes only have the word in their name");
        assertEquals(List.of(CHEMISTRY, PIPES), answer.hits());
    }

    @Test void twoOfTheSameNameLeaveADoubt() {
        Answer answer = find("Demo Zwilling");
        assertEquals(List.of(ORDINARY, PREFERRED), answer.hits());
        assertFalse(answer.sure());
        // The ticker of the table decides.
        Answer signed = lookup.find(new WrittenValue("Demo Zwilling", "", "", "Demo Zwilling", "DZW3", ""));
        assertEquals(PREFERRED, signed.best().orElseThrow());
        assertTrue(signed.sure());
    }

    @Test void aNumberNobodyKnowsMakesTheNameDoubtful() {
        Answer answer = find("Demo Chemie AG (DEMO9Z)");
        assertEquals(CHEMISTRY, answer.best().orElseThrow());
        assertFalse(answer.sure());
    }

    @Test void theTickerAloneIsFound() {
        Answer answer = lookup.find(new WrittenValue("", "", "", "", "DCR", ""));
        assertEquals(PIPES, answer.best().orElseThrow());
        assertTrue(answer.sure());
    }

    @Test void whatNobodyKnowsHasNoHits() {
        assertEquals(Answer.NOTHING, find("Gibt es nicht"));
    }
}
