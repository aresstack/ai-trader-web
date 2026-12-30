package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.product.ReportOutcome;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.ui.StyleSwitch;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * What the next figures of a company mean for the user: for shares in the depot the usual jump in money, for a warrant or
 * knock-out what a sale brings after it and how far the share has to rise for it not to lose. Of a product that is only
 * on a watchlist it tells the same for one piece bought now. The amounts follow the prices while somebody sees them.
 */
final class ReportStakes extends VBox implements AutoCloseable {
    /** More products on one company would push everything else out of sight. */
    private static final int MOST = 4;
    private static final String LESSON = "derivate/erwartete-schwankung";
    private static final String MODEL = "Geschätzt mit dem Kurs von jetzt. Wie weit der Aufschlag vor den Zahlen danach wirklich verschwindet, weiß vorher niemand.";

    /** What is told, and about which report. */
    private record Shown(List<OwnValues.Stake> stakes, GermanMoment moment, double usual, OptionalDouble largest) {
    }

    private final EventDesk desk;
    private final List<Product> products = new ArrayList<>();
    private final OnScreen seen;
    private Shown shown;

    ReportStakes(EventDesk desk) {
        super(10);
        this.desk = desk;
        setId("events-stakes");
        getStyleClass().add("event-stakes");
        seen = OnScreen.follow(this, now -> products.forEach(now ? Product::follow : Product::rest));
    }

    /**
     * Shows what these securities have at stake.
     *
     * @return whether there is anything to say; not without knowing how far the price usually jumps
     */
    boolean show(List<OwnValues.Stake> stakes, GermanMoment moment, EarningsRecord record) {
        OptionalDouble usual = record == null ? OptionalDouble.empty() : record.usual();
        Shown next = stakes.isEmpty() || usual.isEmpty() ? null : new Shown(stakes, moment, usual.getAsDouble(), record.largest());
        if (Objects.equals(next, shown)) return next != null;
        shown = next;
        // A product told already keeps its place and its amounts when only something else has changed.
        List<Product> former = List.copyOf(products);
        products.clear();
        List<Node> parts = new ArrayList<>();
        if (next != null) {
            next.stakes().stream().filter(stake -> !stake.link().product()).map(this::share).forEach(parts::add);
            List<OwnValues.Stake> derived = next.stakes().stream().filter(stake -> stake.link().product()).toList();
            derived.stream().limit(MOST).map(stake -> former.stream().filter(product -> product.tells(stake, next)).findFirst().orElseGet(() -> new Product(stake, next)))
                    .forEach(products::add);
            parts.addAll(products);
            if (derived.size() > MOST) parts.add(small("Dazu " + (derived.size() - MOST) + " weitere Scheine auf diese Aktie."));
        }
        former.stream().filter(product -> !products.contains(product)).forEach(Product::rest);
        getChildren().setAll(parts);
        if (OnScreen.seen(this)) products.forEach(Product::follow);
        return next != null;
    }

    private Node share(OwnValues.Stake stake) {
        Money value = stake.value();
        Label line = text(value == null ? "Deine Aktien: üblich sind danach ±" + ProductText.percent(shown.usual() / 100) + "."
                : EventPhrases.swing(stake.holding().quantity(), value, shown.usual()));
        List<String> more = new ArrayList<>();
        if (value != null) {
            more.add("Jetzt " + (stake.holding().quantity().compareTo(BigDecimal.ONE) > 0 ? "sind sie " : "ist sie ") + ProductText.about(value) + " wert.");
            shown.largest().ifPresent(jump -> more.add("Beim größten Sprung der letzten Berichte, " + BriefingText.signed(jump) + ", wären es "
                    + (jump < 0 ? "−" : "+") + ProductText.about(new Money(value.amount().multiply(BigDecimal.valueOf(jump / 100)), value.currency())) + "."));
        }
        if (shown.moment().overnight()) more.add(EventPhrases.NO_STOP);
        if (!more.isEmpty()) line.setTooltip(EventTile.tooltip(String.join("\n", more)));
        Confidential.mark(line);
        return line;
    }

    @Override public void close() {
        seen.close();
        products.forEach(Product::rest);
        products.clear();
    }

    /** One warrant, knock-out or certificate. */
    private final class Product extends VBox {
        private final OwnValues.Stake stake;
        private final LocalDate day;
        private final double usual;
        private final Label name, worth = small(""), sentence = text(""), gap = small("");
        private final Hyperlink why = new Hyperlink();
        private final GridPane table = new GridPane();
        private final Label head = small(""), brings = small("");
        private final List<Label> cells = new ArrayList<>();
        private Subscription following;

        Product(OwnValues.Stake stake, Shown report) {
            super(3);
            this.stake = stake;
            day = report.moment().answered();
            usual = report.usual();
            getStyleClass().add("event-stake");
            name = text(ProductText.brief(stake.link()));
            name.getStyleClass().add("event-stake-name");
            table.getStyleClass().add("event-figures");
            build();
            why.setText("Warum verliert " + (ProductText.product(stake.link()).startsWith("das ") ? "es" : "er") + " ohne Bewegung?");
            why.getStyleClass().addAll("event-link", "event-why");
            why.setTooltip(EventTile.tooltip(""));
            why.setOnAction(event -> {
                why.setVisited(false);
                desk.context().research().find(SchoolDesk.class).ifPresent(school -> school.start(LESSON));
            });
            getChildren().addAll(name, worth, sentence, table, why, gap);
            boolean held = stake.holding() != null;
            Confidential.mark(held, worth, table);
            worth.setText(held ? pieces() + " Stück" : "Auf der Watchlist");
            for (Node part : List.of(table, sentence, why, gap)) visible(part, false);
        }

        boolean tells(OwnValues.Stake about, Shown report) {
            return stake.equals(about) && day.equals(report.moment().answered()) && usual == report.usual();
        }

        private String pieces() {
            return AlertText.number(stake.holding().quantity());
        }

        private void build() {
            for (int column = 0; column < 3; column++) {
                ColumnConstraints constraints = new ColumnConstraints();
                if (column == 0) constraints.setHgrow(Priority.ALWAYS);
                else constraints.setHalignment(HPos.RIGHT);
                table.getColumnConstraints().add(constraints);
            }
            table.addRow(0, head, brings, small("gegen jetzt"));
            for (int row = 1; row <= 3; row++) {
                Label move = new Label(), value = new Label(), change = new Label();
                move.getStyleClass().add("event-row-name");
                cells.addAll(List.of(move, value, change));
                table.addRow(row, move, value, change);
            }
            table.getChildren().stream().map(Label.class::cast).forEach(cell -> {
                cell.setWrapText(false);
                cell.setMinWidth(Region.USE_PREF_SIZE);
            });
        }

        void follow() {
            if (following != null) return;
            following = desk.context().research().find(ProductSituations.class)
                    .map(products -> products.follow(stake.instrument(), situation -> answered(situation.of(stake.holding())))).orElse(null);
        }

        void rest() {
            if (following != null) following.close();
            following = null;
        }

        /** Calculated where the prices arrive; only the painting happens on the FX thread. */
        private void answered(ProductSituation situation) {
            ReportOutcome outcome = ReportOutcome.of(situation, day, usual).orElse(null);
            String missing = outcome != null || situation.isLoading() ? "" : missing(situation);
            Platform.runLater(() -> {
                if (following != null) paint(outcome, missing);
            });
        }

        private String missing(ProductSituation situation) {
            if (situation.lastDay().filter(day::isAfter).isPresent()) {
                return "Läuft am " + BriefingText.day(situation.lastDay().get(), situation.today()) + " aus, bevor der Kurs auf die Zahlen reagiert.";
            }
            return situation.gap().isEmpty() ? "Was die Zahlen daraus machen, lässt sich hier nicht rechnen." : situation.gap();
        }

        private void paint(ReportOutcome outcome, String missing) {
            visible(gap, !missing.isEmpty());
            change(gap, missing);
            visible(table, outcome != null);
            if (outcome == null) {
                visible(sentence, false);
                visible(why, false);
                return;
            }
            change(worth, stake.holding() != null ? pieces() + " Stück, jetzt " + ProductText.about(outcome.now())
                    : "Auf der Watchlist, ein Stück bringt jetzt " + ProductText.about(outcome.now()));
            String share = ProductText.underlying(outcome.link().subject());
            change(head, share.substring(4) + " danach");
            change(brings, stake.holding() != null ? "Verkauf bringt etwa" : "Ein Stück bringt etwa");
            int cell = 0;
            for (ReportOutcome.Row row : outcome.rows()) {
                change(cells.get(cell++), row.move());
                change(cells.get(cell++), row.value());
                StyleSwitch.move(cells.get(cell), row.gain());
                change(cells.get(cell++), row.change());
            }
            change(sentence, outcome.sentence());
            visible(sentence, !outcome.sentence().isEmpty());
            visible(why, !outcome.reason().isEmpty());
            String reason = outcome.reason() + "\n" + MODEL;
            if (!reason.equals(why.getTooltip().getText())) why.getTooltip().setText(reason);
        }
    }

    // ── Pieces ──────────────────────────────────────────────────

    /** Changes only what is different, so that nothing is laid out again with every price. */
    private static void change(Label label, String text) {
        String together = EventTile.together(text);
        if (!together.equals(label.getText())) label.setText(together);
    }

    private static void visible(Node node, boolean value) {
        node.setVisible(value);
        node.setManaged(value);
    }

    private static Label small(String text) {
        Label label = text(text);
        label.getStyleClass().add("caption");
        return label;
    }

    private static Label text(String text) {
        Label label = new Label(EventTile.together(text));
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
