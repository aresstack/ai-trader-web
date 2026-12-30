package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.CompanyPortrait;
import com.aresstack.aitrader.application.pullback.PullbackText;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackReview;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ToggleIconButton;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * What the detail is about: the company in one sentence, its price, how far it moved over every span, and the
 * assessment in words. A click on a span looks at that fall instead.
 */
final class DetailHead extends VBox {
    private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");
    private static final String EYE_OFF = Icons.EYE + " M4 3.5 L20 20.5";

    interface Acts {
        /** Remembers the fall, or forgets that again. */
        void watch(boolean on);

        void dismiss(boolean on);

        void span(PullbackSpan span);

        List<MenuItem> menu();
    }

    private final Acts acts;
    private final Label name = PullbackUi.wrapped("", "detail-name");
    private final Label about = PullbackUi.wrapped("", "portrait");
    private final Label price = PullbackUi.whole("", "detail-price"), when = PullbackUi.whole("", "caption");
    private final Label verdict = PullbackUi.wrapped("", "verdict");
    private final FlowPane changes = new FlowPane(4, 4);
    private final Map<PullbackSpan, Button> spans = new EnumMap<>(PullbackSpan.class);
    private final Map<PullbackSpan, Label> moves = new EnumMap<>(PullbackSpan.class);
    private final ToggleIconButton watch = new ToggleIconButton(Icons.EYE, "Beobachten");
    private final ToggleIconButton dismiss = new ToggleIconButton(EYE_OFF, "Verwerfen");
    private final MenuButton trade = new MenuButton("Handeln");

    DetailHead(Acts acts) {
        super(6);
        this.acts = acts;
        getStyleClass().add("detail-head");
        name.setId("pullback-name");
        name.setMinHeight(0);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setMaxWidth(Double.MAX_VALUE);
        watch.setId("pullback-watch");
        watch.setOnAction(event -> acts.watch(watch.isSelected()));
        dismiss.setId("pullback-dismiss");
        dismiss.setOnAction(event -> acts.dismiss(dismiss.isSelected()));
        trade.setId("pullback-trade");
        trade.setMinWidth(MenuButton.USE_PREF_SIZE);
        trade.setTooltip(PullbackUi.tip("Was du mit dieser Aktie jetzt tun kannst"));
        // The entries depend on the stock and on what other features offer at this moment.
        trade.getItems().add(new MenuItem(""));
        trade.setOnShowing(event -> trade.getItems().setAll(acts.menu()));
        AdvisorMay.open(trade, acts::menu);
        HBox title = new HBox(6, name, watch, dismiss, trade);
        title.setAlignment(Pos.TOP_LEFT);
        for (PullbackSpan span : PullbackSpan.values()) changes.getChildren().add(span(span));
        HBox worth = new HBox(8, price, when);
        worth.setAlignment(Pos.BASELINE_LEFT);
        verdict.setId("pullback-verdict");
        getChildren().addAll(title, about, worth, changes, verdict);
    }

    private Button span(PullbackSpan span) {
        Label move = PullbackUi.whole("", "figure");
        Button button = new Button(span.label(), move);
        button.setId("pullback-span-" + span.id());
        button.setContentDisplay(javafx.scene.control.ContentDisplay.BOTTOM);
        button.getStyleClass().add("span-move");
        button.setFocusTraversable(false);
        button.setTooltip(PullbackUi.tip("Den Rückgang über diesen Zeitraum ansehen: Grund, Zerlegung und Vergleichsfälle"));
        button.setOnAction(event -> acts.span(span));
        AdvisorMay.press(button);
        spans.put(span, button);
        moves.put(span, move);
        return button;
    }

    void show(Pullback pullback) {
        name.setText(pullback.stock().name());
        String portrait = CompanyPortrait.of(CompanyDirectory.bundled().of(pullback.isin()).orElse(null), null);
        String kind = String.join(" · ", Stream.of(pullback.stock().symbol(), pullback.stock().sector()).filter(text -> !text.isBlank()).toList());
        about.setText(portrait == null || portrait.isBlank() ? kind : portrait);
        PullbackUi.tip(about, portrait == null || portrait.isBlank() ? "" : kind);
        PullbackUi.show(about, !about.getText().isEmpty());
        price.setText(PullbackText.price(pullback.drop().price(), pullback.stock().currency()));
        when.setText(PullbackTable.when(pullback.drop()));
        spans.forEach((span, button) -> button.pseudoClassStateChanged(CHOSEN, span == pullback.span()));
        move(pullback.span(), pullback.drop().percent());
        PullbackVerdict judged = pullback.verdict();
        verdict.setText(judged == null ? "" : capital(judged.text()) + (judged.reason().endsWith(".") ? "" : "."));
        PullbackUi.tip(verdict, "Aus den Zahlen errechnet, keine Empfehlung");
        PullbackUi.show(verdict, judged != null);
        mark(pullback.mark(), pullback.drop().fell());
    }

    /** @param known the change over every span the prices reach back for; the others are greyed */
    void show(Map<PullbackSpan, Double> known) {
        spans.forEach((span, button) -> {
            Double change = known.get(span);
            button.setDisable(change == null);
            move(span, change);
        });
    }

    private void move(PullbackSpan span, Double change) {
        PullbackUi.move(moves.get(span), change);
        if (change == null) moves.get(span).setText("–");
    }

    /** Another stock: what the one before did is not its own. */
    void clear() {
        for (PullbackSpan span : PullbackSpan.values()) move(span, null);
    }

    private void mark(PullbackMark mark, boolean fell) {
        boolean watched = mark != null && mark.kind() == PullbackMark.Kind.WATCHED, dismissed = mark != null && mark.kind() == PullbackMark.Kind.DISMISSED;
        watch.setSelected(watched);
        watch.setDisable(!fell);
        watch.setTooltip(PullbackUi.tip(watched ? "Wird seit " + PullbackText.date(mark.markedDay()) + " beobachtet. Ein Klick vergisst es."
                : "Beobachten: In " + PullbackReview.AFTER + " Handelstagen zeigt der Rückblick, was daraus wurde"));
        dismiss.setSelected(dismissed);
        dismiss.setDisable(!fell);
        dismiss.setTooltip(PullbackUi.tip(dismissed ? "Verworfen am " + PullbackText.date(mark.markedDay()) + ". Ein Klick nimmt es zurück."
                : "Verwerfen: verschwindet aus der Liste, bis die Aktie erneut fällt (Entf)"));
    }

    static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
