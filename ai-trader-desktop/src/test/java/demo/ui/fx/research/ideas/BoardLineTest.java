package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaSelection;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;
import com.aresstack.aitrader.domain.ideas.RefusedIdea;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoardLineTest {
    private static final Instant WRITTEN = Instant.parse("2026-01-05T18:00:00Z");

    private static IdeaEntry entry(String id, IdeaOutcome.State state, String day, double afterCosts) {
        IdeaSecurity share = new IdeaSecurity("XX000000000" + id, "demo-" + id, "DEM" + id, "Demo " + id + " AG", "EUR", "de", "Chemie");
        TradeIdea idea = new TradeIdea(id, share, Horizon.WEEKS, WRITTEN, LocalDate.of(2026, 1, 5), BigDecimal.valueOf(100), PriceLevels.of(100, 95, 112), "",
                List.of(new IdeaReason("pullback", ReasonOrigin.CHART, "Rücksetzer im Aufwärtstrend", "Tageskurse", 30)), List.of(), "", List.of(), null,
                List.of("pullback"), TradeIdea.RULES, List.of(), List.of());
        return IdeaEntry.open(idea).with(new IdeaOutcome(state, LocalDate.parse(day), BigDecimal.valueOf(100 + afterCosts), afterCosts + 0.5, afterCosts, null, 9));
    }

    @Test void theBookShowsItsBalanceThenWhatRunsThenWhatEndedMonthByMonth() {
        List<IdeaEntry> entries = List.of(entry("A", IdeaOutcome.State.OPEN, "2026-02-27", 1), entry("B", IdeaOutcome.State.TARGET, "2026-01-20", 11.5),
                entry("C", IdeaOutcome.State.STOP, "2026-02-03", -5.5), entry("D", IdeaOutcome.State.STOP, "2026-01-26", -5.5));
        List<BoardLine> lines = BoardLine.of("Alle Ideen", IdeaResults.of(entries, id -> id, id -> id), entries);

        List<String> shown = new ArrayList<>();
        for (BoardLine line : lines) shown.add(line instanceof BoardLine.Heading heading ? heading.title() : line.key());
        assertEquals(List.of("balance", "Laufen noch", "past:A", "Februar 2026", "past:C", "Januar 2026", "past:D", "past:B"), shown);
        assertTrue(lines.get(5) instanceof BoardLine.Heading january && january.meaning().equals("2 beendete Ideen, 50 % mit Gewinn, im Mittel +3,0 % nach Kosten"), lines.get(5).toString());
        assertTrue(lines.getFirst().selectable() && lines.getFirst().security() == null, "the balance is about no single share");
    }

    @Test void theAdvisorsDepotsComeFirstAndEveryIdeaTheyBoughtOnce() {
        IdeaEntry both = entry("A", IdeaOutcome.State.TARGET, "2026-01-20", 11.5), one = entry("B", IdeaOutcome.State.STOP, "2026-02-03", -5.5);
        AdvisorDepot ahead = depot("forschung", 10_200, both), behind = depot("handel", 10_100, both, one), idle = depot("politik", 10_000);
        AdvisorDepots all = new AdvisorDepots(LocalDate.of(2026, 1, 5), TraderProfile.Product.WARRANT, List.of(ahead, behind, idle), "", List.of());

        List<BoardLine> lines = BoardLine.of(all);
        assertEquals(List.of("heading:Übungsdepots der Berater", "depot:forschung", "depot:handel", "depot:politik", "heading:Zuletzt", "deal:B", "deal:A"),
                lines.stream().map(BoardLine::key).toList());
        assertTrue(lines.get(1).selectable() && lines.get(1).security() == null, "a depot is about no single share");
        assertEquals("Demo B AG", lines.get(5).security().name());
        assertEquals(List.of("forschung", "handel"), ((BoardLine.Deal) lines.get(6)).trades().stream().map(DepotTrade::advisor).toList());

        AdvisorDepots begun = new AdvisorDepots(null, TraderProfile.Product.WARRANT, List.of(idle), "", List.of());
        assertTrue(BoardLine.of(begun).getLast() instanceof BoardLine.Nothing, "nobody has bought anything yet");
    }

    private static AdvisorDepot depot(String advisor, double cash, IdeaEntry... bought) {
        return new AdvisorDepot(advisor, cash, Stream.of(bought).map(entry -> new DepotTrade(advisor, entry, TraderProfile.Product.SHARE, entry.idea().reasons().getFirst(),
                LocalDate.of(2026, 1, 5), 20, 100, 2009.90, entry.outcome().day(), 100, 2000)).toList(), List.of());
    }

    @Test void theHeadingNamesTheGoodOnesThereWasNoPlaceFor() {
        assertEquals("Vorschläge.", buying());
        assertEquals("Vorschläge.\n\nGut genug wäre auch Demo A AG. Blendest du hier eine Idee aus, rückt eine davon nach.", buying("A"));
        assertEquals("Vorschläge.\n\nGut genug wären auch Demo A AG und Demo B AG. Blendest du hier eine Idee aus, rückt eine davon nach.", buying("A", "B"));
        assertEquals("Vorschläge.\n\nGut genug wären auch Demo A AG, Demo B AG, Demo C AG, Demo D AG und 3 weitere. Blendest du hier eine Idee aus, rückt eine davon nach.",
                buying("A", "B", "C", "D", "E", "F", "G"));
    }

    private static String buying(String... outdone) {
        List<RefusedIdea> refused = new ArrayList<>();
        for (String id : outdone) refused.add(new RefusedIdea(entry(id, IdeaOutcome.State.OPEN, "2026-02-27", 1).idea().security(), IdeaSelection.OUTDONE, "75 Punkte", List.of()));
        refused.add(new RefusedIdea(entry("X", IdeaOutcome.State.OPEN, "2026-02-27", 1).idea().security(), "Pennystock", "Zu billig", List.of()));
        IdeaBoard board = new IdeaBoard(WRITTEN, LocalDate.of(2026, 1, 5), List.of(entry("Z", IdeaOutcome.State.OPEN, "2026-02-27", 1)), List.of(), List.of(), refused, 40, 9, List.of());
        return ((BoardLine.Heading) BoardLine.of(board, "Vorschläge.", null, "").getFirst()).meaning();
    }

    @Test void aBookOfRunningIdeasHasNoMonths() {
        List<IdeaEntry> entries = List.of(entry("A", IdeaOutcome.State.OPEN, "2026-02-27", 1));
        assertEquals(3, BoardLine.of("Alle Ideen", IdeaResults.of(entries, id -> id, id -> id), entries).size());
    }
}
