package demo.ui.fx.research.today;

import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.today.TodayCard;
import com.aresstack.aitrader.application.today.TodayCards;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.TodayTarget;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import com.aresstack.aitrader.application.workspace.PanelKind;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.panel.InstrumentActions;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * The start page as one picture: head, markets and cards, laid out by {@link PageFit} so that all of it fits the window
 * where that is possible. It shows what {@link TodayOverview} says and tells it what the user moves and hides; where a
 * click leads is up to {@link TodayNavigator}.
 */
final class TodayPage extends Region implements CardFrame.Host {
    private static final double SIDE = 12;
    private static final double TOP = 10;
    private static final double BOTTOM = 10;
    private static final double GRIP = 6;
    /** From these heights of a line on its words are larger. */
    private static final double ROOMY = 46;
    private static final double SPACIOUS = 60;
    /** A window smaller than this has not got its size yet. */
    private static final double MEASURED = 200;

    private final TodayOverview overview;
    private final TodayCards cards;
    private final TodayNavigator navigator;
    private final ResearchServices services;
    private final ConnectionController connection;
    private final BooleanSupplier settled;
    private final HeaderView header;
    private final WelcomeView welcome;
    private final Board board = new Board();
    private final ScrollPane scroll = new ScrollPane(board);
    private final Region marker = new Region();
    private final Map<String, CardView> views = new LinkedHashMap<>();
    private MarketsView markets;
    private List<CardView> shown = List.of();
    private TodayOverview.Page page;
    private PageFit.Plan plan;
    private boolean welcomed;

    private double pressedX;
    private double pressedY;
    private CardFrame held;
    /** The card in front of which the held one would land; null for the end. */
    private String before;

    /**
     * @param invitations what the very first start offers; empty on every other one
     * @param settled     whether the setup of a new installation is through; before that nobody has really seen the invitations
     */
    TodayPage(TodayOverview overview, TodayCards cards, TodayNavigator navigator, ResearchServices services, ConnectionController connection,
              List<WelcomeView.Invitation> invitations, BooleanSupplier settled) {
        this.overview = overview;
        this.cards = cards;
        this.navigator = navigator;
        this.services = services;
        this.connection = connection;
        this.settled = settled;
        getStyleClass().add("today");
        header = new HeaderView(connection::connect);
        welcome = invitations.isEmpty() ? null : new WelcomeView(invitations, () -> show(page));
        marker.getStyleClass().add("move-marker");
        marker.setMouseTransparent(true);
        marker.setVisible(false);
        board.getChildren().add(header);
        if (welcome != null) board.getChildren().add(welcome);
        board.getChildren().add(marker);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFocusTraversable(false);
        getChildren().add(scroll);
        setMinSize(0, 0);
    }

    // ── Showing ────────────────────────────────────────────────

    void show(TodayOverview.Page next) {
        page = next;
        if (next.online() && welcome != null) welcome.signedIn();
        if (welcoming() && !welcomed && settled.getAsBoolean()) {
            welcomed = true;
            overview.welcomed();
        }
        header.show(next, connection.state(), connection.messageProperty().get(), welcoming() && welcome.offersSignIn());
        List<CardView> now = new ArrayList<>();
        MarketsView strip = null;
        for (TodayOverview.Shown card : next.cards()) {
            if (card.key().equals(MarketsCard.KEY)) {
                strip = markets == null ? new MarketsView(this, this::moveMarket) : markets;
                strip.show(card, next.online(), next.moment().today());
                continue;
            }
            CardView view = views.computeIfAbsent(card.key(), key -> new CardView(this));
            view.show(card, next.online(), next.moment().today());
            now.add(view);
        }
        if (strip != markets) {
            if (markets != null) board.getChildren().remove(markets);
            if (strip != null) board.getChildren().add(strip);
            markets = strip;
        }
        if (!now.equals(shown)) {
            board.getChildren().removeIf(node -> node instanceof CardView view && !now.contains(view));
            for (CardView view : now) if (view.getParent() != board) board.getChildren().add(view);
            views.values().retainAll(now);
            shown = List.copyOf(now);
            // The keyboard walks through the cards as they stand on the page.
            for (CardView view : now) view.toFront();
            marker.toFront();
        }
        requestLayout();
    }

    TodayOverview.Page page() {
        return page;
    }

    private boolean welcoming() {
        return welcome != null && welcome.any();
    }

    @Override protected void layoutChildren() {
        double width = Math.max(1, getWidth() - 2 * SIDE);
        double height = getHeight() - BOTTOM;
        double top = TOP + header.prefHeight(width - PageFit.SCROLL_BAR) + PageFit.GAP;
        if (welcome != null) welcome.setVisible(welcoming());
        if (welcoming()) top += welcome.prefHeight(width - PageFit.SCROLL_BAR) + PageFit.GAP;
        int tiles = markets == null ? 0 : markets.count();
        // A large window shows more of everything; the cards are asked for it once its size is known.
        int most = PageFit.lines(width, height, top, tiles, shown.size());
        shown.forEach(view -> view.most(most));
        if (getScene() != null && width >= MEASURED && height >= MEASURED) overview.room(most);
        plan = PageFit.plan(width, height, top, tiles, shown.stream().map(CardView::height).toList());
        // Where there is room, the words grow with their lines.
        style("roomy", plan.line() >= ROOMY);
        style("spacious", plan.line() >= SPACIOUS);
        double tall = Math.max(plan.height() + BOTTOM, plan.scrolls() ? 0 : getHeight());
        board.setMinSize(plan.width() + 2 * SIDE, tall);
        board.setPrefSize(plan.width() + 2 * SIDE, tall);
        board.setMaxSize(plan.width() + 2 * SIDE, tall);
        scroll.setVbarPolicy(plan.scrolls() ? ScrollPane.ScrollBarPolicy.ALWAYS : ScrollPane.ScrollBarPolicy.NEVER);
        board.requestLayout();
        scroll.resizeRelocate(0, 0, getWidth(), getHeight());
    }

    private void style(String name, boolean applies) {
        if (applies == getStyleClass().contains(name)) return;
        if (applies) getStyleClass().add(name);
        else getStyleClass().remove(name);
    }

    /** Everything on the page; as high as it has to be, and only then does the page scroll. */
    private final class Board extends Region {
        Board() {
            getStyleClass().add("today-board");
        }

        @Override public javafx.collections.ObservableList<Node> getChildren() {
            return super.getChildren();
        }

        @Override protected void layoutChildren() {
            if (plan == null) return;
            double y = TOP;
            double tall = header.prefHeight(plan.width());
            header.resizeRelocate(SIDE, y, plan.width(), tall);
            y += tall + PageFit.GAP;
            if (welcoming()) welcome.resizeRelocate(SIDE, y, plan.width(), welcome.prefHeight(plan.width()));
            if (markets != null && plan.markets() != null) {
                markets.grid(plan.tileColumns(), plan.tile());
                place(markets, plan.markets());
            }
            for (int i = 0; i < shown.size() && i < plan.cards().size(); i++) {
                shown.get(i).line(plan.line());
                place(shown.get(i), plan.cards().get(i));
            }
        }

        private void place(Region card, PageFit.Box box) {
            card.resizeRelocate(SIDE + box.x(), box.y(), box.width(), box.height());
        }
    }

    // ── Where things lead ──────────────────────────────────────

    @Override public boolean leads(TodayLine line) {
        return navigator.reachable(line.target()).isPresent();
    }

    @Override public void go(TodayLine line) {
        navigator.go(line.target(), line.text() + " " + line.note(), line.text());
    }

    @Override public boolean opens(CardFrame card) {
        TodayTarget target = card.shown() == null ? null : card.shown().target();
        return target != null && navigator.reachable(target).isPresent();
    }

    @Override public void open(CardFrame card) {
        navigator.go(card.shown().target());
    }

    @Override public void menu(TodayLine line, Node owner, double screenX, double screenY) {
        ContextMenu menu = new ContextMenu();
        if (owner instanceof MarketTile) menu.getItems().addAll(marketItems(line));
        TodayTarget target = line.target();
        if (target != null && target.instrument() != null) {
            var security = new InstrumentActions.Target(target.instrument(), target.listing(), null, PanelKind.TODAY, owner);
            List<MenuItem> common = services.find(InstrumentActions.class).map(actions -> actions.items(security)).orElse(List.of());
            if (!common.isEmpty() && !menu.getItems().isEmpty()) menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(common);
        }
        if (!menu.getItems().isEmpty()) menu.show(owner, screenX, screenY);
    }

    // ── The menu of a card ─────────────────────────────────────

    @Override public List<MenuItem> offers(CardFrame card) {
        List<MenuItem> items = new ArrayList<>();
        Optional<TodayCard.Selectable> choice = selectable(card.key());
        if (choice.isPresent()) {
            items.addAll(MarketChoice.items(choice.get()));
            items.add(new SeparatorMenuItem());
        }
        int at = card instanceof CardView view ? shown.indexOf(view) : -1;
        if (at >= 0) {
            MenuItem forward = new MenuItem("Nach vorn");
            forward.setDisable(at == 0);
            forward.setOnAction(event -> overview.move(card.key(), shown.get(at - 1).key()));
            MenuItem back = new MenuItem("Nach hinten");
            back.setDisable(at == shown.size() - 1);
            back.setOnAction(event -> overview.move(card.key(), at + 2 < shown.size() ? shown.get(at + 2).key() : null));
            items.addAll(List.of(forward, back));
        }
        MenuItem hide = new MenuItem("Ausblenden");
        hide.setOnAction(event -> overview.hide(card.key()));
        items.add(hide);
        return items;
    }

    Optional<TodayCard.Selectable> selectable(String key) {
        return cards.all().stream().filter(card -> card.key().equals(key)).filter(TodayCard.Selectable.class::isInstance)
                .map(TodayCard.Selectable.class::cast).findFirst();
    }

    private void moveMarket(String key, String before) {
        selectable(MarketsCard.KEY).ifPresent(card -> MarketChoice.move(card, key, before));
    }

    private List<MenuItem> marketItems(TodayLine line) {
        TodayCard.Selectable card = selectable(MarketsCard.KEY).orElse(null);
        if (card == null) return List.of();
        List<String> keys = MarketChoice.shown(card);
        int at = keys.indexOf(line.key());
        MenuItem left = new MenuItem("Nach links");
        left.setDisable(at <= 0);
        left.setOnAction(event -> MarketChoice.move(card, line.key(), keys.get(at - 1)));
        MenuItem right = new MenuItem("Nach rechts");
        right.setDisable(at < 0 || at == keys.size() - 1);
        right.setOnAction(event -> MarketChoice.move(card, line.key(), at + 2 < keys.size() ? keys.get(at + 2) : null));
        MenuItem hide = new MenuItem("Ausblenden");
        hide.setDisable(keys.size() <= 1);
        hide.setOnAction(event -> {
            keys.remove(line.key());
            card.choose(keys);
        });
        return List.of(left, right, hide);
    }

    // ── Moving a card ──────────────────────────────────────────

    @Override public void held(CardFrame card, MouseEvent event) {
        // The markets stay at the top; the other cards change places with each other.
        if (!(card instanceof CardView view) || shown.size() < 2) return;
        if (event.getEventType() == MouseEvent.MOUSE_PRESSED) {
            pressedX = event.getSceneX();
            pressedY = event.getSceneY();
            held = null;
        } else if (event.getEventType() == MouseEvent.MOUSE_DRAGGED && event.isPrimaryButtonDown()) {
            if (held == null && Math.hypot(event.getSceneX() - pressedX, event.getSceneY() - pressedY) < GRIP) return;
            held = card;
            view.moving(true);
            aim(board.sceneToLocal(event.getSceneX(), event.getSceneY()));
        } else if (event.getEventType() == MouseEvent.MOUSE_RELEASED && held != null) {
            held = null;
            view.moving(false);
            marker.setVisible(false);
            overview.move(card.key(), before);
        }
    }

    /** Finds the gap the pointer is closest to in the row it is in, and shows it. */
    private void aim(Point2D at) {
        int row = 0;
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).getLayoutY() <= at.getY()) row = i;
        double y = shown.get(row).getLayoutY();
        CardView last = null;
        CardView next = null;
        for (CardView view : shown) {
            if (view.getLayoutY() != y) continue;
            if (next == null && at.getX() < view.getLayoutX() + view.getWidth() / 2) next = view;
            last = view;
        }
        int end = last == null ? -1 : shown.indexOf(last) + 1;
        before = next != null ? next.key() : end >= 0 && end < shown.size() ? shown.get(end).key() : null;
        Region beside = next != null ? next : last;
        if (beside == null) return;
        double x = next != null ? next.getLayoutX() - PageFit.GAP / 2 : last.getLayoutX() + last.getWidth() + PageFit.GAP / 2;
        marker.resizeRelocate(x - 1.5, y, 3, beside.getHeight());
        marker.setVisible(true);
    }

    // ── For the advisors ───────────────────────────────────────

    HeaderView header() {
        return header;
    }

    /** Every card on the page, the markets first. */
    List<CardFrame> frames() {
        List<CardFrame> all = new ArrayList<>();
        if (markets != null) all.add(markets);
        all.addAll(shown);
        return all;
    }

    /** The place that shows this line of this card. */
    Optional<Lead> place(CardFrame card, String line) {
        return card instanceof CardView view ? view.place(line) : card instanceof MarketsView strip ? strip.place(line) : Optional.empty();
    }

    /** Scrolls so far that all of it can be seen. */
    void reveal(Node node) {
        Bounds in = board.sceneToLocal(node.localToScene(node.getLayoutBounds()));
        double room = board.getHeight() - scroll.getViewportBounds().getHeight();
        if (in == null || room <= 0) return;
        double top = scroll.getVvalue() * room;
        double end = top + scroll.getViewportBounds().getHeight();
        if (in.getMinY() < top + TOP) scroll.setVvalue(Math.max(0, in.getMinY() - TOP) / room);
        else if (in.getMaxY() > end - BOTTOM) scroll.setVvalue(Math.min(1, (in.getMaxY() + BOTTOM - scroll.getViewportBounds().getHeight()) / room));
    }
}
