package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.ReadyQuestion;
import com.aresstack.aitrader.application.python.ReadyQuestion.About;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.screener.StockDesk;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the laboratory can be asked without a script and without an advisor: the {@link ReadyQuestion}s about the share
 * the user looks at, and about their lists. A click calculates. Whoever wants to know something else asks an advisor or
 * writes a script; both start here too.
 */
final class QuestionPage extends ScrollPane implements AutoCloseable {
    /** What the window does with the user's choice. */
    interface Host {
        /**
         * @param key  what a script finds the security or the list by
         * @param name how it is called
         */
        void ask(ReadyQuestion question, String key, String name);

        void writeScript();
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm");
    private static final Duration SETTLED = Duration.millis(400);

    private final Calculations calculations;
    private final LabMarkets markets;
    private final Host host;
    private final List<Row> rows = new ArrayList<>();
    private final CompactComboBox<String> lists = new CompactComboBox<>(name -> name);
    private final QuestionSubject subject;
    private final PauseTransition settled = new PauseTransition(SETTLED);
    private final Runnable forgetLists;
    private boolean closed;

    QuestionPage(Calculations calculations, LabMarkets markets, DesktopContext context, FxWorkspace workspace, Host host) {
        this.calculations = calculations;
        this.markets = markets;
        this.host = host;
        VBox page = new VBox();
        page.getStyleClass().add("lab-questions");
        VBox aboutOne = new VBox(), aboutLists = new VBox();
        for (ReadyQuestion question : ReadyQuestion.values()) {
            Row row = new Row(question);
            rows.add(row);
            (question.about() == About.LIST ? aboutLists : aboutOne).getChildren().add(row);
        }
        lists.setId("lab-lists");
        lists.setAccessibleText("Liste");
        lists.setPromptText("Watchlist");
        lists.setMinWidth(90);
        lists.setMaxWidth(320);
        lists.valueProperty().addListener((property, before, chosen) -> refresh());
        subject = new QuestionSubject(context, workspace, this::refresh);
        Button advisor = new Button("Berater fragen", Icons.of(Icons.CHAT, 14));
        advisor.setId("lab-advisor");
        advisor.setOnAction(event -> AdvisorComposer.get().open());
        Button own = new Button("Eigenes Skript", Icons.of(LabPanel.SCRIPT, 14));
        own.setId("lab-own");
        own.setOnAction(event -> host.writeScript());
        HBox others = new HBox(8, advisor, own);
        others.getStyleClass().add("lab-others");
        HBox which = new HBox(lists);
        which.getStyleClass().add("lab-lists");
        page.getChildren().addAll(subject, aboutOne, which, aboutLists, others);
        page.setMinWidth(0);
        getStyleClass().add("lab-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setContent(page);
        InstrumentDrag.target(page, subject::choose);
        // Python takes some seconds to get ready. Whoever comes with the mouse is about to ask.
        page.addEventHandler(MouseEvent.MOUSE_ENTERED, event -> calculations.warmUp());

        settled.setOnFinished(event -> readLists());
        Runnable changed = () -> Platform.runLater(() -> {
            if (!closed && settled.getStatus() != Animation.Status.RUNNING) settled.play();
        });
        StockDesk.Listener listener = new StockDesk.Listener() {
            @Override public void marketsChanged() {
                changed.run();
            }
        };
        Optional<StockDesk> desk = context.research().find(StockDesk.class);
        desk.ifPresent(one -> one.listen(listener));
        Subscription depot = context.research().find(Holdings.class).map(held -> held.onChange(changed)).orElse(() -> { });
        forgetLists = () -> {
            desk.ifPresent(one -> one.forget(listener));
            depot.close();
        };
        readLists();
        refresh();
    }

    /** One question: a click asks it, and at the right stands when it was answered last. */
    final class Row extends HBox {
        private final ReadyQuestion question;
        private final Button button = AdvisorMay.press(new Button());
        private final Label time = new Label();
        private final Tooltip tip = new Tooltip();

        Row(ReadyQuestion question) {
            this.question = question;
            getStyleClass().add("lab-question");
            setAlignment(Pos.CENTER_LEFT);
            button.setId("lab-ask-" + question.id());
            button.setText(question.text());
            button.setGraphic(Icons.of(icon(question), 16));
            button.setWrapText(true);
            button.setMinWidth(0);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setMinHeight(USE_PREF_SIZE);
            button.setOnAction(event -> ask());
            HBox.setHgrow(button, Priority.ALWAYS);
            time.getStyleClass().add("lab-time");
            time.setMinWidth(USE_PREF_SIZE);
            time.managedProperty().bind(time.textProperty().isNotEmpty());
            getChildren().addAll(button, time);
            // On the row and not on the button, which says nothing any more once it is greyed out.
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            Tooltip.install(this, tip);
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress() && !button.isDisabled()) button.fire();
            });
        }

        /** What the user reads when the mouse rests on it: the reason it is greyed out, if it is, and what it calculates. */
        String tip() {
            return tip.getText();
        }

        /** What it would be asked about now: what a script finds it by, and how it is called. */
        private Optional<Asked> asked() {
            return switch (question.about()) {
                case LIST -> Optional.ofNullable(lists.getValue()).map(list -> new Asked(list, list));
                case PRODUCT -> subject.product().map(product -> new Asked(QuestionSubject.productKey(product), subject.productName(product)));
                case PRICE, SHARE -> subject.value().map(value -> new Asked(QuestionSubject.key(value), subject.name(value)));
            };
        }

        private void ask() {
            asked().ifPresent(about -> host.ask(question, about.key(), about.name()));
        }

        private void refresh() {
            Instrument value = subject.value().orElse(null);
            String why = calculations.running().isPresent() ? "Gerade wird etwas anderes gerechnet." : switch (question.about()) {
                case LIST -> lists.getValue() == null ? "Dafür braucht es eine Watchlist mit mindestens drei Aktien." : "";
                case PRICE -> subject.why();
                case SHARE -> value != null && SecurityForm.of(value) != SecurityForm.STOCK ? "Das gibt es nur für Aktien." : subject.why();
                case PRODUCT -> value != null && subject.product().isEmpty() ? "Das gibt es nur für Optionsscheine, Knock-outs und Zertifikate." : subject.why();
            };
            button.setDisable(!why.isEmpty());
            tip.setText(why.isEmpty() ? question.explanation() : why + "\n\n" + question.explanation());
            Optional<Calculation> last = asked().flatMap(about -> calculations.answered(question, about.key(), about.name()));
            time.setText(last.filter(one -> one.report().ok()).map(one -> TIME.format(one.at().atZone(ZoneId.systemDefault()))).orElse(""));
        }
    }

    private record Asked(String key, String name) {
    }

    private static String icon(ReadyQuestion question) {
        return switch (question) {
            case SETBACKS -> Icons.PULLBACK;
            case MOVES -> Icons.TARGET;
            case EARNINGS -> Icons.CALENDAR;
            case SLUMP -> Icons.VOLUME;
            case VOLATILITY -> Icons.LINE_CHART;
            case HOURS -> Icons.CLOCK;
            case MARKET -> Icons.INDEX;
            case PRODUCT -> Icons.WARRANT;
            case TOGETHER -> Icons.LAYERS;
        };
    }

    /** The user comes with a security; it counts like one named here. */
    void about(Instrument instrument) {
        subject.choose(instrument);
    }

    /** What can be asked right now, and when it was answered last. */
    void refresh() {
        if (subject != null && !closed) rows.forEach(Row::refresh);
    }

    /** Looking up the members of every list may read files. */
    private void readLists() {
        Thread.ofVirtual().name("lab-lists").start(() -> {
            List<String> found = markets.comparable();
            Platform.runLater(() -> {
                if (closed || found.equals(lists.getItems())) return;
                String before = lists.getValue();
                lists.getItems().setAll(found);
                lists.setValue(before != null && found.contains(before) ? before : askedLast(found));
                lists.setDisable(found.isEmpty());
                refresh();
            });
        });
    }

    /** The list the user compared last, also before the program was started again; otherwise the first one. */
    private String askedLast(List<String> lists) {
        return lists.stream().filter(list -> calculations.answered(ReadyQuestion.TOGETHER, list, list).isPresent())
                .max(Comparator.comparing(list -> calculations.answered(ReadyQuestion.TOGETHER, list, list).map(Calculation::at).orElseThrow()))
                .orElse(lists.isEmpty() ? null : lists.getFirst());
    }

    @Override public void close() {
        closed = true;
        settled.stop();
        forgetLists.run();
        subject.close();
    }
}
