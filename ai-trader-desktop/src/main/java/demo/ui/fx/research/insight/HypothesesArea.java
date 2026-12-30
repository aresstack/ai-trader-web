package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.HypothesisPage;
import com.aresstack.aitrader.application.insight.HypothesisWords;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.insight.ReportText;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.daily.ListAndPage;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Dialog;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.stage.Window;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The user's own hypotheses in the window "Investmentanalyse": all of them in a list, and the one that is read. Looking at one
 * brings it up to date from data, which costs nothing. The advisors assess it only on a click that names the price.
 */
final class HypothesesArea extends StackPane implements AutoCloseable {
    /** What changes one after the other within this time is read once. */
    private static final Duration TOGETHER = Duration.millis(150);
    /** One that was just brought up to date is not asked for again at every click. */
    private static final long SETTLED = TimeUnit.MINUTES.toNanos(10);

    private final Insights insights;
    private final DesktopContext context;
    private final InsightUpkeep upkeep;
    private final WindowMemory memory;
    private final HypothesisView view;
    private final HypothesisList list;
    private final ListAndPage both;
    private final PauseTransition changes = new PauseTransition(TOGETHER);
    private final Runnable listening;
    /** What is being done for which hypothesis, in words for the user. */
    private final Map<String, String> working = new HashMap<>();
    private final Map<String, Long> updated = new HashMap<>();
    private Insights.Overview known = new Insights.Overview(List.of(), List.of());
    /** The id of the hypothesis on the page, or of a report that belongs to none. */
    private String chosen;
    private Instrument focus;
    private int reading;
    private boolean closed;

    /** @param upkeep the unattended rounds, offered in the window's menu; null when there are none */
    HypothesesArea(Insights insights, DesktopContext context, InsightUpkeep upkeep, WindowMemory memory) {
        this.insights = insights;
        this.context = context;
        this.upkeep = upkeep;
        this.memory = memory;
        chosen = memory.hypothesis();
        // The look of a page is the one of the reports beside it.
        getStyleClass().addAll("daily", "hypotheses");
        setMinSize(0, 0);
        view = new HypothesisView(insights, context, new HypothesisView.Host() {
            @Override public void add() {
                word(null);
            }

            @Override public void edit(Hypothesis hypothesis) {
                word(hypothesis);
            }

            @Override public void state(Hypothesis hypothesis, Hypothesis.State state) {
                save(hypothesis.in(state, insights.now()));
            }

            @Override public void refresh(Hypothesis hypothesis) {
                update(hypothesis, true);
            }

            @Override public void assess(Hypothesis hypothesis) {
                work(hypothesis, "Die Berater schätzen die Hypothese ein …", () -> insights.assess(hypothesis));
            }

            @Override public void links() {
                HypothesesArea.this.links();
            }
        });
        list = new HypothesisList(this::choose, () -> word(null));
        IconButton all = AdvisorMay.press(new IconButton(Icons.LIST, "Alle Hypothesen"));
        all.setId("hypothesis-all");
        view.leading(all);
        view.hint(AccessHint.of("comdirect", "Für neue Kurse fehlt die Verbindung zu comdirect.").then(this::enter));
        both = new ListAndPage(list, view, all);
        getChildren().add(both);
        view.trouble(insights.storageNote());
        changes.setOnFinished(event -> read());
        listening = insights.listen(() -> Platform.runLater(changes::playFromStart));
        read();
    }

    /** Somebody has come to read: what there is at once, and what is out of date is renewed. */
    void enter() {
        updated.clear();
        read();
    }

    private void read() {
        if (closed) return;
        int mine = ++reading;
        background(insights::overview, overview -> {
            if (mine == reading) show(overview);
        });
    }

    private void show(Insights.Overview overview) {
        known = overview;
        if (overview.pages().isEmpty() && overview.others().isEmpty()) {
            list.show(overview, "", today());
            view.nothing();
            return;
        }
        if (page(chosen).isEmpty() && report(chosen).isEmpty()) chosen = overview.pages().isEmpty() ? overview.others().getFirst().report().id() : overview.pages().getFirst().hypothesis().id();
        list.show(overview, chosen, today());
        open();
    }

    private LocalDate today() {
        return HypothesisWords.today(insights.now());
    }

    /** Shows a hypothesis, or a report that belongs to none. */
    void choose(String id) {
        both.open(false);
        chosen = id;
        memory.hypothesis(id);
        list.mark(id);
        open();
    }

    private void open() {
        page(chosen).ifPresentOrElse(page -> {
            view.show(page);
            update(page.hypothesis(), false);
        }, () -> report(chosen).ifPresent(view::show));
        working();
    }

    private Optional<HypothesisPage> page(String id) {
        return known.pages().stream().filter(page -> page.hypothesis().id().equals(id)).findFirst();
    }

    private Optional<HypothesisPage.Sheet> report(String id) {
        return known.others().stream().filter(sheet -> sheet.report().id().equals(id)).findFirst();
    }

    // ── New data, and the advisors ──────────────────────────────

    private boolean connected() {
        return context.connection() == null || context.connection().state() == ConnectionController.State.CONNECTED;
    }

    /** Brings a hypothesis up to date from data. That costs nothing, so nobody has to ask for it; one that is settled rests. */
    private void update(Hypothesis hypothesis, boolean wanted) {
        Long last = updated.get(hypothesis.id());
        boolean settled = hypothesis.state() != Hypothesis.State.OPEN || last != null && System.nanoTime() - last < SETTLED;
        if (!wanted && (settled || !connected())) return;
        work(hypothesis, "Kurse, Kennzahlen und Nachrichten werden geholt …", () -> insights.refresh(hypothesis, wanted));
    }

    private void work(Hypothesis hypothesis, String words, Supplier<?> task) {
        String id = hypothesis.id();
        if (working.putIfAbsent(id, words) != null) return;
        if (id.equals(chosen)) view.trouble("");
        working();
        context.worker().execute(() -> {
            String trouble = "";
            try {
                task.get();
            } catch (RuntimeException failure) {
                trouble = said(failure);
            }
            String told = trouble;
            Platform.runLater(() -> {
                if (closed) return;
                working.remove(id);
                updated.put(id, System.nanoTime());
                if (id.equals(chosen)) view.trouble(told);
                working();
                read();
            });
        });
    }

    private void working() {
        view.working(working.getOrDefault(chosen, ""));
    }

    // ── The user's own words ────────────────────────────────────

    private void word(Hypothesis current) {
        HypothesisDialog.ask(window(), insights, context, current, focus).ifPresent(this::save);
    }

    private void save(Hypothesis draft) {
        background(() -> insights.save(draft), stored -> {
            chosen = stored.id();
            memory.hypothesis(chosen);
            updated.remove(chosen);
            read();
        });
    }

    private void links() {
        CountryLinksDialog.show(window(), insights, context.worker(), securities());
    }

    /** The securities of the hypothesis on the page and the one in the focus of the program. */
    private List<Hypothesis.Security> securities() {
        List<Hypothesis.Security> securities = new ArrayList<>(page(chosen).map(page -> page.hypothesis().instruments()).orElse(List.of()));
        if (focus != null && !focus.isin().isBlank() && securities.stream().noneMatch(security -> security.isin().equals(focus.isin()))) {
            securities.add(new Hypothesis.Security(focus.isin(), focus.id(), focus.name()));
        }
        return securities;
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    // ── The menu of the window ──────────────────────────────────

    List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>(List.of(view.copying()));
        MenuItem links = new MenuItem("Länderbezüge …");
        links.setDisable(securities().isEmpty());
        links.setOnAction(event -> links());
        MenuTips.tip(links, "Wo die Unternehmen produzieren, verkaufen und einkaufen, damit Meldungen aus diesen Ländern zugeordnet werden");
        items.add(links);
        if (upkeep != null) {
            CheckMenuItem hourly = new CheckMenuItem("Stündlich aktualisieren");
            hourly.setSelected(upkeep.on());
            hourly.setOnAction(event -> upkeep.set(hourly.isSelected()));
            items.add(MenuTips.tip(hourly, "Prüft offene Hypothesen jede Stunde und meldet sich, wenn eine widerlegt ist. Das kostet nichts, denn die Berater werden nicht gefragt."));
        }
        MenuItem sources = new MenuItem("Datenbestand …");
        sources.setOnAction(event -> sources());
        items.add(sources);
        return items;
    }

    private void sources() {
        background(insights::sources, sources -> {
            TableView<DataSource> table = new TableView<>();
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            table.getColumns().add(column("Quelle", 200, DataSource::label));
            table.getColumns().add(column("Inhalt", 280, DataSource::content));
            table.getColumns().add(column("Werte", 70, source -> String.valueOf(source.observations())));
            table.getColumns().add(column("Zuletzt", 130, source -> ReportText.moment(source.lastImport(), ZoneId.systemDefault())));
            table.getColumns().add(column("Bedingungen", 320, DataSource::terms));
            table.getItems().setAll(sources);
            table.setPrefSize(1000, 260);
            Dialog<Void> dialog = new Dialog<>();
            dialog.setTitle("Datenbestand");
            if (window() != null) dialog.initOwner(window());
            dialog.getDialogPane().setContent(table);
            dialog.getDialogPane().getButtonTypes().add(new ButtonType("Schließen", ButtonBar.ButtonData.CANCEL_CLOSE));
            Dialogs.decorate(dialog);
            dialog.show();
        });
    }

    private static TableColumn<DataSource, String> column(String name, double width, Function<DataSource, String> value) {
        TableColumn<DataSource, String> column = new TableColumn<>(name);
        column.setPrefWidth(width);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    private <T> void background(Supplier<T> task, Consumer<T> then) {
        context.worker().execute(() -> {
            try {
                T done = task.get();
                Platform.runLater(() -> {
                    if (!closed) then.accept(done);
                });
            } catch (RuntimeException failure) {
                Logger.getLogger(HypothesesArea.class.getName()).log(Level.WARNING, "Die Hypothesen lassen sich nicht lesen.", failure);
                Platform.runLater(() -> {
                    if (!closed) view.trouble(said(failure));
                });
            }
        });
    }

    private static String said(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? "Das hat nicht geklappt. Versuch es bitte noch einmal." : failure.getMessage();
    }

    void selectionChanged(Selection selection) {
        focus = selection == null ? null : selection.instrument();
    }

    Presentable presentable() {
        return view;
    }

    @Override public void close() {
        closed = true;
        changes.stop();
        listening.run();
    }
}
