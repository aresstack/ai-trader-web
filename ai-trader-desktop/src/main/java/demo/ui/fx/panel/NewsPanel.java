package demo.ui.fx.panel;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceEvent;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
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
import javafx.collections.ObservableMap;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * The news window: what matters, everything, or the news of the security the window follows. It is a list and a window
 * about one security at once, so it hears of both, and the user's last choice counts: "Japan" shows what there is about
 * Japan, the next security its own news again.
 */
final class NewsPanel implements WorkspacePanel {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final StoriesView view;
    private final Node node;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Nachrichten");
    private final Subscription events;
    private PanelState state;
    /** Id of the security clicked in this window last, until the window is told of it. */
    private String picked = "";
    /** The security of the windows linked with this one as far as it was told; null as long as there is none. */
    private Instrument current;

    NewsPanel(PanelState state, DesktopContext context, FxWorkspace workspace) {
        this.state = state;
        this.context = context;
        this.workspace = workspace;
        view = context.research().find(NewsDesk.class).map(desk -> new StoriesView(context, desk)).orElse(null);
        node = view != null ? view : new EmptyState(Icons.NEWS, "Nachrichten gibt es gerade nicht.");
        events = workspace.onEvent(event -> {
            if (view != null) heard(event);
        });
        if (view == null) return;
        view.setPanel(state.panelId());
        view.setOnSettings(settings -> workspace.execute(new WorkspaceCommand.ConfigureNews(this.state.panelId(), settings)));
        view.setOnMarket(this::narrow);
        view.setOnSecurity(this::pick);
        view.setChosen(() -> workspace.instrument(this.state.selectionGroup()));
        view.setOnAsk(this::askAdvisor);
        view.setOnThesis(this::thesis);
        view.setOnSources(() -> workspace.execute(WorkspaceCommand.OpenPanel.of(PanelKind.DATA_SOURCES)));
        apply(state);
    }

    private void heard(WorkspaceEvent event) {
        switch (event) {
            case WorkspaceEvent.NewsArticleOpened opened -> view.open(opened.articleId());
            case WorkspaceEvent.ScopeChanged changed when changed.group().equals(state.selectionGroup()) && changed.sourcePanelId() != null -> {
                // Chosen just now, and not only brought along from another perspective.
                if (!besideOtherNews()) view.turn();
            }
            case WorkspaceEvent.InstrumentSelected selected -> selected(selected);
            default -> { }
        }
    }

    /** Of two windows with news the one about a security keeps to it while the other one shows the place. */
    private boolean besideOtherNews() {
        WorkspaceState now = workspace.state();
        return now.panelsInGroup(state.selectionGroup()).stream().anyMatch(other -> other.kind() == PanelKind.NEWS && !other.panelId().equals(state.panelId())
                && now.onScreen(other) && other.settings() instanceof PanelSettings.NewsSettings news && news.scope() != StoryFilter.Scope.THIS);
    }

    /** The user turned to a security, also to the one the window has already: its news are what they want to see now. */
    private void selected(WorkspaceEvent.InstrumentSelected selected) {
        String group = selected.group(), source = selected.sourcePanelId();
        Instrument instrument = selected.selection().instrument();
        if (state.followsFocus() && group.equals(WorkspaceState.DEFAULT_GROUP) && source != null) {
            // Picked in a list for everybody. Another one than before reaches this window in the next step.
            if (current != null && !current.id().equals(instrument.id())) return;
            if (source.equals(state.panelId())) picked = "";
            else view.back();
        } else if (given(group)) {
            picked = "";
            current = instrument;
            view.back();
        } else if (group.equals(state.selectionGroup())) {
            // A company clicked in the news of a place leaves them where they are, and so does the security a start brings back.
            boolean clicked = instrument.id().equals(picked), broughtBack = current == null && source == null;
            picked = "";
            current = instrument;
            if (!clicked && !broughtBack) view.back();
        }
    }

    /** Whether a linked window got a security of its own just now, which unlinks it; one it only remembers for later does not. */
    private boolean given(String group) {
        return state.linked() && group.equals(PanelState.ownGroup(state.panelId()))
                && workspace.state().panel(state.panelId()).filter(now -> !now.linked()).isPresent();
    }

    /** What the user narrowed the news to holds for the windows linked with this one. */
    private void narrow(MarketScope chosen) {
        MarketScope before = workspace.scope();
        if (!Objects.equals(before.place(), chosen.place())) workspace.showPlace(chosen.place());
        if (!Objects.equals(before.branch(), chosen.branch())) workspace.showBranch(chosen.branch());
    }

    /** A security the user clicked in a story goes where the window's chain leads. */
    private void pick(Instrument instrument) {
        // An unlinked window goes on with its own; only a chart opens.
        picked = state.linked() ? instrument.id() : "";
        workspace.pick(instrument, null);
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
        details.append("\ndata_article liest den Text dazu (id ").append(story.code()).append("), data_news alles, was dieses Fenster zeigt. "
                + "view_point rahmt die Meldung mit Worten aus ihrer Überschrift ein.");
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
        if (current == null || !updated.selectionGroup().equals(state.selectionGroup())) {
            current = workspace.selection(updated.selectionGroup()).map(Selection::instrument).orElse(null);
        }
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

    @Override public void scopeChanged(MarketScope scope) {
        if (view != null) view.narrow(scope);
    }

    @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
        return view == null ? null : view.gaps();
    }

    /** On "Wichtiges" or a topic the news are not those of the security the window follows. */
    @Override public ObservableValue<Boolean> aboutInstrument() {
        return view == null ? null : view.aboutSecurity();
    }

    @Override public void close() {
        events.close();
        if (view != null) view.close();
    }
}
