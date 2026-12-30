package demo.ui.fx.panel;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.research.news.StoriesView;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TradingActions;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** The news window: what matters, everything, or the news of the security the window follows. */
final class NewsPanel implements WorkspacePanel {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final StoriesView view;
    private final Node node;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Nachrichten");
    private final Subscription events;
    private PanelState state;

    NewsPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        view = context.research().find(NewsDesk.class).map(desk -> new StoriesView(context, desk)).orElse(null);
        node = view != null ? view : new EmptyState(Icons.NEWS, "Nachrichten gibt es gerade nicht.");
        events = workspace.onEvent(event -> {
            if (view != null && event instanceof WorkspaceEvent.NewsArticleOpened opened) view.open(opened.articleId());
        });
        if (view == null) return;
        view.setOnSettings(settings -> workspace.execute(new WorkspaceCommand.ConfigureNews(this.state.panelId(), settings)));
        view.setOnSecurity(this::follow);
        view.setChosen(() -> workspace.instrument(this.state.selectionGroup()));
        view.setOnAsk(this::askAdvisor);
        view.setOnThesis(this::thesis);
        view.setOnSources(() -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.DATA_SOURCES)));
        apply(state);
    }

    /** A security the user clicked in a story becomes the one of all windows linked with this one. */
    private void follow(Instrument instrument) {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(state.group(), instrument));
    }

    private void thesis(NewsStory story) {
        Selection focus = workspace.focusSelection().orElse(null);
        if (focus == null) return;
        TradingActions.planFor(context, workspace, focus.instrument(), focus.listing(), view.shown(story), String.join(", ", story.publishers()), story.time());
    }

    /** Hands a story to the advisor in front, attached to the next question like a file. */
    private void askAdvisor(NewsStory story) {
        // The advisor finds the row by its words, so they are the ones on screen.
        String text = view.shown(story);
        if (text.isBlank()) return;
        String name = text.length() > 48 ? text.substring(0, 47).stripTrailing() + "…" : text;
        StringBuilder details = new StringBuilder("Fenster ").append(state.panelId()).append(" (Nachrichten)");
        if (!story.publishers().isEmpty()) details.append(story.publishers().size() == 1 ? " · Quelle " : " · Quellen ").append(String.join(", ", story.publishers()));
        details.append(" · ").append(TIME.withZone(ZoneId.systemDefault()).format(story.time()));
        details.append("\nÜberschrift: ").append(text);
        String original = view.original(story);
        if (!original.isEmpty()) details.append("\nIm Original: ").append(original);
        if (!story.teaser().isBlank()) details.append("\nAnriss: ").append(story.teaser());
        if (!story.reasons().isEmpty()) details.append("\nWarum sie zählt: ").append(String.join(", ", story.reasons()));
        details.append("\nview_read liest die Meldungen dieses Fensters, view_point rahmt diese mit Worten aus der Überschrift ein.");
        AdvisorComposer.get().attach(new AdvisorAttachment(Suggestions.NEWS_ITEM, name, details.toString()));
    }

    @Override public Node node() {
        return node;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return view == null ? List.of() : view.options();
    }

    @Override public void refresh() {
        if (view != null) view.refresh();
    }

    @Override public void apply(PanelState updated) {
        state = updated;
        if (view != null) view.set(updated.settings() instanceof PanelSettings.NewsSettings news ? news : (PanelSettings.NewsSettings) PanelSettings.defaultsFor(PanelKind.NEWS));
    }

    /** News need no security; one only narrows them. */
    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void selectionChanged(Selection selection) {
        title.set(selection == null ? "Nachrichten" : "Nachrichten – " + selection.instrument().name());
        if (view != null) view.show(selection == null ? null : selection.instrument());
    }

    @Override public void close() {
        events.close();
        if (view != null) view.close();
    }
}
