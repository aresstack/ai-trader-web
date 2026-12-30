package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.journal.JournalBook;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.journal.JournalFigures;
import com.aresstack.aitrader.domain.journal.JournalHabit;
import com.aresstack.aitrader.domain.journal.JournalHabits;
import com.aresstack.aitrader.domain.journal.JournalReview;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.export.ExportActions;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The window "Handelstagebuch": what was earned, which habit costs most, and every trade with its picture and the user's two
 * sentences. One account at a time; play money and real money are never added up.
 */
final class JournalView extends BorderPane implements AutoCloseable {
    /** Below this width the trade stands under the list instead of beside it. */
    private static final double NARROW = 860;
    /** Below this height the trades need the room more than all observations at once. */
    private static final double LOW = 640;

    enum Period {
        ALL("Alles", null), YEAR("12 Monate", Duration.ofDays(365)), QUARTER("3 Monate", Duration.ofDays(92)), MONTH("1 Monat", Duration.ofDays(31));

        private final String label;
        private final Duration length;

        Period(String label, Duration length) {
            this.label = label;
            this.length = length;
        }
    }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final JournalDesk desk;
    private final Journal journal;
    private final ChoiceMenu<Period> period = new ChoiceMenu<>("Welche Geschäfte gezählt werden, nach dem Tag des Verkaufs");
    private final ChoiceMenu<JournalReview.Aspect> aspect = new ChoiceMenu<>("Wonach die Geschäfte verglichen werden");
    private final ToggleIconButton comparing = new ToggleIconButton(Icons.BAR_CHART, "Auswertung: Womit verdienst du, womit verlierst du?");
    private final IconButton reading = new IconButton(Icons.PLUS, "Umsätze von comdirect einlesen");
    private final HBox bookPlace = new HBox();
    private final FigureRow figures = new FigureRow();
    private final Label caution = JournalUi.label("", "caption");
    private final HabitRows habits;
    private final Label only = JournalUi.label("", "caption");
    private final HBox filter = new HBox(8, only, JournalUi.link("Alle zeigen", () -> only(null)));
    private final Label message = JournalUi.label("");
    private final HBox answers = new HBox(12), notice = new HBox(12, message, answers);
    private final TradeTable table;
    private final GroupTable groups = new GroupTable();
    private final TradeDetail detail;
    private final EmptyState nothing = new EmptyState(Icons.BOOK, "");
    private final SplitPane split = new SplitPane();
    private final StackPane middle = new StackPane();
    private final VBox top;
    private final Subscription changes;
    private final ChangeListener<String> wanted = (observable, before, id) -> want(id);
    private ChoiceMenu<String> books;
    private List<JournalBook> offered = List.of();
    private String book;
    private boolean bookChosen, arranging;
    private JournalHabit habit;
    private String selected;

    JournalView(DesktopContext context, FxWorkspace workspace, JournalDesk desk, Supplier<AdvisorVoice> voice) {
        this.context = context;
        this.workspace = workspace;
        this.desk = desk;
        journal = desk.journal();
        getStyleClass().add("journal");
        setId("journal-view");
        for (Period one : Period.values()) period.add(one, one.label);
        period.setId("journal-period");
        period.setOnChosen(chosen -> show());
        for (JournalReview.Aspect one : JournalReview.Aspect.values()) aspect.add(one, "Nach " + one.label());
        aspect.setId("journal-aspect");
        aspect.setOnChosen(chosen -> show());
        comparing.setId("journal-compare");
        comparing.selectedProperty().addListener((observable, before, on) -> show());
        reading.setId("journal-import");
        reading.setOnAction(event -> chooseFile());
        Toolbar bar = new Toolbar(bookPlace, period, comparing, aspect);
        bar.spacer();
        bar.getChildren().add(reading);
        habits = new HabitRows(this::only, chosen -> lesson(chosen.lesson()));
        filter.setId("journal-filter");
        notice.setId("journal-notice");
        notice.getStyleClass().add("journal-notice");
        message.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(message, Priority.ALWAYS);
        answers.setMinWidth(USE_PREF_SIZE);
        VBox read = new VBox(7, figures, caution, habits, filter);
        read.getStyleClass().add("journal-head");
        top = new VBox(bar, notice, read);
        tell(null);
        table = new TradeTable(this::now);
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, trade) -> {
            if (!arranging && trade != null) look(trade);
        });
        ListPick.in(table, workspace, trade -> InstrumentTransfer.byId(trade.instrument().key(), trade.instrument().label()))
                .by(JournalTrade::id).does((trade, chart) -> with(trade, found -> workspace.pick(found, null, chart)));
        groups.setOnMouseClicked(event -> {
            JournalReview.Group group = groups.getSelectionModel().getSelectedItem();
            if (event.getClickCount() == 2 && group != null) group(group);
        });
        detail = new TradeDetail(context, journal, this::now, voice, this::open);
        split.setId("journal-split");
        split.getItems().addAll(middle, detail);
        split.setDividerPositions(0.52);
        widthProperty().addListener((observable, before, width) -> {
            Orientation way = width.doubleValue() < NARROW ? Orientation.VERTICAL : Orientation.HORIZONTAL;
            if (split.getOrientation() != way) split.setOrientation(way);
        });
        heightProperty().addListener((observable, before, height) -> habits.setLow(height.doubleValue() < LOW));
        habits.setLow(true);
        bookPlace.setAlignment(Pos.CENTER_LEFT);
        setTop(top);
        changes = journal.onChange(() -> Platform.runLater(this::show));
        desk.wantedProperty().addListener(wanted);
        show();
        if (desk.wantedProperty().get() != null) want(desk.wantedProperty().get());
        journal.refresh();
    }

    private Instant now() {
        return desk.clock().instant();
    }

    // ── What is shown ───────────────────────────────────────────

    private void show() {
        List<Journal.Page> pages = journal.pages();
        books(pages);
        Journal.Page page = pages.stream().filter(one -> one.book().id().equals(book)).findFirst().orElse(null);
        List<JournalTrade> all = page == null ? List.of() : within(page.trades().trades());
        if (all.isEmpty() && (page == null || page.trades().trades().isEmpty())) {
            empty();
            return;
        }
        JournalReview review = JournalReview.of(all);
        double open = all.stream().filter(trade -> !trade.closed() && trade.result() != null).mapToDouble(trade -> trade.result().doubleValue()).sum();
        figures.show(review.all(), open);
        caution.setText(caution(review.all(), page));
        JournalUi.show(caution, !caution.getText().isEmpty());
        List<JournalHabit> found = JournalHabits.of(all);
        habits.show(found);
        JournalUi.show(habits, !found.isEmpty());
        if (habit != null) habit = found.stream().filter(one -> one.kind() == habit.kind()).findFirst().orElse(null);
        JournalUi.show(top.getChildren().getLast(), true);
        boolean compare = comparing.isSelected();
        JournalUi.show(aspect, compare);
        List<JournalTrade> listed = habit == null ? all : all.stream().filter(trade -> habit.trades().contains(trade.id())).toList();
        only.setText(habit == null ? "" : "Nur Geschäfte zu: " + habit.sentence());
        JournalUi.show(filter, habit != null && !compare);
        groups.show(aspect.value(), review.groups().get(aspect.value()));
        list(listed);
        if (middle.getChildren().size() != 1 || middle.getChildren().getFirst() != (compare ? groups : table)) middle.getChildren().setAll(compare ? groups : table);
        if (getCenter() != split) setCenter(split);
    }

    private static String caution(JournalFigures figures, Journal.Page page) {
        int unmatched = page.trades().unmatched().size();
        return (figures.caution() + (unmatched == 0 ? "" : " Zu " + (unmatched == 1 ? "einem Verkauf" : unmatched + " Verkäufen")
                + " fehlt der Kauf, sie sind nicht gezählt. Eine Umsatzdatei über einen längeren Zeitraum füllt die Lücke.")).strip();
    }

    private List<JournalTrade> within(List<JournalTrade> trades) {
        Duration length = period.value().length;
        Instant from = length == null ? Instant.MIN : now().minus(length);
        List<JournalTrade> shown = new ArrayList<>(trades.stream().filter(trade -> !trade.closed()).toList());
        trades.stream().filter(JournalTrade::closed).filter(trade -> !trade.ended().isBefore(from)).forEach(shown::add);
        return shown;
    }

    private void list(List<JournalTrade> trades) {
        arranging = true;
        // The newest first until the user sorts; a note that was written leaves the row where it is.
        if (!table.getItems().equals(trades)) {
            table.getItems().setAll(trades);
            table.sort();
        }
        table.nothing().show(Icons.BOOK, "In diesem Zeitraum wurde nichts verkauft.");
        JournalTrade trade = trades.stream().filter(one -> one.id().equals(selected)).findFirst()
                .orElseGet(() -> trades.stream().filter(JournalTrade::closed).findFirst().orElse(trades.isEmpty() ? null : trades.getFirst()));
        if (trade != null) {
            table.getSelectionModel().select(trade);
            look(trade);
        }
        arranging = false;
        JournalUi.show(detail, trade != null);
    }

    private void look(JournalTrade trade) {
        selected = trade.id();
        detail.show(trade);
    }

    private void empty() {
        JournalUi.show(top.getChildren().getLast(), false);
        JournalUi.show(aspect, false);
        if (!journal.ready()) nothing.loading("Dein Tagebuch wird gelesen …").action(null, null);
        else nothing.show(Icons.BOOK, "Hier entsteht dein Tagebuch von selbst: Jeder Kauf und jeder Verkauf wird ein Eintrag, im Übungskonto und im echten Depot.")
                .action("Frühere Geschäfte einlesen", this::chooseFile);
        setCenter(nothing);
    }

    private void books(List<Journal.Page> pages) {
        List<JournalBook> now = pages.stream().map(Journal.Page::book).toList();
        if (!bookChosen || now.stream().noneMatch(one -> one.id().equals(book))) book = usual(pages).map(page -> page.book().id()).orElse(null);
        if (!now.equals(offered)) {
            offered = now;
            books = new ChoiceMenu<>("Welches Konto. Übung und echtes Geld werden nie zusammengezählt.");
            books.setId("journal-book");
            now.forEach(one -> books.add(one.id(), one.name() + (one.past() ? ", früher" : "")));
            books.setOnChosen(chosen -> {
                book = chosen;
                bookChosen = true;
                habit = null;
                show();
            });
            bookPlace.getChildren().setAll(books);
            JournalUi.show(bookPlace, now.size() > 1);
        }
        if (book != null) books.setWanted(book);
    }

    /** The account the user works with now, as long as something has been traded there; else the first with a trade. */
    private Optional<Journal.Page> usual(List<Journal.Page> pages) {
        String account = context.accountOverview() == null || context.accountOverview().selectedProperty().get() == null ? ""
                : context.accountOverview().selectedProperty().get().value();
        List<Journal.Page> filled = pages.stream().filter(page -> !page.trades().trades().isEmpty()).toList();
        return filled.stream().filter(page -> page.book().id().equals(account) || page.book().id().startsWith(account + "@")).filter(page -> !page.book().past()).findFirst()
                .or(() -> filled.stream().findFirst()).or(() -> pages.stream().findFirst());
    }

    private void only(JournalHabit chosen) {
        habit = chosen;
        if (chosen != null) {
            comparing.setSelected(false);
            selected = chosen.trades().isEmpty() ? selected : chosen.trades().getFirst();
        }
        show();
    }

    /** The trades of a group, which is read like a habit of its own. */
    private void group(JournalReview.Group group) {
        comparing.setSelected(false);
        group.trades().stream().findFirst().ifPresent(trade -> {
            selected = trade.id();
            show();
            table.scrollTo(trade);
        });
    }

    private void want(String tradeId) {
        if (tradeId == null) return;
        journal.pages().stream().filter(page -> page.trades().trades().stream().anyMatch(trade -> trade.id().equals(tradeId))).findFirst().ifPresent(page -> {
            book = page.book().id();
            bookChosen = true;
            habit = null;
            selected = tradeId;
            period.setWanted(Period.ALL);
            comparing.setSelected(false);
            show();
            table.scrollTo(table.getSelectionModel().getSelectedItem());
        });
    }

    // ── Ways to other windows ───────────────────────────────────

    private void open(PanelKind kind, JournalTrade trade) {
        with(trade, found -> workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(kind, found, null)));
    }

    /** Finds the security of a trade in the background and goes on with it on the JavaFX thread. */
    private void with(JournalTrade trade, Consumer<Instrument> then) {
        if (workspace == null) return;
        context.worker().execute(() -> {
            try {
                context.overview().instrument(trade.instrument().instrumentId()).or(() -> context.trading().data().instrument(trade.instrument())).ifPresentOrElse(
                        found -> Platform.runLater(() -> then.accept(found)),
                        () -> Platform.runLater(() -> tell(trade.instrument().label() + " finde ich gerade nicht. Abgelaufene Scheine gibt es bei der Bank nicht mehr.")));
            } catch (RuntimeException unreachable) {
                Platform.runLater(() -> tell("Das geht erst nach der Anmeldung."));
            }
        });
    }

    private void lesson(String id) {
        context.research().find(SchoolDesk.class).ifPresent(school -> school.start(id));
    }

    // ── Files of the bank ───────────────────────────────────────

    private TradeHistory history() {
        return context.trading().history();
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Umsätze von comdirect einlesen");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien", "*.csv", "*.CSV", "*.txt"));
        File file = chooser.showOpenDialog(ExportActions.window(this));
        if (file == null) return;
        try {
            read(file.getName(), Files.readAllBytes(file.toPath()));
        } catch (IOException failure) {
            tell("Die Datei lässt sich nicht lesen.");
        }
    }

    /** Looks into a file and asks before anything is taken over. */
    void read(String fileName, byte[] content) {
        tell("Die Datei wird geprüft …");
        context.worker().execute(() -> {
            try {
                ImportPreview preview = history().preview(fileName, content);
                Platform.runLater(() -> ask(preview));
            } catch (RuntimeException unknown) {
                Platform.runLater(() -> tell(Objects.requireNonNullElse(unknown.getMessage(), "Mit dieser Datei kann ich nichts anfangen. Gebraucht wird die Umsatzübersicht als CSV.")));
            }
        });
    }

    private void ask(ImportPreview preview) {
        int fresh = preview.rows().size() - preview.alreadyImported();
        if (!preview.committable() || fresh <= 0) {
            tell(preview.committable() ? "In dieser Datei steht nichts Neues." : preview.problems().stream().map(problem -> problem.message()).findFirst().orElse("Die Datei ist nicht lesbar."));
            return;
        }
        tell((fresh == 1 ? "Ein neuer Kauf oder Verkauf" : fresh + " neue Käufe und Verkäufe") + " gefunden" + (preview.alreadyImported() == 0 ? "" : ", "
                + preview.alreadyImported() + " sind schon da") + ". Sie bleiben auf diesem Rechner.");
        answers.getChildren().setAll(JournalUi.link("Übernehmen", () -> context.worker().execute(() -> {
            history().commit(preview);
            Platform.runLater(() -> tell("Übernommen, auch für die Fenster „Auswertung“ und „Depot“. Käufe, die vor dieser Datei liegen, fehlen noch, wenn es welche gibt."));
        })), JournalUi.link("Verwerfen", () -> tell(null)));
    }

    private void tell(String text) {
        message.setText(text == null ? "" : text);
        answers.getChildren().setAll(JournalUi.link("Schließen", () -> tell(null)));
        JournalUi.show(notice, text != null);
    }

    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(table.export());
        items.add(ExportActions.item("Umsätze von comdirect einlesen …", this::chooseFile));
        return items;
    }

    TradeDetail detail() {
        return detail;
    }

    @Override public void close() {
        changes.close();
        desk.wantedProperty().removeListener(wanted);
        detail.close();
    }
}
