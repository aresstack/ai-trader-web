package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.trader.PositionSize;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.school.CostRecovery;
import com.aresstack.aitrader.domain.school.Leverage;
import com.aresstack.aitrader.domain.school.LossRecovery;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TradingText;
import demo.ui.fx.ui.Terms;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The four small calculators. Each one is there with an example filled in, works out its result while one types, says
 * it in a sentence, and remembers the figures.
 */
final class Calculators {
    enum Kind {
        SIZE("stueckzahl", "Wie viele Stücke?", "Positionsgröße Stückzahl Verlust begrenzen Risiko Stopp"),
        COSTS("gewinnschwelle", "Ab wann im Plus?", "Gewinnschwelle Gebühren Kosten Break-even"),
        LOSS("aufholen", "Verlust wieder aufholen", "Aufholbedarf Verlust Gewinn Prozent"),
        LEVERAGE("hebel", "Hebel eines Scheins", "Hebel Omega Delta Optionsschein Knock-out Bezugsverhältnis");

        final String id;
        final String title;
        private final String words;

        Kind(String id, String title, String words) {
            this.id = id;
            this.title = title;
            this.words = words;
        }

        /** The calculators whose name or subject has every word typed; all of them for an empty text. */
        static List<Kind> find(String typed) {
            String[] wanted = typed.toLowerCase(Locale.GERMAN).split("\\s+");
            return Arrays.stream(values()).filter(kind -> {
                String text = (kind.title + " " + kind.words).toLowerCase(Locale.GERMAN);
                return Arrays.stream(wanted).allMatch(text::contains);
            }).toList();
        }
    }

    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private Calculators() {
    }

    static Node page(Kind kind, School school) {
        return switch (kind) {
            case SIZE -> new Size(school).build();
            case COSTS -> new Costs(school).build();
            case LOSS -> new Loss(school).build();
            case LEVERAGE -> new Lever(school).build();
        };
    }

    /** Fields on top, the result below: one large figure, a sentence, and what else is worth knowing. */
    private abstract static class Calculator {
        final School school;
        final Kind kind;
        final Article page = new Article();
        private final GridPane form = new GridPane();
        private final Label figure = Article.words("", "result-figure");
        private final Label sentence = Article.words("", "result-sentence");
        private final VBox more = new VBox();

        Calculator(School school, Kind kind) {
            this.school = school;
            this.kind = kind;
        }

        Node build() {
            page.title(kind.title);
            page.note(about());
            form.getStyleClass().add("calculator-form");
            page.add(form);
            fields();
            VBox result = new VBox(figure, sentence, more);
            result.getStyleClass().addAll("article-box", "result");
            if (kind == Kind.SIZE) Confidential.stake(result);
            page.add(result);
            calculate();
            return page;
        }

        abstract String about();

        abstract void fields();

        /** Shows the result of what the fields say; throws with a sentence when they make none. */
        abstract void result();

        final void calculate() {
            more.getChildren().clear();
            try {
                result();
            } catch (IllegalArgumentException | ArithmeticException none) {
                figure.setText(TradingText.MISSING);
                sentence.setText(none instanceof IllegalArgumentException ? none.getMessage() : "Das lässt sich nicht ausrechnen.");
            }
        }

        final void say(String figure, String sentence) {
            this.figure.setText(figure);
            this.sentence.setText(sentence);
        }

        final void add(Node node) {
            more.getChildren().add(node);
        }

        /**
         * @param name  as the form calls it, also the term the glossary explains
         * @param start the example that stands there the first time
         */
        final TextField field(String name, String unit, String start) {
            String note = "calculator." + kind.id + "." + form.getRowCount();
            TextField field = new TextField(school.store().noted(note, start));
            field.setPrefColumnCount(8);
            field.setAlignment(Pos.CENTER_RIGHT);
            field.setAccessibleText(name);
            field.textProperty().addListener((observable, before, text) -> {
                school.store().note(note, text);
                calculate();
            });
            row(name, new HBox(field, new Label(unit)));
            return field;
        }

        final void row(String name, HBox line) {
            Label label = new Label(name);
            label.setMinWidth(Region.USE_PREF_SIZE);
            Terms.explain(label, name);
            line.getStyleClass().add("calculator-field");
            line.setAlignment(Pos.CENTER_LEFT);
            form.addRow(form.getRowCount(), label, line);
        }

        final BigDecimal number(TextField field) {
            Optional<BigDecimal> number = read(field.getText());
            field.pseudoClassStateChanged(INVALID, number.isEmpty() && !field.getText().isBlank());
            return number.orElseThrow(() -> new Missing(field.getText().isBlank() ? "„" + field.getAccessibleText() + "“ fehlt noch."
                    : "„" + field.getText().strip() + "“ ist keine Zahl."));
        }
    }

    private static final class Missing extends IllegalArgumentException {
        Missing(String message) {
            super(message);
        }
    }

    /** A number as one types it; a ratio may also be written as "10:1", for ten papers for one share. */
    static Optional<BigDecimal> read(String text) {
        String typed = text == null ? "" : text.strip();
        String[] ratio = typed.replaceAll("\\s*(zu|/)\\s*", ":").split(":");
        if (ratio.length == 2) {
            Optional<BigDecimal> papers = TradingText.parse(ratio[0]), shares = TradingText.parse(ratio[1]);
            if (papers.isEmpty() || shares.isEmpty() || papers.get().signum() <= 0) return Optional.empty();
            return Optional.of(shares.get().divide(papers.get(), java.math.MathContext.DECIMAL64));
        }
        return TradingText.parse(typed);
    }

    private static String euro(BigDecimal amount) {
        return TradingText.money(new Money(amount, "EUR"));
    }

    /** "2.000 €" where there are no cents to show. */
    private static String whole(Money amount) {
        return amount.amount().stripTrailingZeros().scale() <= 0 ? TradingText.number(amount.amount(), 0) + " €" : TradingText.money(amount);
    }

    private static String percent(BigDecimal value) {
        BigDecimal rounded = value.setScale(1, java.math.RoundingMode.HALF_UP);
        return TradingText.number(rounded, rounded.stripTrailingZeros().scale() <= 0 ? 0 : 1) + " %";
    }

    /** How many pieces fit the loss and the money one trade may take, as "Mein Handel" says. */
    private static final class Size extends Calculator {
        private TextField entry, stop, costs;

        Size(School school) {
            super(school, Kind.SIZE);
        }

        @Override String about() {
            return "So viele Stücke, dass ein Fehlgriff nicht mehr kostet, als du dir vorgenommen hast.";
        }

        @Override void fields() {
            entry = field("Einstieg", "€", "50,00");
            stop = field("Stopp", "€", "47,00");
            costs = field("Gebühren für Kauf und Verkauf", "€", "10,00");
            Button change = new Button();
            change.getStyleClass().add("school-link");
            change.setGraphic(Icons.of(Icons.SLIDERS, 13));
            change.setAccessibleText("Mein Handel");
            change.setMinWidth(Region.USE_PREF_SIZE);
            Label limits = new Label();
            HBox line = new HBox(limits, change);
            profiles().ifPresentOrElse(profiles -> {
                Runnable show = () -> {
                    TraderProfile now = profiles.current();
                    limits.setText(whole(now.lossPerTrade()) + " Verlust, " + whole(now.stakePerTrade()) + " Einsatz");
                };
                show.run();
                change.setText("Ändern");
                change.setOnAction(event -> TraderProfilePane.open(change, profiles));
                // As long as this page is on screen it follows what is changed there.
                var following = new Object[1];
                line.sceneProperty().addListener((observable, before, scene) -> {
                    try {
                        if (following[0] instanceof AutoCloseable open) open.close();
                    } catch (Exception impossible) {
                        throw new IllegalStateException(impossible);
                    }
                    following[0] = scene == null ? null : profiles.onChange(changed -> javafx.application.Platform.runLater(() -> {
                        show.run();
                        calculate();
                    }));
                });
            }, () -> change.setVisible(false));
            row("Höchstens je Handel", line);
        }

        private Optional<TraderProfiles> profiles() {
            return school.context().research().find(TraderProfiles.class);
        }

        @Override void result() {
            TraderProfile profile = profiles().map(TraderProfiles::current).orElseGet(TraderProfile::standard);
            BigDecimal from = number(entry), to = number(stop), fees = number(costs);
            if (from.signum() <= 0) throw new Missing("Der Einstieg muss größer als null sein.");
            if (to.signum() < 0 || to.compareTo(from) >= 0) throw new Missing("Der Stopp liegt unter dem Einstieg.");
            if (fees.signum() < 0) throw new Missing("Gebühren sind nie kleiner als null.");
            PositionSize size = PositionSize.of(profile, from, to, BigDecimal.ONE, new Money(fees, TraderProfile.CURRENCY));
            boolean loss = size.limit() == PositionSize.Limit.LOSS;
            if (size.none()) {
                say("Kein Stück", loss ? "Schon ein Stück würde mehr kosten, als ein Handel verlieren darf. Ein näherer Stopp oder ein kleinerer Wert hilft."
                        : "Ein Stück kostet mehr, als ein Handel binden darf.");
                return;
            }
            say(TradingText.quantity(size.quantity()) + " Stück", "Einsatz " + TradingText.money(size.stake()) + ". Fällt der Kurs bis zum Stopp, verlierst du "
                    + TradingText.money(size.loss()) + ", Gebühren eingerechnet.");
            add(Article.words(loss ? "Mehr Stücke würden den höchsten Verlust überschreiten." : "Mehr Stücke würden den höchsten Einsatz überschreiten.", "article-note"));
        }
    }

    /** The price from which a trade earns something. */
    private static final class Costs extends Calculator {
        private TextField pieces, bought, buyFee, sellFee;

        Costs(School school) {
            super(school, Kind.COSTS);
        }

        @Override String about() {
            return "Bei welchem Kurs die Gebühren verdient sind.";
        }

        @Override void fields() {
            pieces = field("Stückzahl", "Stück", "100");
            bought = field("Kaufkurs", "€", "2,00");
            buyFee = field("Gebühr beim Kauf", "€", "5,00");
            sellFee = field("Gebühr beim Verkauf", "€", "5,00");
        }

        @Override void result() {
            CostRecovery needed = CostRecovery.of(number(pieces), number(bought), number(buyFee), number(sellFee));
            say(TradingText.price(needed.price()) + " €", "Bis dahin muss der Kurs um " + percent(needed.percent()) + " steigen. Kauf und Verkauf kosten zusammen "
                    + euro(needed.costs()) + ".");
            add(Article.words("Verkauft wird zum Geldkurs. Bei Scheinen kommt deshalb die Spanne noch dazu.", "article-note"));
        }
    }

    /** What it takes to be back where one was. */
    private static final class Loss extends Calculator {
        private static final double LONGEST = 220;
        private TextField loss;

        Loss(School school) {
            super(school, Kind.LOSS);
        }

        @Override String about() {
            return "Wie viel Gewinn ein Verlust danach verlangt.";
        }

        @Override void fields() {
            loss = field("Verlust", "%", "30");
        }

        @Override void result() {
            BigDecimal lost = number(loss);
            BigDecimal needed = LossRecovery.gainNeeded(lost);
            say("+" + percent(needed), "So viel musst du nach " + percent(lost) + " Verlust gewinnen, um wieder bei null zu sein.");
            VBox table = new VBox();
            table.getStyleClass().add("loss-table");
            for (int each : List.of(10, 20, 30, 50, 70)) {
                BigDecimal gain = LossRecovery.gainNeeded(BigDecimal.valueOf(each));
                Region bar = new Region();
                bar.getStyleClass().add("loss-bar");
                bar.setPrefWidth(Math.max(2, LONGEST * gain.doubleValue() / 233.4));
                Label from = new Label("−" + each + " %"), to = new Label("+" + TradingText.number(gain, 0) + " %");
                from.setMinWidth(Region.USE_PREF_SIZE);
                HBox row = new HBox(from, bar, to);
                row.getStyleClass().add("loss-row");
                table.getChildren().add(row);
            }
            add(table);
        }
    }

    /** How strongly a paper follows its underlying. */
    private static final class Lever extends Calculator {
        private TextField underlying, paper, ratio, delta;

        Lever(School school) {
            super(school, Kind.LEVERAGE);
        }

        @Override String about() {
            return "Wie stark ein Optionsschein oder Knock-out die Bewegung der Aktie mitmacht.";
        }

        @Override void fields() {
            underlying = field("Kurs des Basiswerts", "€", "100,00");
            paper = field("Kurs des Scheins", "€", "0,80");
            ratio = field("Bezugsverhältnis", "", "0,1");
            delta = field("Delta", "", "0,60");
        }

        @Override void result() {
            Leverage leverage = Leverage.of(number(underlying), number(paper), number(ratio), number(delta));
            BigDecimal five = BigDecimal.valueOf(-5);
            say("Omega " + TradingText.number(leverage.omega(), 1), "Steigt die Aktie um 1 %, steigt der Schein ungefähr um " + percent(leverage.omega())
                    + ". Fällt sie um 5 %, verliert er ungefähr " + percent(leverage.change(five).abs()) + ".");
            add(Article.words("Einfacher Hebel " + TradingText.number(leverage.simple(), 1) + ". Er tut so, als machte der Schein jede Bewegung ganz mit.", "article-note"));
            if (leverage.change(five).abs().compareTo(HUNDRED) >= 0) add(Article.words("Mehr als alles kann ein Schein nicht verlieren.", "article-note"));
        }
    }
}
