package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;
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
 * shows either what suggests itself now, or the idea book with what became of it.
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

    /** @param reason what stands behind it, for whoever wants to know more; empty for nothing */
    record Nothing(String sentence, String reason) implements BoardLine {
        @Override public String key() {
            return "nothing:" + sentence;
        }
    }

    String BUY = "Kaufen", HELD = "Halten oder Verkaufen", WATCH = "Beobachten";

    /**
     * The whole list in its fixed order.
     *
     * @param meaning  what an idea is and what it is not
     * @param aside    the idea put aside last, or {@code null}
     * @param noDepot  why there are no positions to judge; empty when the depot is known and holds none
     */
    static List<BoardLine> of(IdeaBoard board, String meaning, IdeaEntry aside, String noDepot) {
        List<BoardLine> lines = new ArrayList<>();
        lines.add(new Heading(BUY, meaning));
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

    DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);

    /** Which rules kept the candidates out, for a day without an idea. */
    private static String refusals(IdeaBoard board) {
        List<String> parts = new ArrayList<>();
        // Whoever only waits for a step of the price has no reason of its own; it stands under "Beobachten".
        board.refused().stream().filter(refused -> !refused.reason().equals(refused.rule())).limit(6).forEach(refused -> parts.add(refused.security().name() + ": " + refused.reason()));
        return parts.isEmpty() ? "" : "Geprüft und verworfen:\n" + String.join("\n", parts);
    }
}
