package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaBoard;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the trade ideas say about a watched value: that a position should be closed or secured, that it is worth buying, or
 * which step of the price is still missing for that. A position in a warrant is told about on the warrant and on its share.
 */
public final class IdeaHints implements WatchHints.Source {
    private final Supplier<IdeaBoard> board;
    private final Function<Runnable, Subscription> changes;
    private final Function<HeldPosition, Optional<InstrumentRef>> paper;
    private final BooleanSupplier practising;

    /**
     * @param board      the ideas as they stand; never waits
     * @param changes    registers whoever wants to hear of new ones
     * @param paper      what is really held behind a position, e.g. the warrant; empty while nobody knows
     * @param practising whether the user works with a practice account at the moment, so that its positions count
     */
    public IdeaHints(Supplier<IdeaBoard> board, Function<Runnable, Subscription> changes, Function<HeldPosition, Optional<InstrumentRef>> paper,
                     BooleanSupplier practising) {
        this.board = board;
        this.changes = changes;
        this.paper = paper;
        this.practising = practising;
    }

    @Override public List<WatchHint> hints(Watched value) {
        IdeaBoard known = board.get();
        List<WatchHint> hints = new ArrayList<>();
        for (PositionAdvice advice : known.positions()) advice(value, advice).ifPresent(hints::add);
        known.buy().stream().filter(entry -> !entry.hidden() && about(value.entry(), entry.idea().security())).map(IdeaEntry::idea).findFirst()
                .ifPresent(idea -> hints.add(proposal(idea)));
        known.watch().stream().filter(idea -> about(value.entry(), idea.security())).findFirst().ifPresent(idea -> hints.add(missing(idea)));
        return hints;
    }

    private static boolean about(WatchlistEntry entry, IdeaSecurity security) {
        return !security.isin().isEmpty() && security.isin().equalsIgnoreCase(entry.isin().strip())
                || !security.instrumentId().isEmpty() && security.instrumentId().equalsIgnoreCase(entry.listing().instrumentId());
    }

    private static WatchHint hint(int rank, String text, String detail, IdeaSecurity security) {
        // The window with the ideas is told by the security which of them is meant.
        String id = security.instrumentId().isEmpty() ? security.isin() : security.instrumentId();
        Instrument share = new Instrument(id, security.name(), "", security.currency(), security.isin(), "", null, List.of());
        return new WatchHint(rank, WatchHint.Symbol.IDEA, text, detail, WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.IDEAS, share, null));
    }

    // --- What is held ----------------------------------------------------------------------------

    private Optional<WatchHint> advice(Watched value, PositionAdvice advice) {
        HeldPosition position = advice.position();
        boolean product = position.derivative();
        boolean itself = product ? paper.apply(position).filter(held -> sameSecurity(value.entry(), held)).isPresent() : about(value.entry(), position.security());
        if (!itself && !(product && about(value.entry(), position.security()))) return Optional.empty();
        Integer rank = switch (advice.action()) {
            case EXIT -> WatchHint.ACT - 5;
            case TAKE_PARTIAL -> WatchHint.TODAY + 4;
            case SWITCH -> WatchHint.TODAY + 2;
            case TRAIL_STOP -> WatchHint.LOOK - 5;
            // How much a position has gained tells more than that nothing is to be done.
            case LET_RUN -> WatchHint.KNOW - 1;
            case UNKNOWN -> null;
        };
        if (rank == null) return Optional.empty();
        // Who trades with real money is not to be startled by an exercise, nor the other way round.
        boolean aside = position.practice() != practising.getAsBoolean();
        if (aside) rank = Math.max(1, rank - 25);
        String text = itself ? advice.title() : ofProduct(advice);
        String where = position.practice() ? "Im Übungskonto" : "In deinem Depot";
        String detail = where + (product ? ", " + position.product() : "") + ": " + advice.sentence();
        return Optional.of(hint(rank, position.practice() && aside ? "Übung: " + text : text, detail, position.security()));
    }

    private static boolean sameSecurity(WatchlistEntry entry, InstrumentRef held) {
        if (!held.isin().isEmpty() && !entry.isin().isBlank()) return held.isin().equalsIgnoreCase(entry.isin().strip());
        return !held.instrumentId().isEmpty() && held.instrumentId().equalsIgnoreCase(entry.listing().instrumentId());
    }

    /** On the row of the share it has to be said that the advice is about the product on it. */
    private static String ofProduct(PositionAdvice advice) {
        String word = advice.position().needs() == null ? "Schein" : noun(advice.position().needs().word());
        return switch (advice.action()) {
            case EXIT -> word + " verkaufen";
            case TAKE_PARTIAL -> "Teilgewinn beim " + word;
            case LET_RUN -> word + " laufen lassen";
            default -> advice.title();
        };
    }

    /** "der Schein" without its article. */
    private static String noun(String word) {
        return word.substring(word.indexOf(' ') + 1);
    }

    // --- What could be bought --------------------------------------------------------------------

    private static WatchHint proposal(TradeIdea idea) {
        boolean rising = idea.direction() == IdeaDirection.RISING;
        String currency = idea.security().currency();
        String detail = idea.summary() + (idea.summary().endsWith(".") ? "" : ".") + " Einstieg " + IdeaText.price(idea.levels().entry(), currency) + ", Stopp "
                + IdeaText.price(idea.levels().stop(), currency) + ", Ziel " + IdeaText.price(idea.levels().target(), currency) + ".";
        // In whole numbers: the row is short, and the sentence behind it names the exact prices.
        String way = String.format(Locale.GERMANY, "%+.0f %%", (rising ? 1 : -1) * idea.levels().chancePercent()).replace('-', '\u2212');
        return hint(WatchHint.LOOK + 7, (rising ? "Kaufidee, Ziel " : "Idee nach unten, Ziel ") + way, detail, idea.security());
    }

    private static WatchHint missing(WatchIdea idea) {
        String mark = (idea.above() ? "über " : "unter ") + IdeaText.price(idea.mark(), idea.security().currency());
        String detail = idea.summary() + (idea.summary().endsWith(".") ? "" : ".") + " Zu einer Idee wird es erst bei einem "
                + (idea.atClose() ? "Schlusskurs " : "Kurs ") + mark + ".";
        return hint(WatchHint.SOON + 8, "Idee " + mark, detail, idea.security());
    }

    @Override public Subscription onChange(Runnable changed) {
        return changes.apply(changed);
    }
}
