package demo.ui.fx.panel;

import com.aresstack.aitrader.application.exchanges.ExchangeBoard;
import com.aresstack.aitrader.application.exchanges.ExchangeComparison;
import com.aresstack.aitrader.application.exchanges.Freshness;
import com.aresstack.aitrader.application.exchanges.VenueMark;
import com.aresstack.aitrader.application.exchanges.VenueQuote;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.venue.VenueGaps;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.product.ProductLink;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.NotedComboBox;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Tooltip;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The exchange a window shows its instrument on, in the title bar: the same choice in every window that follows one
 * exchange. The exchanges are looked up by themselves; with only one there is nothing to choose and the choice is grey.
 * The open list says how much is traded at each of them, or why there is no good price ({@link VenueMark}).
 */
public final class VenueChoice extends NotedComboBox<Listing> implements AutoCloseable {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final Supplier<PanelState> state;
    private final Consumer<Listing> chosen;
    /** What the exchanges send while somebody looks at the list. */
    private final LiveFeeds feeds;
    private final ExchangeComparison comparison;
    private final Clock clock;
    private final ChangeListener<ConnectionController.State> connected = (observable, before, now) -> {
        if (now == ConnectionController.State.CONNECTED) load();
    };
    private Instrument instrument;
    private Listing listing;
    private long request;
    private boolean updating;
    private boolean loaded;
    private boolean closed;

    /** @param chosen told when the user picks another exchange; the rest of the group follows by itself */
    public VenueChoice(DesktopContext context, FxWorkspace workspace, Supplier<PanelState> state, Consumer<Listing> chosen) {
        super(InstrumentText::venue);
        this.context = context;
        this.workspace = workspace;
        this.state = state;
        this.chosen = chosen;
        clock = context.trading().environment().clock();
        comparison = new ExchangeComparison(context.overview()::listings, context.overview()::subscribeMarketData, clock, ExchangeComparison.DEFAULT_STALE_AFTER);
        feeds = new LiveFeeds(context.worker(), failure -> { });
        lookedAtProperty().addListener((observable, before, looking) -> listen());
        setAccessibleText("Handelsplatz");
        setDisable(true);
        explain();
        valueProperty().addListener((observable, before, value) -> {
            if (updating || value == null || value.equals(listing)) return;
            listing = value;
            chosen.accept(value);
            // The exchange belongs to the window's instrument: its own, or its linked group's, like the chart.
            PanelState panel = state.get();
            workspace.execute(new WorkspaceCommand.SelectListing(panel.selectionGroup(), value, null, panel.panelId()));
        });
        context.connection().stateProperty().addListener(connected);
    }

    public void show(Selection selection) {
        Instrument next = selection == null ? null : selection.instrument();
        listing = selection == null ? null : selection.listing();
        boolean other = next == null ? instrument != null : instrument == null || !next.id().equals(instrument.id());
        instrument = next;
        if (other) {
            loaded = false;
            notesProperty().set(Map.of());
            offer(listing == null ? List.of() : List.of(listing));
            load();
            listen();
        } else {
            offer(new ArrayList<>(getItems()));
        }
    }

    /** The exchanges are asked only while somebody looks at the list. */
    private void listen() {
        feeds.end();
        if (!lookedAtProperty().get() || instrument == null) return;
        ProductLink link = context.research().findOr(ProductLinks.class, ProductLinks.none()).focus(instrument);
        feeds.<ExchangeBoard>follow((value, failure) -> comparison.open(link.instrument(), value), board -> note(board, link));
    }

    /** What an exchange said the last time stands there until it says something new. */
    private void note(ExchangeBoard board, ProductLink link) {
        Map<Listing, Note> notes = new HashMap<>(notesProperty().get());
        for (Listing venue : getItems()) {
            VenueQuote quote = board.row(venue.id()).orElse(null);
            if (quote == null || quote.freshness() == Freshness.WAITING && notes.containsKey(venue)) continue;
            VenueMark mark = VenueMark.of(quote, link, clock.instant(), ZoneId.systemDefault());
            notes.put(venue, new Note(mark.words(), !mark.usable()));
        }
        notesProperty().set(notes);
    }

    private void load() {
        Instrument target = instrument;
        long version = ++request;
        if (target == null || loaded || closed || context.connection().state() != ConnectionController.State.CONNECTED) return;
        context.worker().execute(() -> {
            List<Listing> found;
            try {
                found = context.overview().listings(target);
            } catch (RuntimeException unavailable) {
                found = List.of();
            }
            List<Listing> result = found;
            Platform.runLater(() -> {
                if (closed || request != version) return;
                loaded = !result.isEmpty();
                offer(new ArrayList<>(result));
            });
        });
    }

    private void offer(List<Listing> listings) {
        List<Listing> offered = new ArrayList<>(listings);
        if (listing != null && !offered.contains(listing)) offered.add(0, listing);
        updating = true;
        try {
            if (!offered.equals(getItems())) getItems().setAll(offered);
            setValue(listing);
        } finally {
            updating = false;
        }
        setDisable(offered.size() < 2);
        explain();
    }

    private void explain() {
        String says = instrument == null ? "Handelsplatz" : getItems().size() < 2 && loaded
                ? "Dieser Wert wird nur an diesem Handelsplatz gehandelt." : "Handelsplatz wechseln";
        List<String> gaps = loaded ? VenueGaps.of(instrument, getItems()) : List.of();
        setTooltip(new Tooltip(gaps.isEmpty() ? says : says + "\n" + String.join("\n", gaps)));
    }

    @Override public void close() {
        closed = true;
        request++;
        feeds.close();
        context.connection().stateProperty().removeListener(connected);
    }
}
