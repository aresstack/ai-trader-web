package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.pullback.PullbackRadar;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.workspace.FxWorkspace;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What the window of the radar, its tools and its entry in the menus of other windows share. Another window leads to the
 * fall of a share with {@code research().find(PullbackDesk.class)} and {@link #show}.
 */
public final class PullbackDesk implements AutoCloseable {
    private static final Map<PullbackUniverse, TraderProfile.Market> MARKETS = Map.of(PullbackUniverse.USA, TraderProfile.Market.USA,
            PullbackUniverse.GERMANY, TraderProfile.Market.GERMANY, PullbackUniverse.EUROPE, TraderProfile.Market.EUROPE);

    private final PullbackRadar radar;
    private final PullbackFiles files;
    private final DeskMarkets markets;
    private final ResearchServices services;
    private final DerivativeAnalysis valuation;
    private final Clock clock;
    /** A key the user has just entered may bring the reason nobody knew before. */
    private final Subscription sources;
    /** The login brings prices, and a star or an order another stock. */
    private final Subscription stocks;
    private final List<Consumer<Instrument>> windows = new CopyOnWriteArrayList<>();
    private volatile Instrument viewed;
    private Instrument asked;

    /** @param valuation what a warrant is worth later; the one calculation of the program */
    PullbackDesk(PullbackRadar radar, PullbackFiles files, DeskMarkets markets, ResearchServices services, DerivativeAnalysis valuation, Clock clock) {
        this.radar = radar;
        this.files = files;
        this.markets = markets;
        this.services = services;
        this.valuation = valuation;
        this.clock = clock;
        sources = MarketIntel.get().onSourcesChanged(radar::askAgain);
        stocks = markets.follow(radar::lookAgain);
    }

    @Override public void close() {
        sources.close();
        stocks.close();
    }

    PullbackRadar radar() {
        return radar;
    }

    PullbackFiles files() {
        return files;
    }

    DeskMarkets markets() {
        return markets;
    }

    ResearchServices services() {
        return services;
    }

    DerivativeAnalysis valuation() {
        return valuation;
    }

    Clock clock() {
        return clock;
    }

    /** What the user trades; the defaults while nobody has said anything. */
    TraderProfile trader() {
        return services.find(TraderProfiles.class).map(TraderProfiles::current).orElseGet(TraderProfile::standard);
    }

    /** What the user buys, as the subject of a sentence about its end; empty for whoever buys the share itself. */
    String product() {
        return switch (trader().preferred()) {
            case WARRANT -> "Ein Optionsschein";
            case CERTIFICATE -> "Ein Zertifikat";
            case SHARE, ETF, KNOCK_OUT -> "";
        };
    }

    /** The stocks to show: what the user chose, otherwise what is open now. */
    PullbackUniverse universe() {
        return files.choices().universe().filter(markets::offered).orElseGet(this::open);
    }

    /** The market that is worth a look at this time of day, among those the user trades in. */
    PullbackUniverse open() {
        PullbackUniverse now = PullbackUniverse.byClock(clock.instant());
        Set<TraderProfile.Market> traded = trader().markets();
        if (traded.contains(MARKETS.get(now))) return now;
        return List.of(PullbackUniverse.USA, PullbackUniverse.GERMANY, PullbackUniverse.EUROPE).stream()
                .filter(region -> traded.contains(MARKETS.get(region)) && markets.offered(region)).findFirst().orElse(now);
    }

    // ---- one stock

    /** The stock whose fall the user has open; empty while there is none. */
    Optional<Instrument> viewed() {
        return Optional.ofNullable(viewed);
    }

    void view(Instrument instrument) {
        viewed = instrument;
    }

    /** Opens the window with the fall of this security, or of the share behind it. JavaFX thread. */
    public void show(FxWorkspace workspace, Instrument instrument) {
        ask(instrument);
        workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS));
    }

    /** Somebody wants to know why this one has fallen. An open window shows it now, one that opens next shows it then. JavaFX thread. */
    public synchronized void ask(Instrument instrument) {
        if (windows.isEmpty()) asked = instrument;
        else windows.getLast().accept(instrument);
    }

    /** A window that can show single stocks; it hears at once what was asked before it was open. */
    synchronized Subscription window(Consumer<Instrument> window) {
        windows.add(window);
        if (asked != null) window.accept(asked);
        asked = null;
        return () -> windows.remove(window);
    }
}
