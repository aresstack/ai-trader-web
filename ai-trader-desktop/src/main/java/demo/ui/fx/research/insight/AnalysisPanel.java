package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.daily.DailyArea;
import demo.ui.fx.research.daily.Newsroom;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.PauseTransition;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The window "Investmentanalyse" with its two areas: what the advisors report every day, and the user's own hypotheses with
 * the analyses that check them. An area is built when it is looked at for the first time.
 */
final class AnalysisPanel implements WorkspacePanel {
    private static final String DAILY = "daily", HYPOTHESES = "hypotheses";
    /** A window that is only just coming up looks this soon again whether it is in sight. */
    private static final Duration SOON = Duration.millis(120);

    private final DesktopContext context;
    private final Supplier<Set<String>> open;
    private final Supplier<HypothesesArea> making;
    private final WindowMemory memory;
    private final Newsroom room;
    private final StackPane root = new StackPane();
    private final TabPane tabs = new TabPane();
    private final Tab daily = new Tab("Tagesberichte"), checked = new Tab("Hypothesen");
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.INSIGHT.label());
    private final PauseTransition later = new PauseTransition(SOON);
    private final InvalidationListener wanted = observable -> answer();
    private DailyArea reports;
    private HypothesesArea hypotheses;
    private Selection selection;

    /**
     * @param open   ids of the windows around this one
     * @param making builds the area of the hypotheses
     * @param memory keeps which area was looked at last
     */
    AnalysisPanel(DesktopContext context, Supplier<Set<String>> open, Supplier<HypothesesArea> making, WindowMemory memory) {
        this.context = context;
        this.open = open;
        this.making = making;
        this.memory = memory;
        root.setMinSize(0, 0);
        room = context.research().find(Newsroom.class).orElse(null);
        later.setOnFinished(event -> answer());
        memory.wantedProperty().addListener(wanted);
        if (room == null) {
            root.getChildren().add(hypotheses());
            answer();
            return;
        }
        tabs.setId("analysis-tabs");
        tabs.getStyleClass().add("analysis-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(daily, checked);
        if (memory.wanted() || !wanted() && memory.tab().equals(HYPOTHESES)) tabs.getSelectionModel().select(checked);
        fill();
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, before, tab) -> {
            fill();
            memory.tab(reading() ? DAILY : HYPOTHESES);
        });
        root.getChildren().add(tabs);
        room.wantedProperty().addListener(wanted);
        answer();
    }

    private boolean wanted() {
        return room != null && room.wantedProperty().get() != null;
    }

    /**
     * Shows the report or the hypothesis somebody asked for. Every perspective may have a window like this one; the one in
     * sight answers.
     */
    private void answer() {
        if (!wanted() && !memory.wanted()) return;
        if (!Ui.inSight(root)) {
            later.playFromStart();
            return;
        }
        memory.take().ifPresent(id -> {
            tabs.getSelectionModel().select(checked);
            hypotheses().choose(id);
        });
        if (!wanted()) return;
        ReportWish wish = room.wantedProperty().get();
        room.wantedProperty().set(null);
        tabs.getSelectionModel().select(daily);
        reports.show(wish);
    }

    private boolean reading() {
        return room != null && tabs.getSelectionModel().getSelectedItem() == daily;
    }

    private void fill() {
        if (!reading()) checked.setContent(hypotheses());
        else if (reports == null) daily.setContent(reports = new DailyArea(room, context, open));
    }

    private HypothesesArea hypotheses() {
        if (hypotheses == null) {
            hypotheses = making.get();
            hypotheses.selectionChanged(selection);
        }
        return hypotheses;
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        return reading() ? reports.options() : hypotheses().options();
    }

    @Override public Presentable presentable() {
        return reading() ? reports.presentable() : hypotheses().presentable();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        if (reading()) reports.refresh();
        else hypotheses().enter();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
        this.selection = selection;
        if (hypotheses != null) hypotheses.selectionChanged(selection);
    }

    @Override public void close() {
        later.stop();
        memory.wantedProperty().removeListener(wanted);
        if (room != null) room.wantedProperty().removeListener(wanted);
        if (reports != null) reports.close();
        if (hypotheses != null) hypotheses.close();
    }
}
