package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.pullback.PullbackList;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Which fall the window shows as long as the user has not decided. What it has chosen belongs to the list it was chosen
 * from: another market or span is a new choice, and what was chosen from an unfinished list is looked at once more when
 * the list is finished. Rules only, nothing is drawn here.
 */
final class FirstLook {
    /** After that long whoever has looked at a fall is in the middle of reading. */
    static final Duration READING = Duration.ofSeconds(10);

    /**
     * @param day      trading day of the list
     * @param finished whether the list was finished
     * @param at       when it was chosen first, in nanoseconds
     */
    private record Choice(PullbackUniverse universe, PullbackSpan span, LocalDate day, boolean finished, String isin, long at) {
        private boolean from(PullbackList list) {
            return universe.equals(list.universe()) && span == list.span();
        }
    }

    private Choice choice;
    private boolean decided;

    /** The user has picked a fall, has asked about one or has begun to read. From now on nothing is chosen for him. */
    void decided() {
        decided = true;
    }

    /** Whether nobody has chosen from this list yet, neither the user nor the window. */
    boolean open(PullbackList list) {
        return !decided && (choice == null || !choice.from(list));
    }

    /**
     * The fall to turn to now; empty when what is shown stays.
     *
     * @param shown the rows in the table
     * @param focus what the other windows show
     * @param now   in nanoseconds
     */
    Optional<Pullback> next(PullbackList list, List<Pullback> shown, String focus, long now) {
        if (decided) return Optional.empty();
        boolean open = open(list), finished = list.progress().state() != PullbackList.State.LOADING;
        if (!open && (!finished || choice.finished() && Objects.equals(choice.day(), list.day()))) return Optional.empty();
        Optional<Pullback> first = PullbackRows.first(list, shown, focus);
        if (first.isEmpty()) return first;
        boolean turns = open || takesOver(first.get(), shown, now);
        choice = new Choice(list.universe(), list.span(), list.day(), finished, turns ? first.get().isin() : choice.isin(), open ? now : choice.at());
        return turns ? first : Optional.empty();
    }

    /** Right after the first choice always. Later somebody may be reading, and only what is hardly worth it gives way. */
    private boolean takesOver(Pullback first, List<Pullback> shown, long now) {
        if (first.isin().equals(choice.isin())) return false;
        boolean early = now - choice.at() < READING.toNanos();
        return early || first.clear() && PullbackRows.find(shown, choice.isin()).filter(Pullback::clear).isEmpty();
    }
}
