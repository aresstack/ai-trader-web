package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaSelection;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.IdeaTools;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepot;
import com.aresstack.aitrader.application.ideas.depots.AdvisorDepots;
import com.aresstack.aitrader.application.ideas.depots.DepotText;
import com.aresstack.aitrader.application.ideas.depots.DepotTrade;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.WatchIdea;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * One line of the list in the ideas window: a heading, something that can be chosen, or why a group is empty. The list
 * shows what suggests itself now, the idea book with what became of it, or what the three advisors made of it with play money.
 */
sealed interface BoardLine {
    /** Stays the same as long as the line is about the same thing, so a choice survives new figures. */
    String key();

    /** The share the line is about; {@code null} for a line that is about none. */
    default IdeaSecurity security() {
        return null;
    }

    default boolean selectable() {
        return security() != null;
    }

    /** @param meaning explains the group; its tooltip */
    record Heading(String title, String meaning) implements BoardLine {
        @Override public String key() {
            return "heading:" + title;
        }
    }

    record Buy(IdeaEntry entry) implements BoardLine {
        @Override public String key() {
            return "idea:" + entry.idea().id();
        }

        @Override public IdeaSecurity security() {
            return entry.idea().security();
        }
    }

    record Held(PositionAdvice advice) implements BoardLine {
        @Override public String key() {
            return "held:" + advice.position().security().key() + "|" + advice.position().product() + "|" + advice.position().depot();
        }

        @Override public IdeaSecurity security() {
            return advice.position().security();
        }
    }

    record Watched(WatchIdea watch) implements BoardLine {
        @Override public String key() {
            return "watch:" + watch.security().key() + "|" + watch.above();
        }

        @Override public IdeaSecurity security() {
            return watch.security();
        }
    }

    /** An idea the user has just put aside; it can be brought back with one click until the next one goes. */
    record PutAside(IdeaEntry entry) implements BoardLine {
        @Override public String key() {
            return "aside:" + entry.idea().id();
        }
    }

    /**
     * What became of the ideas of the book altogether.
     *
     * @param title what is counted, e.g. "Alle Ideen" or the name of a source
     */
    record Balance(String title, IdeaResults results) implements BoardLine {
        @Override public String key() {
            return "balance";
        }

        @Override public boolean selectable() {
            return true;
        }
    }

    /** An idea of the book, however it stands or ended. */
    record Past(IdeaEntry entry) implements BoardLine {
        @Override public String key() {
            return "past:" + entry.idea().id();
        }

        @Override public IdeaSecurity security() {
            return entry.idea().security();
        }
    }

    /** The play money of one advisor, beside that of the others. */
    record Depot(AdvisorDepots all, AdvisorDepot depot) implements BoardLine {
        @Override public String key() {
            return IdeaTools.DEPOT + depot.advisor();
        }

        @Override public boolean selectable() {
            return true;
        }
    }

    /** An idea advisors bought, held or sold meanwhile. @param trades the purchase of each of them, the one with the best depot first */
    record Deal(List<DepotTrade> trades) implements BoardLine {
        @Override public String key() {
            return key(trades.getFirst());
        }

        static String key(DepotTrade trade) {
            return "deal:" + trade.entry().idea().id();
        }

        @Override public IdeaSecurity security() {
            return trades.getFirst().security();
        }
    }

    /** @param reason what stands behind it, for whoever wants to know more; empty for nothing */
    record Nothing(String sentence, String reason) implements BoardLine {
        @Override public String key() {
            return "nothing:" + sentence;
        }
    }

    String BUY = "Kaufen", HELD = "Halten oder Verkaufen", WATCH = "Beobachten";
    /** So many names stand in a tooltip. */
    int OTHERS = 5;

    /**
     * The whole list in its fixed order.
     *
     * @param meaning  what an idea is and what it is not
     * @param aside    the idea put aside last, or {@code null}
     * @param noDepot  why there are no positions to judge; empty when the depot is known and holds none
     */
    static List<BoardLine> of(IdeaBoard board, String meaning, IdeaEntry aside, String noDepot) {
        List<BoardLine> lines = new ArrayList<>();
        lines.add(new Heading(BUY, meaning + others(board)));
        board.buy().forEach(entry -> lines.add(new Buy(entry)));
        if (board.buy().isEmpty()) lines.add(new Nothing("Heute drängt sich nichts auf.", refusals(board)));
        if (aside != null && board.idea(aside.idea().id()).isEmpty()) lines.add(new PutAside(aside));
        lines.add(new Heading(HELD, "Was die Regeln zu dem sagen, was du hast, im Depot und im Übungskonto."));
        board.positions().forEach(advice -> lines.add(new Held(advice)));
        if (board.positions().isEmpty()) lines.add(new Nothing(noDepot.isEmpty() ? "Keine Positionen." : noDepot, ""));
        if (!board.watch().isEmpty()) {
            lines.add(new Heading(WATCH, "Fast eine Idee: Es fehlt noch ein Schritt des Kurses."));
            board.watch().forEach(watch -> lines.add(new Watched(watch)));
        }
        return lines;
    }

    /**
     * The idea book: the balance, what is still running, and what has ended, month by month, the latest first.
     *
     * @param title   what is counted, e.g. "Alle Ideen"
     * @param entries the ideas that are counted
     */
    static List<BoardLine> of(String title, IdeaResults results, Collection<IdeaEntry> entries) {
        List<BoardLine> lines = new ArrayList<>();
        lines.add(new Balance(title, results));
        List<IdeaEntry> open = entries.stream().filter(IdeaEntry::open).toList();
        if (!open.isEmpty()) {
            lines.add(new Heading("Laufen noch", "Sie werden bis zum Ziel, zum Stopp oder zum Ende ihrer Zeit verfolgt, auch wenn sie nicht mehr vorgeschlagen werden."));
            open.forEach(entry -> lines.add(new Past(entry)));
        }
        Map<YearMonth, List<IdeaEntry>> months = new TreeMap<>(Comparator.reverseOrder());
        entries.stream().filter(entry -> !entry.open()).forEach(entry -> months.computeIfAbsent(YearMonth.from(entry.outcome().day()), key -> new ArrayList<>()).add(entry));
        months.forEach((month, ended) -> {
            ended.sort(Comparator.comparing((IdeaEntry entry) -> entry.outcome().day()).thenComparing(entry -> entry.idea().createdAt()).reversed());
            IdeaResults.Line sum = IdeaResults.of(ended, id -> id, id -> id).all();
            lines.add(new Heading(MONTH.format(month), IdeaText.count(sum.closed(), "beendete Idee", "beendete Ideen") + ", " + Math.round(sum.gainRate())
                    + " % mit Gewinn, im Mittel " + IdeaText.percent(sum.mean()) + " nach Kosten"));
            ended.forEach(entry -> lines.add(new Past(entry)));
        });
        return lines;
    }

    /** The practice depots of the advisors, the best first, and below them what all of them did, the latest first. */
    static List<BoardLine> of(AdvisorDepots depots) {
        List<BoardLine> lines = new ArrayList<>();
        lines.add(new Heading("Übungsdepots der Berater", DepotText.MEANING));
        depots.depots().forEach(depot -> lines.add(new Depot(depots, depot)));
        lines.add(new Heading("Zuletzt", "Was die drei gekauft und verkauft haben, das Neueste zuerst."));
        depots.deals().forEach(trades -> lines.add(new Deal(trades)));
        if (depots.deals().isEmpty()) lines.add(new Nothing("Noch hat keiner etwas gekauft.", ""));
        return lines;
    }

    DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);

    /** The good ideas there was no place for, and how to see them. */
    private static String others(IdeaBoard board) {
        List<String> names = new ArrayList<>(board.refused().stream().filter(refused -> refused.rule().equals(IdeaSelection.OUTDONE)).map(refused -> refused.security().name()).toList());
        if (names.isEmpty()) return "";
        if (names.size() > OTHERS) {
            int more = names.size() - OTHERS + 1;
            names.subList(OTHERS - 1, names.size()).clear();
            names.add(more + " weitere");
        }
        String last = names.removeLast();
        return "\n\nGut genug " + (names.isEmpty() ? "wäre auch " : "wären auch " + String.join(", ", names) + " und ") + last
                + ". Blendest du hier eine Idee aus, rückt eine davon nach.";
    }

    /** Which rules kept the candidates out, for a day without an idea. */
    private static String refusals(IdeaBoard board) {
        List<String> parts = new ArrayList<>();
        // Whoever only waits for a step of the price has no reason of its own; it stands under "Beobachten".
        board.refused().stream().filter(refused -> !refused.reason().equals(refused.rule())).limit(6).forEach(refused -> parts.add(refused.security().name() + ": " + refused.reason()));
        return parts.isEmpty() ? "" : "Geprüft und verworfen:\n" + String.join("\n", parts);
    }
}
