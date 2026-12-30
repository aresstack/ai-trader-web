package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;

/** The way into the trading journal for the rest of the program, found in the research services. */
public final class JournalDesk implements AutoCloseable {
    private final Journal journal;
    private final Clock clock;
    private final Supplier<Optional<ActiveDesk>> windows;
    private final Runnable closing;
    private final ReadOnlyObjectWrapper<String> wanted = new ReadOnlyObjectWrapper<>();

    JournalDesk(Journal journal, Clock clock, Supplier<Optional<ActiveDesk>> windows, Runnable closing) {
        this.journal = journal;
        this.clock = clock;
        this.windows = windows;
        this.closing = closing;
    }

    public Journal journal() {
        return journal;
    }

    Clock clock() {
        return clock;
    }

    /** The trade somebody outside the window asked to see; the window shows it and stays where it is otherwise. */
    ReadOnlyObjectProperty<String> wantedProperty() {
        return wanted.getReadOnlyProperty();
    }

    /** The newest trade with a paper, a running one first; empty when it was never traded. */
    public Optional<JournalTrade> latest(Instrument instrument) {
        if (instrument == null) return Optional.empty();
        InstrumentRef paper = InstrumentRef.of(instrument);
        var trades = journal.pages().stream().filter(page -> !page.book().past()).flatMap(page -> page.trades().trades().stream())
                .filter(trade -> trade.instrument().sameInstrument(paper)).toList();
        return trades.stream().filter(trade -> !trade.closed()).findFirst().or(() -> trades.stream().findFirst());
    }

    /** Brings the window on screen with this trade; from any thread. */
    public void show(String tradeId) {
        Platform.runLater(() -> {
            wanted.set(null);
            wanted.set(tradeId);
            windows.get().map(ActiveDesk::get).ifPresent(desk -> desk.execute(WorkspaceCommand.OpenPanel.of(PanelKind.JOURNAL)));
        });
    }

    @Override public void close() {
        closing.run();
    }
}
