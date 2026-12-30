package demo.ui.fx.panel;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.LiveNewsView;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;

import java.util.ArrayList;
import java.util.List;

/** Headlines, optionally restricted to the group's instrument when the provider tags them. */
final class NewsPanel implements WorkspacePanel {
    private final LiveNewsView view;
    private final DesktopContext context;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Nachrichten");
    private final CheckMenuItem onlySelected = new CheckMenuItem("Nur ausgewähltes Instrument");
    private final com.aresstack.aitrader.application.port.Subscription events;
    private final com.aresstack.aitrader.application.news.NewsInGerman german;
    private PanelState state;

    private final FxWorkspace tradingWorkspace;

    NewsPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.tradingWorkspace = workspace;
        view = new LiveNewsView(context.news(), context.articles(), context.connection());
        german = context.research().findOr(com.aresstack.aitrader.application.news.NewsInGerman.class, com.aresstack.aitrader.application.news.NewsInGerman.none());
        view.setGerman(german);
        onlySelected.setOnAction(event -> workspace.execute(
                new WorkspaceCommand.ConfigureNews(this.state.panelId(), onlySelected.isSelected())));
        view.showFilterToggle(true);
        view.setOnOnlySelectedChanged(value -> workspace.execute(
                new WorkspaceCommand.ConfigureNews(this.state.panelId(), value)));
        view.setOnFiltersChanged(filters -> workspace.execute(new WorkspaceCommand.ConfigureNews(
                this.state.panelId(), null, filters.period(), filters.sources(), filters.countries())));
        events = workspace.onEvent(event -> {
            if (event instanceof com.aresstack.aitrader.application.workspace.WorkspaceEvent.NewsArticleOpened opened) {
                view.openArticle(opened.articleId());
            }
        });
        view.setOnAskAdvisor(this::askAdvisor);
        apply(state);
    }

    /** Hands a headline to the advisor in front, attached to the next question like a file. */
    private void askAdvisor(com.aresstack.aitrader.domain.NewsHeadline headline) {
        String original = headline.headline() == null ? "" : headline.headline().strip();
        // The advisor finds the row by its words, so they are the ones on screen.
        String text = german.shown(original);
        String name = text.length() > 48 ? text.substring(0, 47).stripTrailing() + "…" : text;
        if (name.isEmpty()) return;
        StringBuilder details = new StringBuilder("Fenster ").append(state.panelId()).append(" (Nachrichten)");
        if (!headline.source().isBlank()) details.append(" · Quelle ").append(headline.source());
        if (headline.time() != null) {
            details.append(" · ").append(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                    .withZone(java.time.ZoneId.systemDefault()).format(headline.time()));
        }
        details.append("\nÜberschrift: ").append(text);
        if (!text.equals(original)) details.append("\nIm Original: ").append(original);
        details.append("\nview_read liest die Meldungen dieses Fensters, view_point rahmt diese mit Worten aus der Überschrift ein.");
        demo.ui.fx.assistant.AdvisorComposer.get().attach(new com.aresstack.aitrader.application.advisors.AdvisorAttachment(
                demo.ui.fx.assistant.Suggestions.NEWS_ITEM, name, details.toString()));
    }

    @Override public Node node() {
        return view;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        items.add(onlySelected);
        items.add(new SeparatorMenuItem());
        MenuItem thesis = new MenuItem("These aus der gewählten Meldung erstellen");
        com.aresstack.aitrader.domain.NewsHeadline chosen = view.selectedHeadline();
        com.aresstack.aitrader.application.workspace.Selection focus = tradingWorkspace.focusSelection().orElse(null);
        thesis.setDisable(chosen == null || focus == null);
        thesis.setOnAction(event -> demo.ui.fx.trading.TradingActions.planFor(context, tradingWorkspace, focus.instrument(),
                focus.listing(), chosen.headline(), chosen.source(), chosen.time()));
        items.add(thesis);
        items.add(new SeparatorMenuItem());
        items.addAll(view.languageOptions());
        items.addAll(view.layoutOptions());
        items.add(new SeparatorMenuItem());
        items.addAll(view.exportOptions());
        List<MenuItem> sources = view.sourceOptions();
        if (!sources.isEmpty()) {
            MenuItem delivering = new MenuItem("Datenquellen öffnen");
            delivering.setOnAction(event -> tradingWorkspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.DATA_SOURCES)));
            items.addAll(List.of(new SeparatorMenuItem(), delivering));
            items.addAll(sources);
        }
        return items;
    }

    @Override public void refresh() {
        view.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        PanelSettings.NewsSettings settings = updated.settings() instanceof PanelSettings.NewsSettings news
                ? news : new PanelSettings.NewsSettings(false);
        onlySelected.setSelected(settings.onlySelectedInstrument());
        view.setOnlySelectedInstrument(settings.onlySelectedInstrument());
        view.setFilters(new LiveNewsView.FilterSettings(settings.period(), settings.sources(), settings.countries()));
    }

    /** General headlines need no instrument; the instrument only narrows the list. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void selectionChanged(Selection selection) {
        view.setInstrumentFilter(selection == null ? null : selection.instrument());
        title.set(selection == null ? "Nachrichten" : "Nachrichten – " + selection.instrument().name());
    }

    @Override public void close() {
        events.close();
        view.close();
    }
}
