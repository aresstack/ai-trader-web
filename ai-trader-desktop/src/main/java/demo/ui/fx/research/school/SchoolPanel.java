package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The window of the trading school with its three areas. What it shows is kept in {@link School}. */
final class SchoolPanel implements WorkspacePanel {
    private final School school;
    private final FxWorkspace workspace;
    private final StackPane root = new StackPane();
    private final TabPane tabs = new TabPane();
    private final Map<School.Area, Tab> areas = new EnumMap<>(School.Area.class);
    private final List<AutoCloseable> pages = new ArrayList<>();
    private final ChangeListener<School.Area> turning = (observable, before, area) -> tabs.getSelectionModel().select(areas.get(area));
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Trading-Schule");
    private LearnPage learn;
    private boolean closed;

    SchoolPanel(School school, FxWorkspace workspace) {
        this.school = school;
        this.workspace = workspace;
        root.getStyleClass().add("school");
        root.setMinSize(0, 0);
        root.getChildren().add(new EmptyState(Icons.SCHOOL, "").loading("Die Schule wird aufgeschlagen"));
        school.whenRead(this::fill);
    }

    private void fill(Schooling schooling) {
        if (closed) return;
        learn = new LearnPage(school, schooling, workspace);
        LookUpPage lookUp = new LookUpPage(school, schooling);
        HowToPage howTo = new HowToPage(school, schooling);
        pages.addAll(List.of(learn, lookUp, howTo));
        tab(School.Area.LEARN, learn);
        tab(School.Area.LOOK_UP, lookUp);
        tab(School.Area.HOW_TO, howTo);
        tabs.getStyleClass().add("school-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getSelectionModel().select(areas.get(school.area().get()));
        tabs.getSelectionModel().selectedItemProperty().addListener((observable, before, tab) ->
                areas.forEach((area, its) -> {
                    if (its == tab) school.area().set(area);
                }));
        school.area().addListener(turning);
        root.getChildren().setAll(tabs);
    }

    private void tab(School.Area area, Node page) {
        Tab tab = new Tab(area.label, page);
        areas.put(area, tab);
        tabs.getTabs().add(tab);
    }

    @Override public Node node() {
        return root;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public List<MenuItem> options() {
        MenuItem way = new MenuItem("Reihenfolge der Kurse …");
        way.setOnAction(event -> school.whenRead(schooling -> {
            if (learn == null) return;
            school.area().set(School.Area.LEARN);
            learn.askPath(schooling.pathQuestions());
        }));
        CheckMenuItem offers = new CheckMenuItem("Passende Lektionen anbieten");
        school.whenRead(schooling -> offers.setSelected(schooling.progress().offers()));
        offers.setOnAction(event -> school.whenRead(schooling -> schooling.allowOffers(offers.isSelected())));
        return List.of(way, TraderProfilePane.menuItem(school.context().research(), root), offers);
    }

    @Override public Presentable presentable() {
        return learn == null || school.area().get() != School.Area.LEARN ? null : learn.presentable();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        closed = true;
        school.area().removeListener(turning);
        for (AutoCloseable page : pages) {
            try {
                page.close();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }
    }
}
