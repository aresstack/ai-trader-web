package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.watchlist.NextDate;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.WatchNews;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import demo.ui.fx.InstrumentText;
import demo.ui.fx.research.product.ProductView;
import demo.ui.fx.setup.report.Confidential;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.Sparkline;
import demo.ui.fx.ui.TooltipDelay;
import demo.ui.fx.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The card that opens beside a row when the mouse rests on it: everything known about the value on one look, nothing to
 * click. It leaves by itself with the mouse.
 */
final class WatchPreview {
    private static final double WIDTH = 330, GAP = 6, EDGE = 8;
    /** The mouse crosses many rows on its way; only one it rests on is meant. */
    private static final double REST = 450, NEXT = 140;
    /** So long after the last card the next one opens faster: the user is reading. */
    private static final long READING = 700;
    /** A mouse that has not moved for so long did not go to the row by itself. */
    private static final long SLID = 150;
    /** Up to this width the card stands beside the window, in a wider one beside the mouse. */
    private static final double BESIDE = 700;
    private static final int HINTS = 3;
    /** Of a long note the card shows the beginning; all of it stands on the slip. */
    private static final int NOTE = 240;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private final Node window;
    private final WatchDesk desk;
    private final WatchModel model;
    private final Function<WatchlistEntry, List<String>> memberships;
    private final Popup popup = new Popup();
    private final VBox card = new VBox();
    /** How much time and movement a warrant still needs; no line at all for a share. */
    private final ProductView product;
    private final PauseTransition opening = new PauseTransition();
    private WatchRow row;
    private Node at;
    private double mouseX;
    private long moved;
    private long left;

    /** @param memberships the indices a value belongs to, for the last line of the card */
    WatchPreview(Node window, WatchDesk desk, WatchModel model, Function<WatchlistEntry, List<String>> memberships) {
        this.window = window;
        this.desk = desk;
        this.model = model;
        this.memberships = memberships;
        card.getStyleClass().addAll("term-card", "watch-preview");
        card.setPrefWidth(WIDTH);
        card.setMaxWidth(WIDTH);
        card.setMouseTransparent(true);
        product = desk.product();
        // It comes a moment after the card, which grows with it and must not reach over the edge of the screen.
        card.heightProperty().addListener((observable, before, height) -> {
            if (popup.isShowing()) popup.setY(Math.max(EDGE, Math.min(popup.getY(), screen(popup.getX(), popup.getY()).getMaxY() - height.doubleValue() - EDGE)));
        });
        popup.getContent().add(card);
        // It must not swallow the click on the row it belongs to.
        popup.setAutoHide(false);
        // Escape belongs to the search field; as any other key it closes the card on its way there.
        popup.setHideOnEscape(false);
        opening.setOnFinished(event -> open());
        window.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            mouseX = event.getScreenX();
            moved = System.currentTimeMillis();
            if (row != null && !popup.isShowing() && opening.getStatus() != Animation.Status.RUNNING) wait(REST);
        });
        // Whoever presses, scrolls or types works with the list and does not read about one value.
        window.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> hide());
        window.addEventFilter(ScrollEvent.SCROLL, event -> hide());
        window.addEventFilter(KeyEvent.KEY_PRESSED, event -> hide());
    }

    /** The mouse has reached a row, or has left with null. */
    void rest(WatchRow next, Node cell) {
        if (next == null || next.isHead()) {
            hide();
            return;
        }
        if (popup.isShowing()) hide();
        row = next;
        at = cell;
        // A row that slides under a mouse nobody moves, e.g. while the user types a search, is not looked at.
        if (System.currentTimeMillis() - moved > SLID) opening.stop();
        else wait(System.currentTimeMillis() - left < READING ? NEXT : REST);
    }

    private void wait(double shortest) {
        opening.setDuration(Duration.millis(shortest == NEXT ? NEXT : Math.max(shortest, TooltipDelay.get().millis())));
        opening.playFromStart();
    }

    void hide() {
        opening.stop();
        if (popup.isShowing()) left = System.currentTimeMillis();
        popup.hide();
        product.show(null);
        row = null;
        at = null;
    }

    /** Something about the values has changed: an open card shows it, one whose row is gone closes. */
    void refresh() {
        if (!popup.isShowing()) return;
        if (row == null || model.row(row.listingId()) != row || at.getScene() == null) hide();
        else fill(row);
    }

    boolean showing() {
        return popup.isShowing();
    }

    /** The card as it stands there; for tests and pictures. */
    Region card() {
        return card;
    }

    private void open() {
        if (row == null || at == null || at.getScene() == null || at.getScene().getWindow() == null || !at.getScene().getWindow().isFocused()) return;
        Bounds place = at.localToScreen(at.getLayoutBounds());
        Bounds frame = window.localToScreen(window.getLayoutBounds());
        if (place == null || frame == null) return;
        fill(row);
        desk.wishGerman(row.entry());
        popup.show(at, frame.getMaxX() + GAP, place.getMinY());
        // Only now does the card know its size.
        Rectangle2D screen = screen(place.getMinX(), place.getMinY());
        double width = popup.getWidth(), height = popup.getHeight();
        double x;
        if (frame.getWidth() <= BESIDE) {
            x = frame.getMaxX() + GAP;
            if (x + width > screen.getMaxX() - EDGE) x = frame.getMinX() - GAP - width;
        } else {
            x = mouseX + 28;
            if (x + width > screen.getMaxX() - EDGE) x = mouseX - 28 - width;
        }
        popup.setX(Math.max(screen.getMinX() + EDGE, Math.min(x, screen.getMaxX() - width - EDGE)));
        popup.setY(Math.max(screen.getMinY() + EDGE, Math.min(place.getMinY() - 4, screen.getMaxY() - height - EDGE)));
    }

    private static Rectangle2D screen(double x, double y) {
        return Screen.getScreensForRectangle(x, y, 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    }

    // ── What the card says ─────────────────────────────────────

    /** Everything known about the value of a row; also the way tests and the documents see the card. */
    void fill(WatchRow shown) {
        Watched value = shown.value();
        WatchlistEntry entry = value.entry();
        card.getChildren().setAll(head(value), product);
        product.show(ProductLinks.instrument(new InstrumentRef(entry.listing().instrumentId(), entry.wkn(), entry.isin(), entry.instrumentName())));
        List<WatchHint> hints = value.hints().subList(0, Math.min(HINTS, value.hints().size()));
        if (!hints.isEmpty()) {
            VBox reasons = new VBox(3);
            reasons.getStyleClass().add("reasons");
            hints.forEach(hint -> reasons.getChildren().add(reason(hint)));
            card.getChildren().add(reasons);
        }
        HBox courses = courses(value);
        if (!courses.getChildren().isEmpty()) card.getChildren().add(courses);

        GridPane facts = new GridPane();
        facts.getStyleClass().add("facts");
        facts.setHgap(10);
        facts.setVgap(3);
        ColumnConstraints names = new ColumnConstraints();
        names.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        facts.getColumnConstraints().setAll(names, values);
        own(facts, value);
        String currency = entry.listing().currency();
        MarketDataSnapshot price = value.price();
        if (price != null && price.low().isPresent() && price.high().isPresent() && value.last().isPresent()) {
            fact(facts, value.today() ? "Heute" : "Handelstag", range(price.low().get(), value.last().get(), price.high().get(), currency));
        }
        PriceRange year = value.year().orElse(null);
        if (year != null && value.last().isPresent()) fact(facts, "52 Wochen", range(year.low(), value.last().get(), year.high(), currency));
        dates(facts, value, hints);
        headline(facts, value, hints);
        since(facts, value);
        List<String> indices = memberships.apply(entry);
        if (!indices.isEmpty()) fact(facts, "Mitglied in", words(String.join(", ", indices)));
        if (!facts.getChildren().isEmpty()) card.getChildren().add(facts);
    }

    private static Node head(Watched value) {
        WatchlistEntry entry = value.entry();
        Label name = new Label(entry.instrumentName());
        name.getStyleClass().add("term-name");
        name.setWrapText(true);
        List<String> parts = new ArrayList<>();
        if (!entry.wkn().isEmpty()) parts.add("WKN " + entry.wkn());
        parts.add(entry.listing().venue());
        Label place = new Label(String.join(" · ", parts));
        place.getStyleClass().add("quiet");
        place.setWrapText(true);
        VBox left = new VBox(1, name, place);
        HBox.setHgrow(left, Priority.ALWAYS);

        BigDecimal last = value.last().orElse(null);
        Label price = new Label(last == null ? "–" : BriefingText.price(last, entry.listing().currency()));
        price.getStyleClass().add("watch-price");
        price.setMinWidth(Region.USE_PREF_SIZE);
        VBox right = new VBox(1, price);
        right.setAlignment(Pos.TOP_RIGHT);
        right.setMinWidth(Region.USE_PREF_SIZE);
        BigDecimal percent = value.change().orElse(null);
        if (percent != null) {
            Label change = new Label(QuoteFormat.format(QuoteColumn.CHANGE_PERCENT, percent, ZoneId.systemDefault()) + " %");
            int direction = QuoteFormat.direction(percent);
            if (direction != 0) change.getStyleClass().add(direction > 0 ? "price-up" : "price-down");
            right.getChildren().add(change);
        }
        Label time = new Label(time(value));
        time.getStyleClass().add("quiet");
        time.setMinWidth(Region.USE_PREF_SIZE);
        if (!time.getText().isEmpty()) right.getChildren().add(time);
        HBox head = new HBox(12, left, right);
        head.setAlignment(Pos.TOP_LEFT);
        return head;
    }

    /** When the price is from: the time of today, the day before that. */
    private static String time(Watched value) {
        MarketDataSnapshot price = value.price();
        if (price == null) return "";
        if (value.remembered() || !value.today()) return "Schluss " + BriefingText.session(value.session(), value.now().toLocalDate());
        String time = QuoteColumn.TIME.value(value) instanceof Instant at ? CLOCK.format(at.atZone(ZoneId.systemDefault())) + " Uhr" : "";
        String age = InstrumentText.priceAge(price.quality());
        return time.isEmpty() || age.isEmpty() ? time + age : time + ", " + age;
    }

    private static Node reason(WatchHint hint) {
        Label detail = new Label(Ui.unitsKept(hint.detail()));
        detail.setWrapText(true);
        detail.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(detail, Priority.ALWAYS);
        Node symbol = HintLook.symbol(hint);
        HBox line = new HBox(6, symbol, detail);
        line.getStyleClass().add("reason");
        line.pseudoClassStateChanged(HintLook.URGENT, hint.attention());
        line.setAlignment(Pos.TOP_LEFT);
        return line;
    }

    private HBox courses(Watched value) {
        HBox both = new HBox(10);
        both.getStyleClass().add("courses");
        WatchRow.Course day = model.day(value);
        if (day != null && day.prices().size() > 1) both.getChildren().add(course(value.today() ? "Heute" : BriefingText.session(value.session(), value.now().toLocalDate()), day));
        WatchRow.Course weeks = WatchModel.weeks(value);
        if (weeks != null && weeks.prices().size() > 1) both.getChildren().add(course("Vier Wochen", weeks));
        return both;
    }

    private static Node course(String name, WatchRow.Course course) {
        Sparkline line = new Sparkline();
        line.setPrefHeight(54);
        line.setMinHeight(54);
        line.show(course.places(), course.prices(), course.reference());
        Label caption = new Label(capital(name));
        caption.getStyleClass().add("quiet");
        VBox box = new VBox(1, caption, line);
        box.setPrefWidth(150);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static Node range(BigDecimal low, BigDecimal value, BigDecimal high, String currency) {
        RangeBar bar = new RangeBar();
        bar.set(low.doubleValue(), value.doubleValue(), high.doubleValue());
        HBox.setHgrow(bar, Priority.ALWAYS);
        Label from = new Label(BriefingText.price(low, ""));
        Label to = new Label(BriefingText.price(high, currency));
        from.setMinWidth(Region.USE_PREF_SIZE);
        to.setMinWidth(Region.USE_PREF_SIZE);
        HBox line = new HBox(6, from, bar, to);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    /** What the user has written down himself. */
    private static void own(GridPane facts, Watched value) {
        String note = value.own().note();
        if (!note.isEmpty()) {
            Label words = words(note.length() <= NOTE ? note : note.substring(0, note.lastIndexOf(' ', NOTE) > 0 ? note.lastIndexOf(' ', NOTE) : NOTE) + " …");
            Confidential.mark(words);
            fact(facts, "Notiz", words);
        }
        value.wish().ifPresent(wish -> {
            Label words = words(Ui.unitsKept(WatchCells.wishText(wish)));
            Confidential.mark(words);
            fact(facts, "Wunschkurs", words);
        });
    }

    /** The next dates as far as no hint above has said them already. */
    private void dates(GridPane facts, Watched value, List<WatchHint> said) {
        if (desk.dates().isEmpty()) return;
        List<NextDate> dates = desk.dates().get().upcoming(value.entry(), value.now());
        if (dates.isEmpty()) return;
        boolean told = said.stream().anyMatch(hint -> hint.symbol() == WatchHint.Symbol.DATE);
        List<String> texts = dates.stream().skip(told ? 1 : 0).limit(2).map(NextDate::detail).toList();
        if (!texts.isEmpty()) fact(facts, "Termin", words(String.join("\n", texts)));
    }

    private void headline(GridPane facts, Watched value, List<WatchHint> said) {
        WatchNews news = desk.news().orElse(null);
        NewsRanking.Ranked latest = news == null ? null : news.latest(value.entry()).orElse(null);
        if (latest == null) return;
        String headline = news.words(latest);
        if (said.stream().noneMatch(hint -> hint.detail().contains(headline))) {
            fact(facts, "Meldung", words(capital(WatchNews.ago(latest.time(), value.now())) + ": " + headline));
        }
    }

    private static void since(GridPane facts, Watched value) {
        BigDecimal change = value.sinceAdded();
        LocalDate start = value.entry().since().orElse(null);
        // On its first day there is nothing to tell yet.
        if (change == null || start == null || !start.isBefore(value.now().toLocalDate())) return;
        String day = BriefingText.day(start, value.now().toLocalDate());
        Label figure = new Label(BriefingText.signed(change.doubleValue()));
        int direction = change.signum();
        if (direction != 0) figure.getStyleClass().add(direction > 0 ? "price-up" : "price-down");
        fact(facts, "Seit " + day, figure);
    }

    private static Label words(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private static void fact(GridPane facts, String name, Node value) {
        Label label = new Label(name);
        label.getStyleClass().add("quiet");
        label.setMinWidth(Region.USE_PREF_SIZE);
        GridPane.setHalignment(label, HPos.LEFT);
        GridPane.setValignment(label, javafx.geometry.VPos.TOP);
        facts.addRow(facts.getRowCount(), label, value);
    }
}
