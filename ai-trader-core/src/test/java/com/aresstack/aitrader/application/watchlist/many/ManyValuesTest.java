package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.application.watchlist.many.ManyValues.Count;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.Standing;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.State;
import com.aresstack.aitrader.application.watchlist.many.ManyValues.Value;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pasted values on their way to a list: who is asked for them, what the user decides, and what stays out by itself. */
class ManyValuesTest {
    private static final Instrument CHEMISTRY = share("1", "Demo Chemie AG"), PIPES = share("2", "Demo Rohre AG");
    private static final Instrument ORDINARY = share("3", "Demo Zwilling AG St."), PREFERRED = share("4", "Demo Zwilling AG Vz.");
    private static final Instrument FUND = share("5", "Demo Fonds");

    private static Instrument share(String id, String name) {
        return new Instrument(id, name, "Demo", "EUR", "", "DEMO0" + id, BigDecimal.ONE, List.of(), "", "Aktie");
    }

    private static WatchlistEntry entry(Instrument instrument) {
        return new WatchlistEntry(instrument.name(), new Listing(new ListingId(instrument.id() + "@DMO"), instrument.id(), "DMO", "Demo", "EUR", BigDecimal.ONE),
                "", instrument.isin(), instrument.wkn());
    }

    private final Deque<Runnable> asked = new ArrayDeque<>();
    private boolean connected = true;
    private int changes;
    private final ManyValues many = new ManyValues(new ManyValues.Broker() {
        @Override public ValueLookup.Answer find(WrittenValue value) {
            if (!connected) throw new IllegalStateException("Nicht verbunden");
            return switch (value.text()) {
                case "Chemie", "DEMO01" -> new ValueLookup.Answer(List.of(CHEMISTRY), true);
                case "Rohre" -> new ValueLookup.Answer(List.of(PIPES), true);
                case "Zwilling" -> new ValueLookup.Answer(List.of(ORDINARY, PREFERRED), false);
                case "Fonds" -> new ValueLookup.Answer(List.of(FUND), true);
                default -> ValueLookup.Answer.NOTHING;
            };
        }

        @Override public Optional<WatchlistEntry> entry(Instrument instrument) {
            if (!connected) throw new IllegalStateException("Nicht verbunden");
            return instrument.equals(FUND) ? Optional.empty() : Optional.of(ManyValuesTest.entry(instrument));
        }
    }, asked::add, Runnable::run, () -> changes++);

    private void read(String text) {
        many.read(ValueText.read(text));
    }

    private void answered() {
        while (!asked.isEmpty()) asked.poll().run();
    }

    private Value value(int index) {
        return many.values().get(index);
    }

    private List<String> joining(String group) {
        return many.joining(group).stream().map(each -> (each.grouped() ? each.group() + ": " : "") + each.instrumentName()).toList();
    }

    @Test void whatWasFoundJoinsInTheOrderOfTheText() {
        read("Rohre\nChemie\nGibt es nicht\nZwilling\nFonds");
        assertEquals(new Count(5, 5, 0, 0, 0, 0), many.count());
        assertEquals(3, asked.size(), "three at a time");
        answered();
        assertEquals(List.of(State.FOUND, State.FOUND, State.UNKNOWN, State.DOUBTFUL, State.UNTRADED), many.values().stream().map(Value::state).toList());
        assertEquals(new Count(5, 0, 3, 1, 0, 3), many.count());
        assertEquals(List.of("Demo Rohre AG", "Demo Chemie AG", "Demo Zwilling AG St."), joining(null));
        assertEquals(FUND, value(4).chosen().orElseThrow());
        assertFalse(value(4).possible());
        assertTrue(changes > 5);
    }

    @Test void whatStandsThereAlreadyStaysOutByItself() {
        read("Chemie\nRohre\nDEMO01");
        answered();
        assertEquals(Standing.FURTHER_UP, value(2).standing(), "the same share under its number");
        assertEquals(2, many.count().joining());

        many.want(value(0), false);
        assertEquals(Standing.NEW, value(2).standing(), "without the first one it is the only one");
        assertEquals(List.of("Demo Rohre AG", "Demo Chemie AG"), joining(null));
        many.want(value(0), true);

        many.onto(new Watchlist("tech", "Tech", List.of(entry(CHEMISTRY))));
        assertEquals(List.of(Standing.ON_THE_LIST, Standing.NEW, Standing.ON_THE_LIST), many.values().stream().map(Value::standing).toList());
        assertEquals(new Count(3, 0, 3, 0, 0, 1), many.count());
        many.onto(null);
        assertEquals(2, many.count().joining());
    }

    @Test void theUserSaysWhichOneIsMeant() {
        read("Zwilling\nGibt es nicht");
        answered();
        many.choose(value(0), PREFERRED);
        assertEquals(State.SEARCHING, value(0).state());
        assertEquals(PREFERRED, value(0).chosen().orElseThrow());
        many.choose(value(1), CHEMISTRY);
        answered();
        assertEquals(List.of(State.FOUND, State.FOUND), many.values().stream().map(Value::state).toList());
        assertEquals(List.of(ORDINARY, PREFERRED), value(0).hits(), "the others can still be chosen");
        assertEquals(List.of("Demo Zwilling AG Vz.", "Demo Chemie AG"), joining(null));
    }

    @Test void anAnswerThatComesTooLateIsDropped() {
        read("Zwilling");
        Runnable late = asked.poll();
        many.choose(value(0), PIPES);
        asked.poll().run();
        late.run();
        assertEquals(List.of("Demo Rohre AG"), joining(null));

        read("Chemie");
        Runnable old = asked.poll();
        read("Rohre");
        old.run();
        assertEquals(1, many.values().size());
        answered();
        assertEquals(List.of("Demo Rohre AG"), joining(null));
    }

    @Test void theGroupIsTheOneOfTheTextOrTheChosenOne() {
        read("Industrie:\nChemie\nRohre\nSonstige:\nZwilling");
        answered();
        assertEquals(List.of("Industrie", "Sonstige"), many.groups());
        assertEquals(List.of("Industrie: Demo Chemie AG", "Industrie: Demo Rohre AG", "Sonstige: Demo Zwilling AG St."), joining(null));
        assertEquals("Neu: Demo Chemie AG", joining("Neu").getFirst());
        assertEquals("Demo Chemie AG", joining("").getFirst());
    }

    @Test void withoutAConnectionItIsAskedAgainLater() {
        connected = false;
        read("Chemie\nRohre");
        answered();
        assertEquals(State.FAILED, value(0).state());
        assertEquals("Nicht verbunden", value(0).trouble().orElseThrow().getMessage());
        connected = true;
        many.again();
        assertEquals(State.SEARCHING, value(0).state());
        answered();
        assertEquals(2, many.count().joining());
        many.again();
        assertTrue(asked.isEmpty(), "what is known is not asked again");
    }

    @Test void afterTheWindowHasGoneNobodyIsAskedOrTold() {
        read("Chemie\nRohre\nZwilling\nFonds\nDEMO01");
        many.close();
        int before = changes;
        answered();
        assertEquals(before, changes);
        assertEquals(5, many.count().searching(), "the two that waited were never asked");
    }

    @Test void moreThanCanBeTakenAreNamed() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < ValueText.MOST + 7; i++) lines.add("Wert Nummer " + i + "x");
        read(String.join("\n", lines));
        assertEquals(ValueText.MOST, many.values().size());
        assertEquals(7, many.beyond());
    }
}
