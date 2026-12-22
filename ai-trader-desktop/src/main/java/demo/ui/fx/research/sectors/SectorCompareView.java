package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.analysis.research.sectors.Breadth;
import com.aresstack.aitrader.analysis.research.sectors.GroupReference;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison.GroupRow;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison.MemberRow;
import com.aresstack.aitrader.analysis.research.sectors.SectorText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Sector comparison: sectors or industries with their return, their distance to the index and
 * their breadth, and below the members of the selected group with their distance to it. Screener
 * hits are marked in the member list, which always shows all available members. The numbers
 * describe; nothing here is a cause or a recommendation.
 */
final class SectorCompareView extends BorderPane implements MarketSection {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY);

    private final MarketModel model;
    private final MarketFocus focus;
    private final ObservableList<GroupRow> groupRows = FXCollections.observableArrayList();
    private final ObservableList<MemberRow> memberRows = FXCollections.observableArrayList();
    private final TableView<GroupRow> groups = new TableView<>();
    private final TableView<MemberRow> members = new TableView<>();
    private final Label membersCaption = new Label();
    private final Label scopeNote = new Label();
    private final ToggleGroup levels = new ToggleGroup();
    private final Subscription modelEvents;
    private final Subscription focusEvents;
    private GroupLevel level = GroupLevel.INDUSTRY;
    private TableColumn<MemberRow, MemberRow> gapColumn;
    private boolean updating;
    private ReturnPeriod shownPeriod;

    SectorCompareView(MarketModel model) {
        this.model = model;
        this.focus = model.focus();
        getStyleClass().add("sector-compare");
        level = focus.state().level();

        HBox levelBar = new HBox(4);
        levelBar.getStyleClass().add("market-modes");
        levelBar.setPadding(new Insets(4, 6, 4, 6));
        for (GroupLevel value : List.of(GroupLevel.SECTOR, GroupLevel.INDUSTRY)) {
            ToggleButton button = new ToggleButton(value.plural());
            button.setId("sector-level-" + value.name().toLowerCase(Locale.ROOT));
            button.getStyleClass().add("pill");
            button.setToggleGroup(levels);
            button.setUserData(value);
            button.setSelected(value == level);
            levelBar.getChildren().add(button);
        }
        levels.selectedToggleProperty().addListener((observable, old, toggle) -> {
            if (toggle == null) {
                old.setSelected(true);
                return;
            }
            if (updating) return;
            level = (GroupLevel) toggle.getUserData();
            focus.group(level, null);
            rebuild();
        });
        scopeNote.getStyleClass().add("caption");
        scopeNote.setId("sector-scope");
        scopeNote.setWrapText(true);
        scopeNote.setPadding(new Insets(0, 6, 3, 6));
        setTop(new javafx.scene.layout.VBox(levelBar, scopeNote));

        configureGroups();
        configureMembers();
        membersCaption.getStyleClass().add("caption");
        membersCaption.setId("sector-members-caption");
        membersCaption.setWrapText(true);
        membersCaption.setPadding(new Insets(3, 6, 3, 6));
        BorderPane memberPane = new BorderPane(members);
        memberPane.setTop(membersCaption);
        SplitPane split = new SplitPane(groups, memberPane);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.5);
        setCenter(split);

        modelEvents = model.observe(this::rebuild);
        focusEvents = focus.observe(state -> {
            if (state.period() != shownPeriod) rebuild();
            else followFocus();
        });
        rebuild();
    }

    @Override public javafx.scene.Node node() {
        return this;
    }

    @Override public void shown() {
        model.ensureLoaded();
        followFocus();
    }

    private void configureGroups() {
        groups.setId("sector-groups");
        groups.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        groups.setPlaceholder(new Label("Keine Branchendaten"));
        groups.getColumns().add(MarketCells.text("Name", 170, row -> row.group().parent() == null || level == GroupLevel.SECTOR
                ? row.name() : row.name() + "  ·  " + row.group().parent()));
        groups.getColumns().add(MarketCells.number("Rendite", 72, row -> SectorText.percent(percent(row.reference().value())),
                row -> percent(row.reference().value()), row -> row.reference().origin().label()
                        + (row.reference().scope().isEmpty() ? "" : " · Umfang: " + row.reference().scope())));
        groups.getColumns().add(MarketCells.number("ggü. Index", 92, row -> row.vsBenchmark().points().map(SectorText::points).orElse("–"),
                row -> row.vsBenchmark().points().orElse(null), row -> row.vsBenchmark().reason()));
        TableColumn<GroupRow, GroupRow> falling = MarketCells.number("Fallend", 124, row -> fallingText(row.breadth()),
                row -> row.breadth().fallingShare().orElse(null),
                row -> "Zähler: fallende Werte, Nenner: vergleichbare Werte der Gruppe. Berechnet aus allen verfügbaren Mitgliedern.", false);
        falling.setId("sector-falling");
        groups.getColumns().add(falling);
        groups.getColumns().add(MarketCells.number("Median", 70, row -> SectorText.percent(row.breadth().median()),
                row -> row.breadth().median(), row -> "Median der vergleichbaren Mitglieder"));
        groups.getColumns().add(MarketCells.text("Abdeckung", 96, row -> row.breadth().members() == 0 ? "–"
                : row.breadth().comparable() + " von " + row.breadth().members()));
        groups.getColumns().add(MarketCells.number("Treffer", 72, row -> row.hits() == 0 ? "" : String.valueOf(row.hits()),
                row -> row.hits() == 0 ? null : BigDecimal.valueOf(row.hits()), row -> "Screener-Treffer in der Gruppe", false));
        SortedList<GroupRow> sorted = new SortedList<>(groupRows);
        sorted.comparatorProperty().bind(groups.comparatorProperty());
        groups.setItems(sorted);
        groups.getSelectionModel().selectedItemProperty().addListener((observable, old, row) -> {
            if (updating) return;
            if (row != null && !row.name().equals(focus.state().group())) focus.group(level, row.name());
            fillMembers();
        });
    }

    private void configureMembers() {
        members.setId("sector-members");
        members.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        members.setPlaceholder(new Label("Gruppe auswählen"));
        members.getColumns().add(MarketCells.text("Symbol", 84, row -> (row.hit() ? "★ " : "") + row.stock().symbol()));
        members.getColumns().add(MarketCells.text("Name", 170, row -> row.stock().name()));
        members.getColumns().add(MarketCells.number("Rendite", 72, row -> SectorText.percent(percent(row.performance())),
                row -> percent(row.performance()), row -> row.performance() == null ? "Für diesen Zeitraum liegt keine Rendite vor." : null));
        gapColumn = MarketCells.number("Abstand", 84, row -> row.vsGroup().points().map(SectorText::points).orElse("–"),
                row -> row.vsGroup().points().orElse(null), row -> row.vsGroup().points().isPresent()
                        ? "Aktienrendite minus Gruppenrendite in Prozentpunkten" : "Kein Vergleich: " + row.vsGroup().reason());
        gapColumn.setId("sector-gap");
        members.getColumns().add(gapColumn);
        members.getColumns().add(MarketCells.text("Nächster Termin", 150, row -> row.nextEvent()
                .map(event -> DAY.format(event.date()) + " " + event.label() + (event.timing().isEmpty() ? "" : ", " + event.timing())).orElse("")));
        members.setRowFactory(table -> new TableRow<>() {
            @Override protected void updateItem(MemberRow item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("screener-hit");
                if (!empty && item != null && item.hit()) getStyleClass().add("screener-hit");
            }
        });
        SortedList<MemberRow> sorted = new SortedList<>(memberRows);
        sorted.comparatorProperty().bind(members.comparatorProperty());
        members.setItems(sorted);
        // Largest lag behind the group first, until the user sorts otherwise.
        members.getSortOrder().add(gapColumn);
        members.getSelectionModel().selectedItemProperty().addListener((observable, old, row) -> {
            if (updating || row == null) return;
            GroupRow group = groups.getSelectionModel().getSelectedItem();
            if (group != null) focus.stock(row.stock().symbol(), level, group.name());
        });
    }

    private void rebuild() {
        Optional<SectorBoard> board = model.data().board();
        ReturnPeriod period = focus.state().period();
        shownPeriod = period;
        updating = true;
        try {
            if (board.isEmpty()) {
                groupRows.clear();
                memberRows.clear();
                scopeNote.setText("");
                membersCaption.setText("");
                return;
            }
            groupRows.setAll(SectorComparison.groups(board.get(), level, period, model.data().hits()));
            scopeNote.setText(scopeText(board.get()));
        } finally {
            updating = false;
        }
        followFocus();
    }

    private static String scopeText(SectorBoard board) {
        if (board.groups().isEmpty()) {
            return "Gruppenrenditen sind aus den Mitgliedern in " + board.universeLabel() + " berechnet (kapitalgewichtet).";
        }
        if (board.groupScope() == null) return "Die Quelle nennt den Umfang ihrer Gruppenaggregate nicht.";
        if (board.groupsMatchUniverse()) return "Gruppenaggregate beziehen sich auf " + board.universeLabel() + ".";
        return "Gruppenaggregate beziehen sich auf „" + board.groupScope() + "“, nicht auf " + board.universeLabel()
                + ". Marktbreite und Median stammen aus den Mitgliedern in " + board.universeLabel() + ".";
    }

    /** Show what the shared focus selects: level, group and stock, e.g. after a click on the map. */
    private void followFocus() {
        MarketFocus.State state = focus.state();
        updating = true;
        try {
            if (state.group() != null && state.level() != level) {
                level = state.level();
                levels.getToggles().stream().filter(toggle -> toggle.getUserData() == level).findFirst()
                        .ifPresent(toggle -> toggle.setSelected(true));
                model.data().board().ifPresent(board -> groupRows.setAll(
                        SectorComparison.groups(board, level, state.period(), model.data().hits())));
            }
            GroupRow selected = groups.getSelectionModel().getSelectedItem();
            if (state.group() == null) {
                if (selected != null) groups.getSelectionModel().clearSelection();
            } else if (selected == null || !selected.name().equalsIgnoreCase(state.group())) {
                groups.getItems().stream().filter(row -> row.name().equalsIgnoreCase(state.group())).findFirst().ifPresent(row -> {
                    groups.getSelectionModel().select(row);
                    groups.scrollTo(row);
                });
            }
        } finally {
            updating = false;
        }
        fillMembers();
    }

    private void fillMembers() {
        GroupRow group = groups.getSelectionModel().getSelectedItem();
        Optional<SectorBoard> board = model.data().board();
        updating = true;
        try {
            if (group == null || board.isEmpty()) {
                memberRows.clear();
                membersCaption.setText(board.isPresent() ? level.label() + " auswählen, um ihre Mitglieder zu sehen." : "");
                return;
            }
            ReturnPeriod period = focus.state().period();
            memberRows.setAll(SectorComparison.members(board.get(), level, group.name(), period, model.data().hits(),
                    model.data().events(), model.data().today()));
            membersCaption.setText(caption(group, board.get()));
            members.setPlaceholder(new Label("Für diese Gruppe liegen keine Mitglieder vor; Marktbreite und Median bleiben offen."));
            String symbol = focus.state().symbol();
            if (symbol == null) {
                members.getSelectionModel().clearSelection();
            } else {
                members.getItems().stream().filter(row -> row.stock().symbol().equalsIgnoreCase(symbol)).findFirst().ifPresent(row -> {
                    members.getSelectionModel().select(row);
                    members.scrollTo(row);
                });
            }
        } finally {
            updating = false;
        }
    }

    private String caption(GroupRow group, SectorBoard board) {
        StringBuilder text = new StringBuilder(group.name()).append(" · ").append(group.breadth().members()).append(" Werte");
        if (group.hits() > 0) text.append(" · ").append(group.hits()).append(" Screener-Treffer (★)");
        GroupReference reference = group.reference();
        text.append(" · ").append(level == GroupLevel.INDUSTRY ? "Branchenrendite " : "Sektorrendite ")
                .append(SectorText.percent(percent(reference.value()))).append(" (").append(reference.origin().label());
        if (!reference.scope().isEmpty()) text.append(", ").append(reference.scope());
        text.append(")");
        text.append(" · Fallend ").append(fallingText(group.breadth()));
        return text.toString();
    }

    private static String fallingText(Breadth breadth) {
        return breadth.fallingShare().map(share -> breadth.falling() + " von " + breadth.comparable() + " (" + SectorText.share(share) + ")")
                .orElse("offen");
    }

    private static BigDecimal percent(PeriodReturn value) {
        return value == null ? null : value.percent();
    }

    /** For tests and the host: the group table sorted by share of falling members, highest first. */
    void sortByFallingShare() {
        TableColumn<GroupRow, ?> column = groups.getColumns().stream().filter(c -> "sector-falling".equals(c.getId())).findFirst().orElseThrow();
        column.setSortType(TableColumn.SortType.DESCENDING);
        groups.getSortOrder().setAll(List.of(column));
    }

    @Override public void close() {
        modelEvents.close();
        focusEvents.close();
    }
}
