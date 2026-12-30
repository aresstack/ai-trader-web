package demo.ui.fx.research.product;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductLink.State;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductSwitch;
import com.aresstack.aitrader.domain.product.ProductText;
import demo.ui.fx.research.product.ProductPicture.Figure;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Facts;
import demo.ui.fx.ui.IconButton;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * How a warrant, knock-out or certificate stands, for any window: one sentence on the time and movement it still
 * needs, the figures behind it and what becomes of it when its underlying moves. For the user's own pieces when there
 * are any. A window puts it in with one line and tells it what is shown:
 *
 * <pre>{@code
 * ProductView product = ProductView.of(context.research(), ProductView.Size.SMALL);
 * column.getChildren().add(product);
 * product.show(instrument);      // whenever another security is shown; a share leaves no gap
 * product.close();               // with the window
 * }</pre>
 */
public final class ProductView extends VBox implements AutoCloseable {
    public enum Size {
        /** The sentence and the figures, e.g. for the preview of a row. */
        SMALL,
        /** Also what the product is worth at other prices and on other days. */
        FULL
    }

    private static final PseudoClass MISSING = PseudoClass.getPseudoClass("missing");
    /** What brings more, keeping or changing. */
    private static final PseudoClass BEST = PseudoClass.getPseudoClass("best");

    private final ProductDesk desk;
    private final Size size;
    private final Label title = new Label();
    private final IconButton reassign = new IconButton(Icons.SEARCH, "Anderen Basiswert zuordnen");
    private final Label sentence = new Label();
    private final CompactComboBox<Instrument> choice = new CompactComboBox<>(ProductView::named);
    private final TextField search = new TextField();
    private final InstrumentFinder finder;
    private final VBox figures = new VBox();
    private final GridPane outlook = new GridPane();
    private final ProductWhatIf whatIf = new ProductWhatIf();
    /** What could take its place; only on the full view. */
    private final ProductSuccession succession;
    private final List<Label> values = new ArrayList<>();
    private final List<Label> cells = new ArrayList<>();
    private List<String> names = List.of();
    private List<String> days = List.of();
    private Instrument shown;
    private ProductPicture picture;
    /** The change the user looks at, set on the FX thread and read where the next picture is worked out. */
    private volatile ProductSwitch change;
    private Subscription following;
    private boolean filling;

    /** The view on the services of the running program; without them it stays empty. */
    public static ProductView of(ResearchServices services, Size size) {
        return new ProductView(services.find(ProductDesk.class).orElse(null), size, services);
    }

    private ProductView(ProductDesk desk, Size size, ResearchServices services) {
        super(6);
        this.desk = desk;
        this.size = size;
        succession = size == Size.FULL && desk != null ? new ProductSuccession(desk, services, this::compare) : null;
        getStyleClass().add("product-view");
        title.setId("product-title");
        title.getStyleClass().add("heading");
        title.setMinHeight(Region.USE_PREF_SIZE);
        sentence.setId("product-sentence");
        sentence.getStyleClass().add("product-sentence");
        sentence.setWrapText(true);
        sentence.setMinHeight(Region.USE_PREF_SIZE);
        choice.setPromptText("Basiswert wählen");
        choice.setId("product-choice");
        choice.setOnAction(event -> {
            if (!filling && choice.getValue() != null) choose(choice.getValue());
        });
        search.setId("product-search");
        search.setPromptText("Basiswert: Name, ISIN oder WKN");
        finder = desk == null ? null : new InstrumentFinder(search, desk.overview(), desk.worker(), this::place, (found, shift, alt) -> choose(found));
        reassign.setId("product-change");
        reassign.setOnAction(event -> {
            visible(search, !search.isVisible());
            if (search.isVisible()) search.requestFocus();
        });
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        HBox head = new HBox(6, title, between, reassign);
        head.setAlignment(Pos.CENTER_LEFT);
        outlook.getStyleClass().add("product-outlook");
        getChildren().addAll(head, sentence, choice, search, figures);
        if (size == Size.FULL) getChildren().addAll(outlook, whatIf);
        if (succession != null) getChildren().add(succession);
        gone(this);
    }

    /** Shows how this security stands, or nothing at all when it is no product; null for none. */
    public void show(Instrument instrument) {
        if (Objects.equals(id(instrument), id(shown))) return;
        stop();
        shown = instrument;
        picture = null;
        closeSearch();
        if (instrument == null || desk == null || desk.links().find(instrument).state() == State.ITSELF) {
            gone(this);
            return;
        }
        following = desk.situations().follow(instrument, situation -> picture(instrument, situation));
    }

    /** Works out what is shown, never on the FX thread. */
    private void picture(Instrument instrument, ProductSituation situation) {
        ProductPicture next = ProductPicture.of(situation, change);
        Platform.runLater(() -> {
            if (shown == instrument) paint(next);
        });
    }

    /** Unfolds what could take the place of the product, whether or not it is time to change. */
    void openSuccessors() {
        if (succession != null) succession.open();
    }

    /** The user looks at another change, or at none. */
    private void compare(ProductSwitch other) {
        change = other;
        Instrument instrument = shown;
        ProductPicture now = picture;
        if (now != null) desk.worker().execute(() -> picture(instrument, now.situation()));
    }

    /** What is shown right now, e.g. for an advisor; null while nothing is. */
    public ProductSituation situation() {
        return picture == null ? null : picture.situation();
    }

    @Override public void close() {
        stop();
        shown = null;
    }

    private void stop() {
        if (following != null) following.close();
        following = null;
        if (finder != null) finder.hide();
        if (succession != null) succession.close();
    }

    // ── Another underlying ──────────────────────────────────────

    private void choose(Instrument underlying) {
        if (shown != null) desk.links().choose(shown, underlying);
        closeSearch();
    }

    private void closeSearch() {
        search.clear();
        gone(search);
    }

    private void place(Popup hits, Region content) {
        var bounds = search.localToScreen(search.getBoundsInLocal());
        if (bounds == null) return;
        content.setPrefWidth(Math.max(360, bounds.getWidth()));
        hits.show(search, bounds.getMinX(), bounds.getMaxY() + 4);
    }

    private static String id(Instrument instrument) {
        return instrument == null ? null : instrument.id();
    }

    // ── Painting ────────────────────────────────────────────────

    void paint(ProductPicture next) {
        picture = next;
        ProductLink link = next.situation().link();
        visible(this, link.product());
        if (!link.product()) return;
        text(title, next.title(), next.description());
        text(sentence, next.sentence().isEmpty() ? next.situation().gap() : next.sentence(), "");
        offer(link);
        // Nobody could tell what moves it: the user is asked at once. A wrong answer is changed on the full view.
        if (link.state() == State.UNKNOWN) visible(search, true);
        visible(reassign, size == Size.FULL && link.known());
        visible(figures, !next.figures().isEmpty());
        show(next.figures());
        if (size == Size.FULL) {
            boolean valued = !next.rows().isEmpty() && !next.situation().knockedOut();
            visible(outlook, valued);
            visible(whatIf, valued);
            if (valued) {
                show(next);
                whatIf.show(next.situation());
            }
        }
        if (succession != null) succession.show(next.situation());
    }

    /** Several underlyings fit: the user says once which one it is. */
    private void offer(ProductLink link) {
        boolean open = link.state() == State.AMBIGUOUS;
        visible(choice, open);
        if (!open || choice.getItems().equals(link.candidates())) return;
        filling = true;
        choice.getItems().setAll(link.candidates());
        choice.setValue(null);
        filling = false;
    }

    private void show(List<Figure> next) {
        List<String> wanted = next.stream().map(Figure::name).toList();
        if (!wanted.equals(names)) {
            names = wanted;
            values.clear();
            Facts facts = new Facts();
            for (String name : wanted) values.add(facts.add(name));
            figures.getChildren().setAll(facts);
        }
        for (int k = 0; k < next.size(); k++) show(values.get(k), next.get(k));
    }

    private void show(ProductPicture next) {
        if (!next.days().equals(days)) build(next);
        int k = 0;
        for (ProductPicture.Row row : next.rows()) {
            cells.get(k++).setText(row.underlying());
            for (int column = 0; column < row.values().size(); column++) {
                Label cell = cells.get(k++);
                show(cell, row.values().get(column));
                cell.pseudoClassStateChanged(BEST, column == row.best());
            }
        }
    }

    /** One row per move, one column per day, the numbers below each other. */
    private void build(ProductPicture next) {
        days = next.days();
        cells.clear();
        outlook.getChildren().clear();
        outlook.getColumnConstraints().clear();
        header(ProductText.underlying(next.situation().link().subject()).substring(4), 0, 2);
        for (int column = 0; column < days.size(); column++) header(days.get(column), column + 2, 1);
        for (int row = 0; row < next.rows().size(); row++) {
            Label move = new Label(next.rows().get(row).move());
            move.getStyleClass().add("muted");
            place(move, 0, row + 1);
            for (int column = 0; column <= days.size(); column++) {
                Label cell = new Label();
                cells.add(cell);
                place(cell, column + 1, row + 1);
            }
        }
        for (int column = 0; column < days.size() + 2; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setHalignment(HPos.RIGHT);
            constraints.setMinWidth(Region.USE_PREF_SIZE);
            // The columns stay together; spare room stands at the right edge.
            constraints.setHgrow(Priority.NEVER);
            outlook.getColumnConstraints().add(constraints);
        }
    }

    private void header(String text, int column, int span) {
        Label header = new Label(text);
        header.getStyleClass().add("caption");
        place(header, column, 0);
        GridPane.setColumnSpan(header, span);
    }

    private void place(Label cell, int column, int row) {
        cell.setMinWidth(Region.USE_PREF_SIZE);
        outlook.add(cell, column, row);
    }

    static void show(Label label, Figure figure) {
        text(label, figure.text(), figure.explanation());
        tone(label, figure.tone());
        label.pseudoClassStateChanged(MISSING, figure.missing());
    }

    private static void tone(Label label, int tone) {
        String wanted = tone > 0 ? "price-up" : tone < 0 ? "price-down" : "";
        if (!wanted.isEmpty() && label.getStyleClass().contains(wanted)) return;
        label.getStyleClass().removeAll("price-up", "price-down");
        if (!wanted.isEmpty()) label.getStyleClass().add(wanted);
    }

    /** Changes only what is different, so that nothing is laid out again every second. */
    private static void text(Label label, String text, String explanation) {
        if (!text.equals(label.getText())) label.setText(text);
        String before = label.getTooltip() == null ? "" : label.getTooltip().getText();
        if (explanation.equals(before)) return;
        if (explanation.isEmpty()) label.setTooltip(null);
        else if (label.getTooltip() == null) label.setTooltip(new Tooltip(explanation));
        else label.getTooltip().setText(explanation);
    }

    private static String named(Instrument candidate) {
        String key = !candidate.isin().isEmpty() ? candidate.isin() : candidate.wkn();
        return key.isEmpty() || candidate.name().contains(key) ? candidate.name() : candidate.name() + " (" + key + ")";
    }

    private static void gone(Node node) {
        visible(node, false);
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }
}
