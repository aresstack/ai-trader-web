package demo.ui.fx.chart;

import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What a chart can be compared with: the broker's search on top; below it what fits the charted security, what
 * was compared before and the main indexes. A tick draws the line, another click takes it out again; the list
 * stays open, so two or three are chosen in one go.
 */
final class ComparisonPopup extends Popup {
    private static final double WIDTH = 330, LIST_HEIGHT = 380;
    private static final Duration TYPING = Duration.millis(350);
    private static final int SHORTEST = 2;

    private final ComparisonControl control;
    private final SearchField search = new SearchField("Aktie, Index oder WKN suchen …");
    private final VBox list = new VBox(1);
    private final ScrollPane scroll = new ScrollPane(list);
    private final PauseTransition typing = new PauseTransition(TYPING);
    /** Null while the answer is awaited. */
    private List<ComparisonSource.Offer> natural, indexes = List.of();
    private ComparisonSource.Hits hits;
    private String problem = "";
    /** Whom the entries on top belong to; the same security sees them again at once. */
    private Instrument offered;
    private long opening, searching;
    private boolean takeFirst;

    ComparisonPopup(ComparisonControl control) {
        this.control = control;
        setAutoHide(true);
        setAutoFix(true);
        VBox content = new VBox(6);
        content.getStyleClass().addAll("search-popup", "comparison-popup");
        content.setPrefWidth(WIDTH);
        content.setPadding(new Insets(8));
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("edge-to-edge");
        search.setId("comparison-search");
        content.getChildren().addAll(search, scroll);
        getContent().add(content);
        typing.setOnFinished(event -> search());
        search.textProperty().addListener((observable, before, value) -> {
            searching++;
            takeFirst = false;
            hits = null;
            if (query().length() >= SHORTEST) typing.playFromStart();
            else typing.stop();
            rebuild();
        });
        search.textField().setOnAction(event -> {
            if (query().length() < SHORTEST) return;
            if (hits != null) {
                first();
            } else {
                takeFirst = true;
                typing.stop();
                search();
            }
        });
        search.textField().setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) hide();
        });
    }

    void show(Node anchor) {
        typing.stop();
        search.setText("");
        load();
        rebuild();
        Ui.showUnder(this, anchor, WIDTH, LIST_HEIGHT + 60);
        fit(false);
        search.textField().requestFocus();
    }

    /** The choice changed, here or elsewhere. */
    void refresh() {
        if (isShowing()) rebuild();
    }

    // ── What can be chosen ─────────────────────────────────────

    private void load() {
        ComparisonSource source = control.source();
        Instrument instrument = control.instrument();
        Listing listing = control.listing();
        long asked = ++opening;
        problem = "";
        if (!Objects.equals(instrument, offered)) natural = instrument == null ? List.of() : null;
        offered = instrument;
        if (source == null) return;
        ask(() -> source.indexes(instrument), answer -> {
            if (asked != opening) return;
            indexes = answer;
            rebuild();
        }, failure -> { });
        if (instrument == null) return;
        ask(() -> source.natural(instrument, listing), answer -> {
            if (asked != opening) return;
            natural = answer;
            rebuild();
        }, failure -> {
            if (asked != opening) return;
            if (natural == null) natural = List.of();
            problem = failure;
            offered = null;
            rebuild();
        });
    }

    private void search() {
        ComparisonSource source = control.source();
        String query = query();
        if (source == null || query.length() < SHORTEST) return;
        long asked = ++searching;
        ask(() -> source.search(query), answer -> {
            if (asked == searching) found(answer);
        }, failure -> {
            if (asked == searching) found(new ComparisonSource.Hits(List.of(), failure));
        });
    }

    private void found(ComparisonSource.Hits answer) {
        hits = answer;
        rebuild();
        if (takeFirst) first();
    }

    /** Enter takes the first hit that can be taken and clears the field for the next one. */
    private void first() {
        takeFirst = false;
        hits.offers().stream().filter(offer -> offer.available() && !control.chosen(offer.subject())).findFirst().ifPresent(offer -> {
            control.toggle(offer);
            search.setText("");
        });
    }

    private static <T> void ask(Supplier<T> question, Consumer<T> answer, Consumer<String> failed) {
        Thread worker = new Thread(() -> {
            try {
                T value = question.get();
                Platform.runLater(() -> answer.accept(value));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> failed.accept(InstrumentText.failure(failure)));
            }
        }, "chart-comparison-search");
        worker.setDaemon(true);
        worker.start();
    }

    private String query() {
        return search.getText().strip();
    }

    // ── The list ───────────────────────────────────────────────

    private void rebuild() {
        fill();
        fit(query().length() >= SHORTEST && hits == null);
    }

    /** As tall as what it lists; while an answer is awaited it keeps its height, so nothing jumps between two letters. */
    private void fit(boolean waiting) {
        list.applyCss();
        double wanted = Math.min(LIST_HEIGHT, list.prefHeight(WIDTH - 16) + 4);
        scroll.setPrefHeight(waiting ? Math.max(wanted, scroll.getPrefHeight()) : wanted);
    }

    private void fill() {
        list.getChildren().clear();
        if (query().length() >= SHORTEST) {
            if (hits == null) list.getChildren().add(waiting("Suche …"));
            else {
                for (ComparisonSource.Offer offer : hits.offers()) list.getChildren().add(row(offer, 2));
                if (!hits.hint().isEmpty()) list.getChildren().add(note(hits.hint()));
            }
            return;
        }
        if (natural == null || !natural.isEmpty() || !problem.isEmpty()) {
            list.getChildren().add(heading("Passt zum Wert im Chart"));
            if (natural == null) list.getChildren().add(waiting("Wird gesucht …"));
            else for (ComparisonSource.Offer offer : natural) list.getChildren().add(row(offer, 10));
            if (!problem.isEmpty()) list.getChildren().add(note(problem));
        }
        section("Zuletzt verglichen", before());
        section("Indizes", others());
    }

    /** The index that fits stands on top already; twice in one list it would look like two different ones. */
    private List<ComparisonSource.Offer> others() {
        return indexes.stream().filter(index -> control.chosen(index.subject()) || natural == null || natural.stream()
                .noneMatch(offer -> offer.available() && offer.subject().equals(ComparisonSource.INDEX) && offer.label().equalsIgnoreCase(index.label()))).toList();
    }

    private void section(String title, List<ComparisonSource.Offer> offers) {
        if (offers.isEmpty()) return;
        list.getChildren().add(heading(title));
        for (ComparisonSource.Offer offer : offers) list.getChildren().add(row(offer, 10));
    }

    /** What was chosen before; whatever is in the chart now is among it, so it can always be unticked here. */
    private List<ComparisonSource.Offer> before() {
        List<ComparisonSource.Offer> offers = new ArrayList<>(ComparisonControl.recent());
        for (ComparisonSpec spec : control.specs()) {
            boolean listed = offers.stream().anyMatch(offer -> offer.subject().equals(spec.subject()));
            if (!listed && !ComparisonSource.relative(spec.subject())) {
                offers.add(new ComparisonSource.Offer(spec.subject(), spec.label(), spec.label(), "", ""));
            }
        }
        offers.removeIf(offer -> indexes.stream().anyMatch(index -> index.subject().equals(offer.subject())));
        return offers;
    }

    /** What cannot be chosen stays in the list, greyed out, and says why when the mouse is on it. */
    private Node row(ComparisonSource.Offer offer, double indent) {
        boolean chosen = control.chosen(offer.subject());
        String reason = chosen ? "" : !offer.available() ? offer.reason() : control.full() ? ComparisonControl.FULL : "";
        CheckBox box = new CheckBox(offer.title());
        box.setId("comparison-" + ComparisonControl.id(offer.subject()));
        box.setSelected(chosen);
        box.setMinWidth(0);
        box.setOnAction(event -> control.toggle(offer));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Label detail = new Label(offer.detail());
        detail.getStyleClass().add("caption");
        detail.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(6, box, grow, detail);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(2, 4, 2, indent));
        if (reason.isEmpty()) {
            // The whole line counts, not only the small box.
            for (Node rest : List.of(grow, detail)) {
                rest.setOnMouseClicked(event -> {
                    if (event.getButton() == MouseButton.PRIMARY) control.toggle(offer);
                });
            }
        } else {
            box.setMouseTransparent(true);
            box.setFocusTraversable(false);
            row.setOpacity(0.45);
            Tooltip.install(row, new Tooltip(reason));
        }
        return row;
    }

    private static Node heading(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("heading");
        label.setPadding(new Insets(6, 4, 2, 2));
        return label;
    }

    private static Node waiting(String text) {
        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(14, 14);
        progress.setMaxSize(14, 14);
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        HBox row = new HBox(8, progress, label);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 4, 4, 10));
        return row;
    }

    private static Node note(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("muted");
        label.setWrapText(true);
        label.setPadding(new Insets(4, 4, 4, 10));
        return label;
    }

    // ── For tests ──────────────────────────────────────────────

    SearchField field() {
        return search;
    }

    VBox rows() {
        return list;
    }
}
