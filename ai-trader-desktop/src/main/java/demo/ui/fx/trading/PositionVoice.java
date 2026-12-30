package demo.ui.fx.trading;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notice.Action;
import com.aresstack.aitrader.application.notify.Notice.Kind;
import com.aresstack.aitrader.application.notify.Notice.Move;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.trading.position.PositionNote;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.PositionNote.Topic;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.application.trading.position.PositionNotices;
import com.aresstack.aitrader.application.trading.position.PositionNotices.Occasion;
import com.aresstack.aitrader.application.trading.position.WatchedPosition;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns what there is to say about positions with a trade plan into notices. A click on one shows the position, its
 * button does what helps, as far as that is in the user's hands: a sale is filled in, never sent.
 */
final class PositionVoice implements PositionNotices.Voice {
    /** Up to so many positions get a notice each, more of them share one. */
    private static final int SEPARATE = 2;
    private static final String SEVERAL = "positions";
    /** What a notice can help with by itself; for the rest there is the window. */
    private static final Set<Step> HELPS = EnumSet.of(Step.SELL, Step.SELL_PART, Step.ORDERS);

    private final Notifications notifications;
    private final Function<String, Runnable> place;
    private final BiConsumer<WatchedPosition, PositionNote> help;
    private final Clock clock;

    /**
     * @param place what brings a position on screen, by its key; with {@code null} for all of them
     * @param help  does what a note offers; called on any thread
     */
    PositionVoice(Notifications notifications, Function<String, Runnable> place, BiConsumer<WatchedPosition, PositionNote> help, Clock clock) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.place = Objects.requireNonNull(place, "place");
        this.help = Objects.requireNonNull(help, "help");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public void tell(List<Occasion> occasions) {
        Instant now = clock.instant();
        if (occasions.size() <= SEPARATE) {
            occasions.forEach(occasion -> notifications.tell(notice(occasion, now)));
            return;
        }
        String lines = occasions.stream().map(one -> title(one.held(), one.note())).collect(Collectors.joining("\n"));
        boolean pressing = occasions.stream().anyMatch(one -> one.note().urgency() == Urgency.ACT);
        notifications.tell(new Notice(SEVERAL, pressing ? Kind.ALARM : Kind.NEWS, occasions.size() + " Positionen brauchen eine Entscheidung", lines, null, now, place.apply(null))
                .saying(occasions.size() + " deiner Positionen brauchen eine Entscheidung."));
    }

    private Notice notice(Occasion occasion, Instant now) {
        WatchedPosition held = occasion.held();
        PositionNote note = occasion.note();
        Notice notice = new Notice(occasion.id(), note.urgency() == Urgency.ACT ? Kind.ALARM : Kind.NEWS, title(held, note), text(held, note), held.position().instrument(), now,
                place.apply(held.position().key())).moving(move(held, note)).saying(spoken(held, note));
        return HELPS.contains(note.step()) ? notice.offering(Action.of(note.action(), () -> help.accept(held, note))) : notice;
    }

    private static String title(WatchedPosition held, PositionNote note) {
        return PositionWords.name(held) + ": " + note.title();
    }

    /** One share can be held in several ways, also with play money, so it says which pieces it is about. */
    private static String text(WatchedPosition held, PositionNote note) {
        String paper = PositionWords.paper(held);
        return (note.text() + " Es geht um " + PositionWords.pieces(held.position().quantity()) + (paper.isEmpty() ? "" : " " + paper)
                + (held.position().practising() ? " im " + PositionWords.place(held.position()) : " in deinem Depot") + ".").strip();
    }

    private static Move move(WatchedPosition held, PositionNote note) {
        boolean stop = note.topic() == Topic.STOP, target = note.topic() == Topic.TARGET;
        return !stop && !target ? Move.NONE : target == held.range().rising() ? Move.UP : Move.DOWN;
    }

    private static String spoken(WatchedPosition held, PositionNote note) {
        String name = PositionWords.name(held);
        return switch (note.topic()) {
            case STOP -> "Bei " + name + " ist dein Stopp erreicht.";
            case TARGET -> name + " hat dein Ziel erreicht.";
            case TIME_UP -> note.urgency() == Urgency.ACT ? "Bei " + name + " ist die geplante Zeit um." : "Heute ist der letzte geplante Tag für " + name + ".";
            default -> "Dein Handelsplan sagt, dass du " + name + " verkaufen solltest.";
        };
    }

    @Override public void settle(String id) {
        notifications.settle(id);
    }
}
