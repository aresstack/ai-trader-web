package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.ISIN;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static com.aresstack.aitrader.application.watchlist.Watching.texts;
import static com.aresstack.aitrader.application.watchlist.Watching.watched;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaHintsTest {
    private static final IdeaSecurity SHARE = new IdeaSecurity(ISIN, "DEMO", "DEM", "Demo Corp", "USD", "us", "");
    private static final String WARRANT = "DE000DEMO0W1";
    /** The warrant itself, as it stands on the list with the depot. */
    private static final Watched HELD = new Watched(new WatchlistEntry("Call Demo Corp 120", new Listing(
            new ListingId("W1.STU"), WARRANT, "STU", "Stuttgart", "EUR", null), "", WARRANT, "DEMO0W"), null, null, null, List.of(), EVENING);

    private IdeaBoard board = IdeaBoard.empty();
    private boolean practising;
    private final IdeaHints hints = new IdeaHints(() -> board, listener -> () -> { }, position -> Optional.of(new InstrumentRef(WARRANT, "", WARRANT, "")), () -> practising);
    private final Watched share = watched(price("101", "100"));

    private static PositionAdvice advice(PositionAdvice.Action action, String product, boolean practice) {
        return new PositionAdvice(new HeldPosition(SHARE, product, d("10"), 12.0, null, null, null, practice, practice ? "Übungskonto" : ""), action,
                "Der Kurs ist unter den Stopp gefallen.", List.of(), List.of(), null, d("101"), TODAY, List.of());
    }

    private void positions(PositionAdvice... positions) {
        board = new IdeaBoard(EVENING.toInstant(), TODAY, List.of(), List.of(positions), List.of(), List.of(), 1, 0, List.of());
    }

    @Test void aPositionThatShouldBeClosedComesBeforeEverythingElse() {
        positions(advice(PositionAdvice.Action.EXIT, "", false));
        WatchHint hint = hints.hints(share).getFirst();
        assertEquals("Aussteigen", hint.text());
        assertTrue(hint.attention());
        assertEquals("In deinem Depot: Der Kurs ist unter den Stopp gefallen.", hint.detail());
        assertEquals(PanelKind.IDEAS, ((WorkspaceCommand.OpenInstrumentPanel) hint.open()).kind());
        assertEquals(List.of(), hints.hints(HELD), "the warrant is not what is held here");
    }

    @Test void aWarrantIsToldAboutOnItselfAndOnItsShare() {
        positions(advice(PositionAdvice.Action.EXIT, "Call Demo Corp 120", false));
        assertEquals(List.of("Aussteigen"), texts(hints.hints(HELD)));
        WatchHint onTheShare = hints.hints(share).getFirst();
        assertEquals("Schein verkaufen", onTheShare.text(), "nobody sells the share by mistake");
        assertEquals("In deinem Depot, Call Demo Corp 120: Der Kurs ist unter den Stopp gefallen.", onTheShare.detail());
        assertEquals(ISIN, ((WorkspaceCommand.OpenInstrumentPanel) hints.hints(HELD).getFirst().open()).instrument().isin(), "the ideas know the position by its share");
    }

    @Test void anExerciseDoesNotStartleWhoTradesWithRealMoney() {
        positions(advice(PositionAdvice.Action.EXIT, "", true));
        WatchHint hint = hints.hints(share).getFirst();
        assertEquals("Übung: Aussteigen", hint.text());
        assertFalse(hint.attention());
        practising = true;
        assertEquals("Aussteigen", hints.hints(share).getFirst().text());
        assertTrue(hints.hints(share).getFirst().attention());
        positions(advice(PositionAdvice.Action.EXIT, "", false));
        assertFalse(hints.hints(share).getFirst().attention(), "and the other way round");
    }

    @Test void whereNothingIsToBeDoneTheResultSaysMore() {
        positions(advice(PositionAdvice.Action.LET_RUN, "", false));
        assertTrue(hints.hints(share).getFirst().rank() < WatchHint.KNOW);
        positions(advice(PositionAdvice.Action.UNKNOWN, "", false));
        assertEquals(List.of(), hints.hints(share));
    }

    @Test void anIdeaNamesItsTargetAndAnAlmostOneItsPrice() {
        IdeaEntry idea = IdeaEntry.open(new TradeIdea("one", SHARE, Horizon.DAYS, EVENING.toInstant(), TODAY, null, PriceLevels.of(100, 95, 112), "",
                List.of(new IdeaReason("test", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "", List.of(), null, List.of("test"),
                TradeIdea.RULES, List.of(), List.of()));
        WatchIdea almost = new WatchIdea(SHARE, true, d("105"), true, "Steht kurz vor einem Ausbruch", List.of(), null, d("101"), TODAY, List.of("test"), 20);
        board = new IdeaBoard(EVENING.toInstant(), TODAY, List.of(idea), List.of(), List.of(almost), List.of(), 1, 1, List.of());
        assertEquals(List.of("Kaufidee, Ziel +12,0 %", "Kaufidee über 105,00 $"), texts(hints.hints(share)));
        assertEquals("Rücksetzer im Aufwärtstrend. Einstieg 100,00 $, Stopp 95,00 $, Ziel 112,00 $.", hints.hints(share).getFirst().detail());
        assertEquals("Steht kurz vor einem Ausbruch. Zu einer Idee wird es erst bei einem Schlusskurs über 105,00 $.", hints.hints(share).get(1).detail());
        board = new IdeaBoard(EVENING.toInstant(), TODAY, List.of(idea.aside(Dislike.values()[0], EVENING.toInstant())), List.of(), List.of(), List.of(), 1, 1, List.of());
        assertEquals(List.of(), hints.hints(share), "what the user has put aside is not proposed again");
    }
}
