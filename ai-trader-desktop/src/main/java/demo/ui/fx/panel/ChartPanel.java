package demo.ui.fx.panel;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.MultiTimeframeView;
import demo.ui.fx.timeframe.TimeframeSwitch;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.HBox;

import java.util.List;
import java.util.Optional;

/**
 * Chart following its group, with a switch beside the volume: off shows the classic chart (candles, bars, lines,
 * areas with indicators and drawings), on shows the multi-timeframe view of the same instrument in the same
 * window. Instrument, venue, geometry, group and the chart's own settings survive the switch; the state is part
 * of the panel's settings and therefore of the perspective.
 */
final class ChartPanel implements WorkspacePanel {
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final HistoricalChartView view;
    private final demo.ui.fx.present.ChartPresentation presentation;
    private final StackPane root = new StackPane();
    /** Whether the window shows the multi-timeframe view; each of the two views has a switch for it. */
    private final BooleanProperty analysis = new SimpleBooleanProperty(this, "analysis");
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Chart");
    private MultiTimeframeView timeframes;
    /** What a trade drawn in the chart comes to; null without a trading desk. */
    private demo.ui.fx.trading.TradeCard trade;
    /** The templates for how the chart looks, and what it looked like for the other kinds of security; null without templates. */
    private demo.ui.fx.chart.TemplateControl templates;
    private com.aresstack.aitrader.application.chart.template.TemplateTurns turns;
    private Selection selection;
    private PanelState state;
    private boolean applying;
    private boolean remembered;

    ChartPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        view = new HistoricalChartView(context.overview(), context.connection());
        presentation = new demo.ui.fx.present.ChartPresentation(view, this::choices);
        // Instrument search and drop come from the shared panel frame; the chart keeps its venue choice.
        view.setLinked(true);
        if (context.trades() != null) view.setTradeActivity(context.trades().activityProperty(),
                context.research().findOr(CurrencyRates.class, CurrencyRates.none()));
        if (context.chartTemplates() != null) {
            templates = new demo.ui.fx.chart.TemplateControl(context.chartTemplates(), new demo.ui.fx.chart.TemplateBar.Chart() {
                @Override public PanelSettings.ChartSettings now() {
                    return look();
                }

                @Override public void take(PanelSettings.ChartSettings settings) {
                    dress(settings);
                    // Whoever chooses how the chart looks wants to see it.
                    analysis.set(false);
                }
            }, () -> kind(selection));
            view.setTemplates(templates);
            turns = new com.aresstack.aitrader.application.chart.template.TemplateTurns(context.chartTemplates());
        }
        view.setOnSettingsChanged(settings -> workspace.execute(new WorkspaceCommand.KeepChart(this.state.panelId(), settings)));
        // A venue picked in the chart belongs to the window's instrument: its own, or its linked group's.
        // The workspace does not echo the change back to this panel, so the cached selection follows here,
        // e.g. for the analysis mode switched on afterwards.
        // An instrument that comes along without a venue of its own, e.g. from a linked window, is shown at the most
        // liquid one, if the setting is on; the other windows keep theirs.
        view.setListingPreference(context.listingPreference());
        view.setVenueOwner(this::owner);
        if (context.listingPreference() instanceof com.aresstack.aitrader.application.defaults.Defaults defaults) {
            view.setVenuePreselection(defaults::preselectChartListing);
        }
        view.setOnListingChosen(listing -> {
            if (selection != null && listing.instrumentId().equals(selection.instrument().id())) {
                selection = selection.withListing(listing);
            }
            // The share behind a warrant: the window's instrument keeps its own venue, only the choice is remembered.
            if (workspace.selection(this.state.selectionGroup()).filter(own -> !own.instrument().id().equals(listing.instrumentId())).isPresent()) {
                if (context.listingPreference() instanceof com.aresstack.aitrader.application.defaults.Defaults defaults) {
                    defaults.rememberManualChoice(listing.instrumentId(), listing.exchangeId());
                }
                return;
            }
            workspace.execute(new WorkspaceCommand.SelectListing(
                    this.state.selectionGroup(), listing, null, this.state.panelId()));
        });
        view.venueProperty().addListener((observable, before, venue) -> {
            if (selection != null && selection.listing() == null && timeframes != null && timeframes.isVisible()) showTimeframes();
        });
        if (context.indices() != null) {
            view.setIndexContributions(demo.ui.fx.chart.DesktopIndexContributions.of(context, workspace));
            view.setOnContributionsChanged(on -> workspace.execute(new WorkspaceCommand.ConfigureChart(
                    this.state.panelId(), null, null, null, null, null, null, null, on)));
        }
        if (context.securityInfo() != null) view.setFundamentals(context.securityInfo());
        view.setComparisons(demo.ui.fx.chart.DesktopComparisons.of(context));
        view.setOnAskAdvisor(this::askAdvisor);
        view.setPatternRecords(new demo.ui.fx.research.evidence.PatternRecords(context.research(), view,
                () -> selection == null ? null : selection.instrument()));
        view.setOnPatternSettings(() -> context.research().find(demo.ui.fx.settings.SettingsWindow.class)
                .ifPresent(settings -> settings.show(view.getScene().getWindow(), "patterns")));
        view.setSpotActions(price -> selection == null ? List.of() : context.research().find(InstrumentActions.class)
                .map(actions -> actions.items(new InstrumentActions.Target(selection.instrument(), selection.listing(), price,
                        com.aresstack.aitrader.application.workspace.PanelKind.CHART, view))).orElse(List.of()));
        view.setDrawingActions(this::drawingActions);
        if (context.trading() != null) {
            trade = new demo.ui.fx.trading.TradeCard(context, workspace, view.chart(), view::instrument, view::listing, this::owner);
            view.chart().setCompanion(trade);
        }
        context.research().find(com.aresstack.aitrader.application.chart.PriceLines.class).ifPresent(lines -> view.setPriceLines(lines, this::owner));
        context.research().find(com.aresstack.aitrader.application.chart.ChartEvents.class).ifPresent(view::setEvents);
        view.events().setOnAskAdvisor(this::askAdvisor);
        view.trend().setRecords(new demo.ui.fx.chart.TrendRecords(context.research()));
        root.getChildren().add(view);
        view.setViewSwitch(new TimeframeSwitch(analysis));
        analysis.addListener((observable, oldValue, on) -> {
            if (applying) return;
            workspace.execute(new WorkspaceCommand.ConfigureChart(this.state.panelId(), null, null, null, null, null, null, on));
        });
        view.titleProperty().addListener((observable, oldValue, value) -> retitle());
        apply(state);
        showLastState();
    }

    /** The security the window belongs to: in that of a warrant the chart shows its share. */
    private com.aresstack.aitrader.domain.Instrument owner() {
        return workspace.selection(state.selectionGroup()).map(Selection::instrument).orElse(null);
    }

    /** An alarm for the moment the price comes to a drawn line; a note or a circle has none. */
    private java.util.List<javafx.scene.control.MenuItem> drawingActions(demo.ui.fx.HistoricalChartView.DrawingSpot spot) {
        if (com.aresstack.aitrader.analysis.drawing.ChanceRiskTool.ID.equals(spot.drawing().tool())) return tradeActions(spot.drawing());
        var alarms = context.research().find(demo.ui.fx.research.alerts.AlertActions.class).orElse(null);
        if (alarms == null || selection == null || !demo.ui.fx.research.alerts.AlertActions.touchable(spot.drawing())) return java.util.List.of();
        var item = new javafx.scene.control.MenuItem("Alarm bei Berührung …");
        item.setId("drawing-alarm");
        item.setOnAction(event -> alarms.onDrawing(view, spot.screenX(), spot.screenY(), selection.instrument(), selection.listing(), spot.drawing(),
                spot.price(), view.settings().period()));
        return java.util.List.of(item);
    }

    /** A drawn trade goes on in the trade plan, in the practice account or with the advisor. */
    private java.util.List<javafx.scene.control.MenuItem> tradeActions(com.aresstack.aitrader.analysis.drawing.Drawing drawing) {
        java.util.List<javafx.scene.control.MenuItem> items = new java.util.ArrayList<>(trade == null ? java.util.List.of() : trade.menuItems());
        MenuItem ask = new MenuItem("Berater fragen");
        ask.setId("trade-ask-advisor");
        ask.setOnAction(event -> demo.ui.fx.assistant.AdvisorComposer.get().attach(new com.aresstack.aitrader.application.advisors.AdvisorAttachment(
                demo.ui.fx.assistant.Suggestions.DRAWN_TRADE, "Chance und Risiko", shown().append(view.chart().companionWords(drawing)).append("\nZeichnung ")
                        .append(drawing.id()).append(" · chart_read liest sie mit ihren Kursen, view_point mit dieser Id als target zeigt sie.").toString())));
        items.add(ask);
        return items;
    }

    /**
     * A chart restored before the login shows the candles it showed last for the instrument it
     * waits for, instead of an empty window; the connection replaces them.
     */
    private void showLastState() {
        var waiting = selection != null ? java.util.Optional.<String>empty()
                : workspace.pendingSelection(state.selectionGroup()).flatMap(this::lastVenue);
        if (waiting.isEmpty()) view.stopWaiting();
        remembered = waiting.isPresent() && view.showRemembered(waiting.get());
    }

    /** Where the instrument the window waits for was charted last; for a warrant whose share is shown, where that one was. */
    private java.util.Optional<String> lastVenue(com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference reference) {
        var links = context.research().findOr(com.aresstack.aitrader.application.product.ProductLinks.class,
                com.aresstack.aitrader.application.product.ProductLinks.none());
        var underlying = state.showsUnderlying() ? links.find(reference.instrument()).underlying() : java.util.Optional.<com.aresstack.aitrader.domain.Instrument>empty();
        if (underlying.isEmpty()) return java.util.Optional.ofNullable(reference.listingId());
        PanelSettings.ChartSettings now = view.settings();
        return demo.ui.fx.chart.ChartMemory.get().lastVenue(underlying.get().id(), now.range(), now.period());
    }

    @Override public boolean showsLastState() {
        return remembered && view.isVisible();
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new java.util.ArrayList<>(view.optionsMenu());
        MenuItem thesis = new MenuItem("These erstellen");
        thesis.setDisable(selection == null);
        thesis.setOnAction(event -> {
            if (selection != null) demo.ui.fx.trading.TradingActions.planFor(context, workspace, selection.instrument(),
                    selection.listing(), "", "", null);
        });
        items.add(new javafx.scene.control.SeparatorMenuItem());
        items.add(thesis);
        MenuItem legend = new MenuItem(view.signalMarks().isEmpty() ? "Keine Signale des Handelsplans für dieses Wertpapier"
                : view.signalMarks().size() + " Signale des Handelsplans: Raute = bestätigt, Punkt = ausgeführt");
        legend.setDisable(true);
        items.add(legend);
        return items;
    }

    /**
     * Range, interval and style, which the chart offers in its settings menu and, where the window is wide
     * enough, in its rows. They are set through the workspace like every other change of these settings.
     */
    private List<demo.ui.fx.present.Presentable.Choice> choices() {
        PanelSettings.ChartSettings now = view.settings();
        String id = state.panelId();
        List<demo.ui.fx.present.Presentable.Choice> choices = new java.util.ArrayList<>();
        choices.add(new demo.ui.fx.present.Presentable.Choice("Zeitraum", now.range().toString(),
                java.util.Arrays.stream(com.aresstack.aitrader.domain.ChartRange.values()).map(com.aresstack.aitrader.domain.ChartRange::toString).toList(),
                label -> java.util.Arrays.stream(com.aresstack.aitrader.domain.ChartRange.values()).filter(range -> range.toString().equals(label))
                        .findFirst().ifPresent(range -> workspace.execute(new WorkspaceCommand.ConfigureChart(id, null, range, null, null, null))),
                "Chart-Einstellungen > Zeitraum"));
        choices.add(new demo.ui.fx.present.Presentable.Choice("Intervall", com.aresstack.aitrader.domain.ChartRange.periodLabel(now.period()),
                now.range().periods().stream().map(com.aresstack.aitrader.domain.ChartRange::periodLabel).toList(),
                label -> now.range().periods().stream().filter(period -> com.aresstack.aitrader.domain.ChartRange.periodLabel(period).equals(label))
                        .findFirst().ifPresent(period -> workspace.execute(new WorkspaceCommand.ConfigureChart(id, null, null, period, null, null))),
                "Chart-Einstellungen > Intervall"));
        choices.add(new demo.ui.fx.present.Presentable.Choice("Darstellung", now.style().toString(),
                java.util.Arrays.stream(com.aresstack.aitrader.domain.ChartStyle.values()).map(com.aresstack.aitrader.domain.ChartStyle::toString).toList(),
                label -> java.util.Arrays.stream(com.aresstack.aitrader.domain.ChartStyle.values()).filter(style -> style.toString().equals(label))
                        .findFirst().ifPresent(style -> workspace.execute(new WorkspaceCommand.ConfigureChart(id, null, null, null, style, null))),
                "Chartstil > " + now.style()));
        if (templates != null) choices.addAll(templates.choices("Chart-Einstellungen"));
        choices.addAll(view.trend().choices("Chart-Einstellungen"));
        choices.addAll(view.events().choices());
        return choices;
    }

    /**
     * Hands a pattern of this chart to the advisor in front, like a file attached to a message: its name, where
     * it lies and its values, with this window's id and the pattern's id, so the advisor can read and frame it.
     */
    private void askAdvisor(com.aresstack.aitrader.analysis.pattern.PatternMatch match) {
        boolean candle = match.kind().category() == com.aresstack.aitrader.analysis.pattern.PatternCategory.CANDLE;
        StringBuilder details = shown();
        details.append(demo.ui.fx.present.ChartPresentation.describe(match, view.chart().candles())).append('\n');
        details.append("Muster-Id ").append(demo.ui.fx.chart.PatternLayer.id(match))
                .append(" · view_point mit dieser Id als target rahmt genau dieses Muster ein; view_read mit dieser Id "
                        + "als containing liest es. Die Id gilt auch, wenn die Musterliste des Fensters gekürzt ist.");
        demo.ui.fx.assistant.AdvisorComposer.get().attach(new com.aresstack.aitrader.application.advisors.AdvisorAttachment(
                candle ? demo.ui.fx.assistant.Suggestions.CANDLE_PATTERN : demo.ui.fx.assistant.Suggestions.CHART_PATTERN,
                match.kind().label(), details.toString()));
    }

    /** The same for something that happened to the security: what the box beside its mark says. */
    private void askAdvisor(com.aresstack.aitrader.application.chart.ChartEvents.Event event, String description) {
        boolean news = event.kind() == com.aresstack.aitrader.application.chart.ChartEvents.Kind.NEWS;
        demo.ui.fx.assistant.AdvisorComposer.get().attach(new com.aresstack.aitrader.application.advisors.AdvisorAttachment(
                news ? demo.ui.fx.assistant.Suggestions.NEWS_ITEM : demo.ui.fx.assistant.Suggestions.CHART_EVENT, event.title(),
                shown().append(event.kind().label()).append(" · ").append(description).append("\nId der Marke ")
                        .append(demo.ui.fx.present.ChartPresentation.id(event)).append(" · view_point mit dieser Id als target zeigt die Marke.").toString()));
    }

    /** What the chart shows, as the first line of what an advisor gets. */
    private StringBuilder shown() {
        StringBuilder details = new StringBuilder("Fenster ").append(state.panelId()).append(" (Chart)");
        if (selection != null) {
            var instrument = selection.instrument();
            details.append(" · ").append(instrument.name());
            if (!instrument.wkn().isBlank()) details.append(" · WKN ").append(instrument.wkn());
            if (!instrument.isin().isBlank()) details.append(" · ISIN ").append(instrument.isin());
        }
        PanelSettings.ChartSettings now = view.settings();
        return details.append(" · Zeitraum ").append(now.range()).append(" · Intervall ")
                .append(com.aresstack.aitrader.domain.ChartRange.periodLabel(now.period())).append('\n');
    }

    @Override public demo.ui.fx.present.Presentable presentable() {
        return timeframes != null && timeframes.isVisible() ? timeframes.presentation() : presentation;
    }

    /** Price and change stand centred in the title bar; the chart's own row is free for the indicators. */
    @Override public List<Node> headerControls() {
        Region before = new Region(), after = new Region();
        HBox.setHgrow(before, Priority.ALWAYS);
        HBox.setHgrow(after, Priority.ALWAYS);
        return List.of(before, demo.ui.fx.ui.PanelHeader.orInCard(view.titleQuote(), view::cardQuote), after);
    }

    @Override public void apply(PanelState updated) {
        boolean other = state.showsUnderlying() != updated.showsUnderlying();
        state = updated;
        boolean on = false;
        if (updated.settings() instanceof PanelSettings.ChartSettings settings) {
            view.applySettings(settings);
            view.setContributions(settings.contributions());
            on = settings.analysis();
        }
        applying = true;
        try {
            analysis.set(on);
        } finally {
            applying = false;
        }
        showAnalysis(on);
        if (other && selection == null) showLastState();
    }

    /** Swap the window's content; the analysis view is created on first use and fed the current selection. */
    private void showAnalysis(boolean on) {
        if (on) {
            if (timeframes == null) {
                timeframes = new MultiTimeframeView(context.overview(), context.connection());
                timeframes.trend().setRecords(new demo.ui.fx.chart.TrendRecords(context.research()));
                timeframes.setViewSwitch(new TimeframeSwitch(analysis), view.viewSwitchX());
                root.getChildren().add(timeframes);
            }
            showTimeframes();
            timeframes.setVisible(true);
            view.setVisible(false);
        } else {
            if (timeframes != null) timeframes.setVisible(false);
            view.setVisible(true);
        }
        retitle();
    }

    /** The analysis of what is selected. The share behind a warrant comes without a venue: then it is the one the chart finds. */
    private void showTimeframes() {
        if (selection == null) timeframes.show(null, null);
        else timeframes.show(selection.instrument(), selection.listingIfKnown().or(() -> Optional.ofNullable(view.venueProperty().get())
                .filter(venue -> venue.instrumentId().equals(selection.instrument().id()))).orElse(null));
    }

    private long signalRequest;

    /** The plan's entry and exit signals for the shown instrument, loaded by itself; none without a plan. */
    private void loadSignalMarks(Selection selected) {
        long request = ++signalRequest;
        view.setSignalMarks(List.of());
        if (selected == null || context.trading() == null) return;
        context.worker().execute(() -> {
            List<demo.ui.fx.chart.CandleChart.SignalMark> marks;
            try {
                marks = demo.ui.fx.trading.PlanSignalMarks.load(context.trading(), selected.instrument(), selected.listing());
            } catch (RuntimeException unavailable) {
                marks = List.of();
            }
            List<demo.ui.fx.chart.CandleChart.SignalMark> loaded = marks;
            javafx.application.Platform.runLater(() -> {
                if (request == signalRequest) view.setSignalMarks(loaded);
            });
        });
    }

    private void retitle() {
        boolean on = timeframes != null && timeframes.isVisible();
        title.set(on ? timeframes.titleProperty().getValue() : view.titleProperty().getValue());
    }

    @Override public void selectionChanged(Selection selected) {
        selection = selected;
        if (selected == null) {
            view.showSelection(null, null);
            showLastState();
        } else {
            remembered = false;
            // Before anything is loaded: an index may start with another period than a share.
            if (turns != null) dress(turns.turn(kind(selected), look()));
            view.showSelection(selected.instrument(), selected.listing(), selected.venueChosen());
        }
        loadSignalMarks(selected);
        if (timeframes != null && timeframes.isVisible()) {
            showTimeframes();
            retitle();
        }
    }

    /** What the window was opened for: the warrant itself, also while the chart shows the share behind it. */
    private com.aresstack.aitrader.application.chart.template.ChartedKind kind(Selection shown) {
        return shown == null ? null : com.aresstack.aitrader.application.chart.template.ChartedKind.of(
                workspace.selection(state.selectionGroup()).orElse(shown).instrument());
    }

    /** Everything about how the chart looks. */
    private PanelSettings.ChartSettings look() {
        return view.settings().withContributions(view.contributions());
    }

    private void dress(PanelSettings.ChartSettings wanted) {
        if (wanted.equals(look())) return;
        view.applySettings(wanted);
        view.setContributions(wanted.contributions());
        workspace.execute(new WorkspaceCommand.DressChart(state.panelId(), wanted));
    }

    @Override public void close() {
        if (turns != null) turns.close();
        if (trade != null) trade.close();
        view.close();
        if (timeframes != null) timeframes.close();
    }
}
