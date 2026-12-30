package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.watchlist.StarButton;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

/**
 * The product chosen in the list in words: what it costs, what comes out when the share goes where the user expects it
 * and what when it does not, what speaks against it, and what can be done with it. In a low window one line of it stays.
 */
final class ProductPane extends VBox {
    private static final int MOST_DOUBTS = 3;

    private final HandOver hand;
    private final Label name = new Label(), number = new Label(), brief = new Label(), story = new Label();
    private final VBox doubts = new VBox(1);
    private final Button buy = new Button("Kaufen"), practise = new Button("Üben");
    private final IconButton alarm = new IconButton(Icons.BELL, "Alarm"), chart = new IconButton(Icons.CANDLES, "Chart öffnen"),
            page = new IconButton(Icons.GLOBE, "Seite des Produkts bei comdirect"),
            more = new IconButton(Icons.AREA_CHART, "Auszahlungsbild und Kennzahlen");
    private final StarButton watch;
    private final FitRow head = new FitRow(8);
    private final HBox actions = new HBox(2);
    private ProductRow row;
    private Instrument underlying;
    private boolean low;

    /** @param opened the payoff picture and the key figures are wanted; they open beside the button */
    ProductPane(HandOver hand, java.util.function.Consumer<Node> opened) {
        super(3);
        this.hand = hand;
        watch = hand.star(() -> row == null || row.product() == null ? null : InstrumentTransfer.of(hand.instrument(row.product(), underlying)));
        setId("finder-chosen");
        getStyleClass().add("chosen-product");
        name.getStyleClass().add("heading");
        name.setMinWidth(0);
        number.getStyleClass().add("caption");
        number.setMinWidth(0);
        brief.getStyleClass().add("muted");
        Confidential.stake(brief, story);
        brief.setMinWidth(0);
        story.setWrapText(true);
        story.setMinHeight(Region.USE_PREF_SIZE);
        story.setId("finder-story");
        buy.setId("finder-buy");
        practise.setId("finder-practise");
        for (Button button : List.of(buy, practise)) {
            button.setFocusTraversable(false);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setMinHeight(Ui.CONTROL_HEIGHT);
            button.setPrefHeight(Ui.CONTROL_HEIGHT);
            button.setMaxHeight(Ui.CONTROL_HEIGHT);
        }
        practise.setTooltip(new Tooltip("Füllt die Ordermaske im Übungskonto aus. Gesendet wird erst, wenn du es dort sagst."));
        AdvisorMay.press(practise);
        buy.setTooltip(new Tooltip("Füllt die Ordermaske für das gewählte Depot aus. Gesendet wird nichts."));
        alarm.setId("finder-alarm");
        watch.setId("finder-watch");
        chart.setId("finder-open-chart");
        page.setId("finder-page");
        buy.setOnAction(event -> hand.order(row.product(), underlying));
        practise.setOnAction(event -> hand.practise(row.product(), underlying));
        alarm.setOnAction(event -> hand.alarm(row.product(), underlying, alarm));
        chart.setOnAction(event -> hand.chart(row.product(), underlying));
        page.setOnAction(event -> hand.page(row.product()));
        more.setId("finder-more");
        more.setOnAction(event -> opened.accept(more));
        AdvisorMay.press(more);
        offerMore(false);
        // The menu of the list offers these as well: in a narrow window they leave, the page first.
        Node toPage = head.givesWay(page, 2), toChart = head.givesWay(chart, 2), toWatch = head.givesWay(watch, 2), toAlarm = head.givesWay(alarm, 2);
        actions.getChildren().setAll(practise, buy, toAlarm, toWatch, toChart, toPage);
        actions.setAlignment(Pos.CENTER_RIGHT);
        actions.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(brief, Priority.ALWAYS);
        brief.setMaxWidth(Double.MAX_VALUE);
        HBox tools = new HBox(2, more, actions);
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.setMinWidth(Region.USE_PREF_SIZE);
        head.getChildren().addAll(name, number, brief, tools);
        head.setAlignment(Pos.CENTER_LEFT);
        head.shrinks(brief);
        head.shrinks(number);
        head.shrinksLast(name);
        doubts.getStyleClass().add("doubts");
        getChildren().addAll(head, story, doubts);
        clear();
    }

    /** Whether picture and figures are offered behind a button, because the window has no room for all of it. */
    void offerMore(boolean offered) {
        more.setVisible(offered);
        more.setManaged(offered);
    }

    Node moreButton() {
        return more;
    }

    /** In a low window only the first line is there. */
    void low(boolean value) {
        if (low == value) return;
        low = value;
        arrange();
    }

    void clear() {
        row = null;
        setVisible(false);
        setManaged(false);
    }

    /** @param words what the answers mean; null while the search does not know what it calculates with */
    void show(ProductRow next, Instrument share, AnswerText words) {
        row = next;
        underlying = share;
        setVisible(true);
        setManaged(true);
        FittingProduct product = next.product();
        boolean there = product != null && words != null;
        name.setText(product == null ? next.family().plural() : next.family() == ProductFamily.SHARE ? share.name() : product.product().label());
        name.setTooltip(new Tooltip(next.family().explanation()));
        number.setText(!next.buyable() ? "" : String.join(" · ", List.of(product.product().wkn(), product.answer().terms().issuer()).stream().filter(text -> !text.isBlank()).toList()));
        brief.setText(there ? AnswerText.bought(product.answer()) : next.missing());
        brief.setTooltip(there ? tip(words.story(product)) : null);
        story.setText(there ? words.story(product) + " " + words.costs(product.answer()) : next.missing().isEmpty() ? next.family().explanation() : next.missing() + " " + next.family().explanation());
        doubts.getChildren().clear();
        if (there) words.doubts(product).stream().limit(MOST_DOUBTS).forEach(doubt -> doubts.getChildren().add(doubt(doubt)));
        actions.setVisible(product != null);
        actions.setManaged(product != null);
        if (product != null) offer(product);
        arrange();
    }

    /** What cannot be done right now is greyed out and says why. */
    private void offer(FittingProduct product) {
        boolean online = hand.online();
        for (Button button : List.of(buy, practise, chart)) button.setDisable(!online);
        watch.refresh();
        if (!online) watch.setDisable(true);
        alarm.setDisable(!online || !hand.alarms());
        practise.setVisible(hand.practice());
        practise.setManaged(hand.practice());
        page.setDisable(product.page().isBlank());
        actions.setAccessibleText(online ? "" : HandOver.OFFLINE);
        Tooltip.uninstall(actions, OFFLINE);
        if (!online) Tooltip.install(actions, OFFLINE);
    }

    private static final Tooltip OFFLINE = new Tooltip(HandOver.OFFLINE);

    private static Node doubt(String text) {
        Label label = new Label(text, Icons.of(Icons.ALERT, 11));
        label.setGraphicTextGap(5);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private void arrange() {
        boolean tall = !low;
        story.setVisible(tall);
        story.setManaged(tall);
        doubts.setVisible(tall && !doubts.getChildren().isEmpty());
        doubts.setManaged(doubts.isVisible());
        // Invisible it still keeps the actions at the right edge.
        brief.setVisible(low);
        getStyleClass().remove("low");
        if (low) getStyleClass().add("low");
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(420);
        return tip;
    }

    ProductRow row() {
        return row;
    }

    void close() {
        watch.close();
    }
}
