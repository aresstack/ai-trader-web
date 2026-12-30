package demo.ui.fx.research.journal;

import com.aresstack.aitrader.application.advisors.AdvisorVoice;
import com.aresstack.aitrader.application.journal.Journal;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.journal.JournalReason;
import com.aresstack.aitrader.domain.journal.JournalText;
import com.aresstack.aitrader.domain.journal.JournalTrade;
import demo.ui.fx.practice.Numbers;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Everything about one trade: how it went, its picture, and the user's two sentences. */
final class TradeDetail extends ScrollPane implements AutoCloseable {
    /** Stands for "take it from my sentence" among the reasons. */
    private static final String AUTOMATIC = "";

    private final Journal journal;
    private final Supplier<Instant> now;
    private final BiConsumer<PanelKind, JournalTrade> open;
    private final Label name = JournalUi.label("", "trade-name"), result = new Label(), story = JournalUi.label("", "story"), plan = JournalUi.label("", "story");
    private final TradeChart chart;
    private final SentenceField why, lesson;
    private final ChoiceMenu<String> reason = new ChoiceMenu<>("Womit dieses Geschäft verglichen wird");
    private final TextField stop = new TextField();
    private final Label stopName = new Label("Stopp war geplant bei");
    private final HBox stopRow = new HBox(6, stopName, stop);
    private JournalTrade shown;
    private boolean filling;

    TradeDetail(DesktopContext context, Journal journal, Supplier<Instant> now, Supplier<AdvisorVoice> voice, BiConsumer<PanelKind, JournalTrade> open) {
        this.journal = journal;
        this.now = now;
        this.open = open;
        setId("journal-detail");
        getStyleClass().add("detail-scroll");
        chart = new TradeChart(context);
        why = new SentenceField("journal-why", "Warum hast du gekauft?", "Ein Satz genügt, z. B. „Nach guten Zahlen zurückgefallen“", voice);
        lesson = new SentenceField("journal-lesson", "Was hast du daraus gelernt?", "Ehrlich ist wichtiger als schön, z. B. „Zu lange gehofft“", voice);
        result.setId("journal-result");
        result.getStyleClass().add("trade-result");
        result.setMinWidth(Region.USE_PREF_SIZE);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        HBox head = new HBox(12, name, result);
        head.setAlignment(Pos.BASELINE_LEFT);
        reason.setId("journal-reason");
        for (JournalReason one : JournalReason.values()) reason.add(one.name(), one.label());
        reason.add(AUTOMATIC, "Aus meinem Satz lesen");
        reason.setOnChosen(chosen -> {
            if (!filling && shown != null) journal.note(shown.id(), note -> note.reason(chosen.isEmpty() ? null : JournalReason.valueOf(chosen)));
        });
        Label about = new Label("Grund");
        about.getStyleClass().add("caption");
        HBox reasons = new HBox(6, about, reason);
        reasons.setAlignment(Pos.CENTER_LEFT);
        stopName.getStyleClass().add("caption");
        stop.setId("journal-stop");
        stop.setPrefColumnCount(7);
        stop.setPromptText("Kurs");
        JournalUi.tip(stop, "Wo wolltest du den Verlust begrenzen? Mit dem Stopp lässt sich ausrechnen, wie viel du riskiert hast.");
        stop.setOnAction(event -> keepStop());
        stop.focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) keepStop();
        });
        stopRow.setAlignment(Pos.CENTER_LEFT);
        HBox links = new HBox(14, JournalUi.link("Chart öffnen", () -> go(PanelKind.CHART)), JournalUi.link("Nachrichten", () -> go(PanelKind.NEWS)));
        links.setAlignment(Pos.CENTER_LEFT);
        VBox page = new VBox(9, head, story, plan, chart, why, reasons, lesson, stopRow, links);
        page.getStyleClass().add("detail-page");
        setContent(page);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setMinSize(0, 0);
    }

    private void go(PanelKind kind) {
        if (shown != null) open.accept(kind, shown);
    }

    JournalTrade shown() {
        return shown;
    }

    TradeChart chart() {
        return chart;
    }

    void show(JournalTrade trade) {
        boolean another = shown == null || !shown.id().equals(trade.id());
        // Leaving the field belongs to the trade it was typed for.
        if (another) keepStop();
        shown = trade;
        String id = trade.id();
        name.setText(trade.instrument().label());
        JournalUi.tip(name, "WKN " + (trade.instrument().wkn().isEmpty() ? "–" : trade.instrument().wkn()) + ", ISIN " + (trade.instrument().isin().isEmpty() ? "–" : trade.instrument().isin()));
        result.setText(trade.result() == null ? "läuft" : JournalText.signed(trade.result()) + (trade.percent() == null ? "" : "  " + JournalText.percent(trade.percent())));
        JournalUi.colour(result, trade.result());
        JournalUi.tip(result, trade.closed() ? null : "Nur die schon verkauften Stücke zählen.");
        story.setText(TradeWords.story(trade, now.get()));
        plan.setText(TradeWords.plan(trade));
        chart.show(trade, now.get());
        if (another) {
            why.show(trade.why(), text -> journal.note(id, note -> note.why(text)));
            lesson.show(trade.note().lesson(), text -> journal.note(id, note -> note.lesson(text)));
            setVvalue(0);
        } else {
            why.refresh(trade.why());
            lesson.refresh(trade.note().lesson());
        }
        JournalUi.show(lesson, trade.closed());
        filling = true;
        JournalReason read = trade.with(trade.note().reason(null)).reason();
        reason.setAvailable(AUTOMATIC, true, read == null ? "Aus meinem Satz lesen" : read.label() + ", aus deinem Satz", null);
        reason.setWanted(trade.note().reason() == null ? AUTOMATIC : trade.note().reason().name());
        if (!stop.isFocused()) stop.setText(trade.stop() == null ? "" : Numbers.price(trade.stop()));
        filling = false;
    }

    private void keepStop() {
        if (filling || shown == null) return;
        String text = stop.getText() == null ? "" : stop.getText().strip();
        BigDecimal value = text.isEmpty() ? null : Numbers.positive(text).orElse(null);
        boolean unreadable = !text.isEmpty() && value == null;
        BigDecimal before = shown.stop();
        if (unreadable || value == null && before == null || value != null && before != null && (value.compareTo(before) == 0 || text.equals(Numbers.price(before)))) {
            if (unreadable) stop.setText(before == null ? "" : Numbers.price(before));
            return;
        }
        journal.note(shown.id(), note -> note.planned(value, note.target()));
    }

    @Override public void close() {
        keepStop();
        why.close();
        lesson.close();
        chart.close();
    }
}
