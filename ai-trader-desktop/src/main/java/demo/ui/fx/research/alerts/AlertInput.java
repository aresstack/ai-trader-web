package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.analysis.alerts.AverageCondition;
import com.aresstack.aitrader.analysis.alerts.DrawingCondition;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertLists;
import com.aresstack.aitrader.application.alerts.AlertOutlook;
import com.aresstack.aitrader.application.alerts.AlertPreset;
import com.aresstack.aitrader.application.alerts.AlertPreview;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.OtherSide;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.search.InstrumentFinder;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChangeBadge;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.SearchableChoice;
import demo.ui.fx.ui.TextWidths;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.ComboBoxListViewSkin;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The strip an alarm is set or changed with, right where the user is: whom it is about, what to wait for, and prices
 * worth waiting for, so that usually nothing has to be typed. It knows no kind of alarm by itself; what it asks for
 * comes from {@link AlertKind#fields()}.
 */
final class AlertInput extends VBox {
    static final double WIDTH = 452;
    private static final int HISTORY_DAYS = 150;
    /** So long the strip waits for the candles before it proposes a price without them. */
    private static final int PATIENCE = 700;
    private static final int OTHERS = 4;
    /** A drop-down with more entries than this gets a search. */
    private static final int LONG = 15;
    /** More lists than this get a menu of their own, or they would bury what else can be chosen there. */
    private static final int LISTS = 4;
    /** So many securities of a list are named in a tooltip. */
    private static final int NAMED = 15;
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private static final String WHOM = "Für welchen Wert der Alarm gilt";
    /** The setting that says from which side the price has to come. */
    private static final String SIDE = "side";
    /**
     * What asks the same from either side of a line, so that the side may follow the price. A new high is another wish than
     * a new low, and a number of percent belongs to the loss or the gain it was meant for.
     */
    private static final Set<String> EITHER_SIDE = Set.of(PriceCondition.KIND, AverageCondition.KIND, DrawingCondition.KIND);

    /** Until when an alarm counts. */
    private enum End { NEVER, TODAY, WEEK, MONTH, EXPIRY, DAY }

    /** One setting of the chosen kind and the control it is entered in. */
    private record Input(AlertField field, Region control, Supplier<String> value, Consumer<String> show) {
        boolean typed() {
            return control instanceof TextField;
        }
    }

    private final AlertDesk desk;
    private final AlertSupplies supplies;
    private final DesktopContext context;
    private final Clock clock;
    private final AlertLines lines;
    private final AlertOutlook outlook;
    private Runnable close = () -> { };
    private final List<Subscription> subscriptions = new ArrayList<>();

    private final MenuButton subject = new MenuButton();
    private final Label price = new Label();
    private final Label change = new Label();
    private final ChangeBadge badge = new ChangeBadge(change);
    private final TextField search = new TextField();
    private final InstrumentFinder finder;
    private final MenuButton kinds = new MenuButton();
    private final FlowPane settings = new FlowPane(Ui.GAP, Ui.GAP);
    private final VBox words = new VBox(Ui.GAP);
    private final VBox offers = new VBox(4);
    private final ChoiceMenu<Boolean> times = new ChoiceMenu<>("Einmal melden oder jedes Mal");
    private final ChoiceMenu<End> end = new ChoiceMenu<>("Wie lange der Alarm gilt");
    private final DatePicker day = new DatePicker();
    private final TextField note = new TextField();
    private final Label hint = new Label();
    private final Button set = new Button("Setzen");
    private final VBox others = new VBox(1);

    private Instrument instrument;
    private Listing listing;
    /** The alarm is for every security of this list, each for itself; then no single one is chosen. Else null. */
    private AlertLists.Listed list;
    /** For so many of them the chosen kind is possible. */
    private long able;
    private Alert changing;
    private AlertKind kind;
    private List<AlertField> fields = List.of();
    private List<Input> inputs = List.of();
    /** What was entered for a kind, so that looking at another one loses nothing. */
    private final Map<String, Map<String, String>> entered = new HashMap<>();
    private Spot spot;
    private List<AlertPreset> presets = List.of();
    private List<Candle> days = List.of();
    private Subscription quotes = () -> { };
    /** What a price means for the share behind a warrant, or for the user's own warrant on a share. */
    private final OtherSide other;
    private long version;
    private boolean closed;
    private boolean filling;
    /** The kinds for which the user has said from which side the price has to come; it no longer follows from the price. */
    private final Set<String> sideChosen = new HashSet<>();
    private boolean timesChosen;
    /** The price was typed, picked or clicked, so no proposal takes its place any more. */
    private boolean priced;

    /** @param lines shows in the charts where the alarm would lie */
    AlertInput(AlertDesk desk, AlertSupplies supplies, DesktopContext context, AlertLines lines, Clock clock) {
        super(9);
        this.desk = desk;
        this.supplies = supplies;
        this.context = context;
        this.lines = lines;
        this.clock = clock;
        this.outlook = desk.outlook(() -> Platform.runLater(this::refresh));
        this.other = OtherSide.of(context.research(), () -> Platform.runLater(this::refresh));
        getStyleClass().add("alert-input");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        finder = new InstrumentFinder(search, context.overview(), context.worker(), this::placeHits, (found, shift, alt) -> {
            subject(found, null);
            focus();
        });
        finder.setOnCancelled(() -> searching(false));
        getChildren().addAll(head(), settings, words, offers, extras(), foot(), others);
        settings.setPrefWrapLength(WIDTH - 24);
        settings.setRowValignment(javafx.geometry.VPos.CENTER);
        kinds.getStyleClass().add("choice-menu");
        kinds.setId("alert-kind");
        kinds.setFocusTraversable(false);
        kinds.setMinWidth(Region.USE_PREF_SIZE);
        kinds.setTooltip(new Tooltip("Worauf der Alarm wartet"));
        kinds.setOnShowing(event -> fillKinds());
        subscriptions.add(desk.onChange(() -> Platform.runLater(this::showOthers)));
        subscriptions.add(supplies.links().onChange(link -> Platform.runLater(() -> {
            if (instrument != null && link.instrument().id().equals(instrument.id())) fillSubject();
        })));
        kind(desk.kinds().all().getFirst());
    }

    // ── Opening ────────────────────────────────────────────────

    /** Called when the alarm is set or the strip is no longer wanted. */
    void onClose(Runnable handler) {
        close = handler;
    }

    /**
     * For a new alarm.
     *
     * @param about security, or null when the user is to choose one
     * @param at    a price the user has pointed at, or null
     */
    void create(Instrument about, Listing venue, BigDecimal at) {
        if (at != null) {
            input("price").ifPresent(field -> field.show.accept(AlertText.price(at)));
            priced = true;
        }
        subject(about, venue);
        refresh();
    }

    /** For a new alarm of a certain kind, with what is known about it already. */
    void create(Instrument about, Listing venue, String wanted, Map<String, String> known) {
        entered.put(wanted, new HashMap<>(known));
        desk.kinds().find(wanted).ifPresent(this::kind);
        subject(about, venue);
        refresh();
    }

    /** For a new alarm on every security of a list. */
    void create(AlertLists.Listed whole) {
        list(whole);
    }

    /** For another setting of an alarm that is there; one security of a list has no setting of its own. */
    void change(Alert wanted) {
        Alert alert = desk.find(wanted.partOf()).orElse(wanted);
        AlertCondition waits = alert.condition() instanceof ListCondition each ? each.each() : alert.condition();
        changing = alert;
        set.setText("Ändern");
        AlertKind known = desk.kinds().find(waits.kind()).orElse(null);
        if (known != null) {
            priced = true;
            sideChosen.add(known.id());
            timesChosen = true;
            entered.put(known.id(), new HashMap<>(waits.settings()));
            kind(known);
        }
        times.setWanted(alert.repeating());
        if (alert.until() != null) {
            end.setWanted(End.DAY);
            day.setValue(alert.until().minusNanos(1).atZone(clock.getZone()).toLocalDate());
            showDay();
        }
        note.setText(alert.note());
        if (alert.condition() instanceof ListCondition each) {
            list(desk.lists().find(each.list()).orElseGet(() -> new AlertLists.Listed(each.list(), each.name(), List.of(), security -> true, "Liste gibt es nicht mehr")));
        } else {
            subject(alert.instrument(), alert.listing());
        }
        refresh();
    }

    /** To where the user will type, with what stands there ready to be replaced. */
    void focus() {
        if (search.isVisible()) {
            search.requestFocus();
            return;
        }
        for (Input input : inputs) {
            if (!(input.control instanceof TextField field)) continue;
            field.requestFocus();
            field.selectAll();
            return;
        }
        set.requestFocus();
    }

    /** The strip has gone: nothing of it stays. */
    void closed() {
        closed = true;
        version++;
        finder.hide();
        subscriptions.forEach(Subscription::close);
        end(quotes);
        other.close();
        lines.preview(null, null, null);
    }

    private void end(Subscription subscription) {
        context.worker().execute(subscription::close);
    }

    // ── Whom it is about ───────────────────────────────────────

    private Node head() {
        subject.getStyleClass().add("alert-subject");
        subject.setId("alert-subject");
        subject.setFocusTraversable(false);
        Tooltip whom = new Tooltip(WHOM);
        whom.setWrapText(true);
        whom.setMaxWidth(WIDTH);
        subject.setTooltip(whom);
        subject.setOnShowing(event -> fillSubject());
        subject.setMaxWidth(WIDTH - 170);
        price.getStyleClass().add("alert-price");
        price.setMinWidth(Region.USE_PREF_SIZE);
        badge.setVisible(false);
        badge.setManaged(false);
        search.setId("alert-search");
        search.setPromptText("Name, WKN oder ISIN");
        HBox.setHgrow(search, Priority.ALWAYS);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        IconButton away = new IconButton(Icons.CLOSE, "Schließen", "Esc");
        away.setOnAction(event -> close.run());
        HBox head = new HBox(8, subject, search, gap, price, badge, away);
        gap.managedProperty().bind(search.visibleProperty().not());
        head.setAlignment(Pos.CENTER_LEFT);
        searching(false);
        return head;
    }

    private void searching(boolean on) {
        search.setVisible(on);
        search.setManaged(on);
        subject.setVisible(!on);
        subject.setManaged(!on);
        if (on) Platform.runLater(search::requestFocus);
    }

    private void placeHits(javafx.stage.Popup popup, Region content) {
        Bounds place = search.localToScreen(search.getBoundsInLocal());
        if (place == null) return;
        content.setPrefWidth(Math.max(320, place.getWidth()));
        popup.show(search, place.getMinX(), place.getMaxY() + 4);
    }

    private void subject(Instrument about, Listing venue) {
        subject(about, venue, null);
    }

    /** What makes sense for one security only, such as a price, gives way to what makes sense for each. */
    private void list(AlertLists.Listed whole) {
        if (!kind.takesList()) desk.kinds().find(ChangeCondition.KIND).ifPresent(this::kind);
        subject(null, null, whole);
        refresh();
    }

    /** @param whole every security of this list instead of a single one, or null */
    private void subject(Instrument about, Listing venue, AlertLists.Listed whole) {
        long now = ++version;
        end(quotes);
        quotes = () -> { };
        instrument = about;
        listing = venue;
        list = whole;
        spot = null;
        days = List.of();
        presets = List.of();
        price.setText("");
        badge.setVisible(false);
        badge.setManaged(false);
        finder.hide();
        searching(about == null && whole == null && kind.needsInstrument());
        fillSubject();
        refill();
        reach();
        showTimes();
        showOffers();
        showOthers();
        fillEnds();
        other.show(about);
        if (about == null) return;
        context.worker().execute(() -> load(about, venue, now));
    }

    /** The venue, its price from now on, and the candles the presets are read from. Runs on the worker. */
    private void load(Instrument about, Listing venue, long now) {
        supplies.links().focus(about);
        Listing found = venue;
        try {
            if (found == null) {
                ListingPreference preference = context.listingPreference() == null ? ListingPreference.first() : context.listingPreference();
                found = preference.choose(about, context.overview().listings(about)).orElse(null);
            }
        } catch (RuntimeException unavailable) {
            // The desk looks for the venue itself, again and again; here only the price is missing.
        }
        if (found == null) return;
        Listing chosen = found;
        Platform.runLater(() -> {
            if (now != version || closed) return;
            listing = chosen;
            refill();
            refresh();
        });
        Subscription opened;
        try {
            opened = context.overview().subscribeMarketData(chosen, snapshot -> Spot.of(snapshot).ifPresent(quote -> Platform.runLater(() -> {
                if (now == version && !closed) quote(quote);
            })), failure -> { });
        } catch (RuntimeException unavailable) {
            opened = () -> { };
        }
        Subscription live = opened;
        Platform.runLater(() -> {
            if (now == version && !closed) quotes = live;
            else end(live);
        });
        List<Candle> read = List.of();
        try {
            read = context.overview().history(chosen, new HistoryRequest(LocalDate.now(clock).minusDays(HISTORY_DAYS), AggregationPeriod.ONE_DAY)).candles();
        } catch (RuntimeException unavailable) {
            // Round marks and percentages need no history.
        }
        List<Candle> candles = List.copyOf(read);
        Platform.runLater(() -> {
            if (now != version || closed) return;
            days = candles;
            offer(true);
        });
    }

    private void quote(Spot now) {
        boolean first = spot == null;
        spot = now;
        price.setText(AlertText.price(now.price(), currency()));
        price.setTooltip(listing == null ? null : new Tooltip(listing.venue()));
        BigDecimal moved = now.dayChange().orElse(null);
        badge.setVisible(moved != null);
        badge.setManaged(moved != null);
        if (moved != null) {
            change.setText(AlertText.percent(moved.doubleValue()));
            badge.show(moved.signum());
        }
        if (first) {
            offer(!days.isEmpty());
            javafx.animation.PauseTransition patience = new javafx.animation.PauseTransition(javafx.util.Duration.millis(PATIENCE));
            long asked = version;
            patience.setOnFinished(event -> {
                if (asked == version && !closed) offer(true);
            });
            patience.playFromStart();
        }
        followPrice();
        refresh();
    }

    private String currency() {
        return listing != null && !listing.currency().isBlank() ? listing.currency() : instrument == null ? "" : instrument.currency();
    }

    /** The security, what moves it, the user's own products on it, a whole list, and the way to any other one. */
    private void fillSubject() {
        boolean any = !kind.takesInstrument();
        subject.setDisable(any);
        subject.setText(any ? "Alle Werte" : list != null ? ListCondition.about(list.name()) : instrument == null ? "Alle Werte" : instrument.name());
        subject.getTooltip().setText(any || list == null ? WHOM : WHOM + members());
        subject.getItems().clear();
        if (instrument != null) {
            subject.getItems().add(about(instrument, instrument.name(), true, () -> { }));
            ProductLink link = supplies.links().find(instrument);
            if (link.known()) {
                Instrument mover = link.subject();
                subject.getItems().add(about(mover, mover.name() + " (Basiswert)", false, () -> subject(mover, link.listing().orElse(null))));
            } else {
                for (ProductLink product : supplies.links().on(instrument)) {
                    Instrument own = product.instrument();
                    if (supplies.entry(own).isPresent()) subject.getItems().add(about(own, own.name() + " (im Depot)", false, () -> subject(own, null)));
                }
            }
        }
        List<MenuItem> lists = lists();
        if (!lists.isEmpty()) {
            if (!subject.getItems().isEmpty()) subject.getItems().add(new SeparatorMenuItem());
            subject.getItems().addAll(lists);
        }
        MenuItem all = new MenuItem("Alle Werte");
        all.setDisable(kind.needsInstrument());
        if (kind.needsInstrument()) all.setText("Alle Werte (nur bei Nachrichten, Orders und Uhrzeit)");
        all.setOnAction(event -> subject(null, null));
        MenuItem other = new MenuItem("Anderer Wert …");
        other.setOnAction(event -> searching(true));
        subject.getItems().addAll(new SeparatorMenuItem(), all, other);
    }

    private static MenuItem about(Instrument one, String label, boolean chosen, Runnable take) {
        RadioMenuItem item = new RadioMenuItem(label);
        item.setSelected(chosen);
        item.setOnAction(event -> take.run());
        return item;
    }

    /** "Jeder in „Meine Watchlist“": the depot and the user's lists, each of them for the alarm as a whole. */
    private List<MenuItem> lists() {
        List<AlertLists.Listed> known = desk.lists().all();
        boolean few = known.size() <= LISTS;
        List<MenuItem> items = known.stream().map(one -> list(one, few)).toList();
        if (few) return items;
        Menu more = new Menu("Jeder in einer Liste");
        more.getItems().setAll(items);
        return List.of(more);
    }

    private MenuItem list(AlertLists.Listed one, boolean alone) {
        int size = one.size();
        String not = size == 0 ? one.nothing() : size > AlertLists.MOST ? size + " Werte, höchstens " + AlertLists.MOST : "";
        String name = alone ? ListCondition.about(one.name()) : one.name();
        MenuItem item = about(null, not.isEmpty() ? name : name + " (" + not + ")", list != null && list.id().equals(one.id()), () -> {
            list(one);
            focus();
        });
        item.setDisable(!not.isEmpty());
        return not.isEmpty() ? MenuTips.tip(item, names(one)) : item;
    }

    /** "Demo Industrie AG, Demo Handel AG und 12 weitere". */
    private static String names(AlertLists.Listed one) {
        List<String> names = one.members().stream().map(member -> member.instrument().name()).distinct().toList();
        String first = String.join(", ", names.subList(0, Math.min(NAMED, names.size())));
        return names.size() <= NAMED ? first : first + " und " + (names.size() - NAMED) + " weitere";
    }

    private String members() {
        return list.members().isEmpty() ? "\n" + list.nothing() : "\n" + names(list) + "\nWas neu auf die Liste kommt, zählt von selbst mit.";
    }

    /** Counts for whom of the list the chosen kind is possible, e.g. that only two of them lie in the depot. */
    private void reach() {
        able = list == null ? 0 : list.members().stream().filter(member -> kind.unavailable(member.instrument(), member.listing()).isEmpty())
                .map(member -> member.instrument().id()).distinct().count();
    }

    /** "Gilt für 14 Werte", "Gilt für 2 von 14 Werten". */
    private String reached() {
        int all = list.size();
        if (all == 0) return list.nothing();
        return able == all ? "Gilt für " + all + (all == 1 ? " Wert" : " Werte") : "Gilt für " + able + " von " + all + (all == 1 ? " Wert" : " Werten");
    }

    // ── What it waits for ──────────────────────────────────────

    private void fillKinds() {
        kinds.getItems().clear();
        Map<String, Menu> groups = new LinkedHashMap<>();
        for (AlertKind one : desk.kinds().all()) {
            Optional<String> reason = list != null ? impossible(one) : one.needsInstrument() && instrument == null ? Optional.of("erst einen Wert wählen")
                    : one.unavailable(instrument, listing);
            RadioMenuItem item = new RadioMenuItem(reason.map(why -> one.label() + " (" + why + ")").orElse(one.label()));
            item.setSelected(one.id().equals(kind.id()));
            item.setDisable(reason.isPresent());
            item.setOnAction(event -> {
                kind(one);
                // A reminder is about no list; it then belongs to none.
                if (list != null && one.takesInstrument() && !one.takesList()) subject(null, null);
                if (one.needsInstrument() && instrument == null && list == null) searching(true);
                focus();
            });
            if (one.group().equals(AlertKind.PRICE)) kinds.getItems().add(item);
            else groups.computeIfAbsent(one.group(), Menu::new).getItems().add(item);
        }
        if (!groups.isEmpty()) kinds.getItems().add(new SeparatorMenuItem());
        kinds.getItems().addAll(groups.values());
    }

    /** Why a kind cannot be had for the chosen list; one that some of its securities have can. */
    private Optional<String> impossible(AlertKind one) {
        if (!one.takesInstrument()) return one.unavailable(null, null);
        if (!one.takesList()) return one.needsInstrument() ? Optional.of("nicht für eine Liste") : Optional.empty();
        List<Optional<String>> reasons = list.members().stream().map(member -> one.unavailable(member.instrument(), member.listing())).toList();
        return reasons.stream().anyMatch(Optional::isEmpty) ? Optional.empty() : reasons.stream().findFirst().flatMap(reason -> reason);
    }

    private void kind(AlertKind chosen) {
        if (kind != null) entered.put(kind.id(), values());
        kind = chosen;
        kinds.setText(chosen.label());
        if (kinds.getItems().isEmpty()) fillKinds();
        filling = true;
        fields = chosen.fields(instrument, listing);
        inputs = fields.stream().map(this::input).toList();
        Map<String, String> before = entered.getOrDefault(chosen.id(), Map.of());
        for (Input input : inputs) input.show.accept(before.getOrDefault(input.field.name(), input.field.preset()));
        filling = false;
        settings.getChildren().setAll(kinds);
        words.getChildren().clear();
        for (Input input : inputs) {
            // Words need the whole width, everything else is short and stands in one row with the kind.
            if (input.field.type() == AlertField.Type.TEXT || input.control instanceof SearchableChoice) words.getChildren().add(input.control);
            else settings.getChildren().add(withUnit(input));
        }
        words.setVisible(!words.getChildren().isEmpty());
        words.setManaged(!words.getChildren().isEmpty());
        reach();
        showTimes();
        note.setVisible(chosen.takesNote());
        note.setManaged(chosen.takesNote());
        fillSubject();
        if (instrument != null || list != null || !chosen.needsInstrument()) searching(false);
        offer(true);
        followPrice();
        refresh();
    }

    /** Some kinds offer what belongs to the security, e.g. the lines in its chart. */
    private void refill() {
        if (!kind.fields(instrument, listing).equals(fields)) kind(kind);
    }

    private Node withUnit(Input input) {
        String unit = input.field.type() == AlertField.Type.PRICE ? AlertText.unit(currency()) : input.field.unit();
        if (unit.isEmpty()) return input.control;
        Label label = new Label(unit);
        label.getStyleClass().add("muted");
        HBox pair = new HBox(4, input.control, label);
        pair.setAlignment(Pos.CENTER_LEFT);
        return pair;
    }

    private Input input(AlertField field) {
        if (field.type() == AlertField.Type.CHOICE && field.choices().size() > LONG) return search(field);
        if (field.type() == AlertField.Type.CHOICE) {
            CompactComboBox<AlertField.Choice> choice = new CompactComboBox<>(AlertField.Choice::label);
            choice.setId("alert-" + field.name());
            choice.getItems().setAll(field.choices());
            choice.setCellFactory(list -> new Option(field));
            Option shown = new Option(null);
            choice.setButtonCell(shown);
            // As wide as its names; the reasons behind the grey ones are seen in the open list only.
            Runnable fit = () -> choice.setPrefWidth(32 + field.choices().stream().mapToDouble(one -> TextWidths.of(one.label(), shown.getFont())).max().orElse(60));
            shown.fontProperty().addListener((observable, before, now) -> fit.run());
            fit.run();
            // What goes with the other fields may have changed since the list was open last.
            choice.setOnShowing(event -> {
                if (choice.getSkin() instanceof ComboBoxListViewSkin<?> skin && skin.getPopupContent() instanceof ListView<?> list) list.refresh();
            });
            choice.valueProperty().addListener((observable, before, now) -> {
                if (filling) return;
                if (field.name().equals(SIDE)) sideChosen.add(kind.id());
                followPresets(field, before, now);
                refresh();
            });
            return new Input(field, choice, () -> choice.getValue() == null ? "" : choice.getValue().value(), value -> field.choices().stream()
                    .filter(one -> one.value().equals(value)).findFirst().or(() -> field.choices().stream().findFirst()).ifPresent(choice::setValue));
        }
        TextField text = new TextField();
        text.setId("alert-" + field.name());
        text.setPromptText(field.label());
        text.setPrefColumnCount(switch (field.type()) {
            case PRICE -> 7;
            case NUMBER -> 3;
            default -> 16;
        });
        if (field.type() == AlertField.Type.PRICE || field.type() == AlertField.Type.NUMBER) text.setAlignment(Pos.CENTER_RIGHT);
        text.textProperty().addListener((observable, before, now) -> {
            if (filling) return;
            if (field.type() == AlertField.Type.PRICE) {
                priced = !now.isBlank();
                followPrice();
            }
            refresh();
        });
        text.setOnAction(event -> submit());
        return new Input(field, text, text::getText, value -> text.setText(shown(field, value)));
    }

    /** A long list with a search above it: 64 patterns, 20 signals. */
    private Input search(AlertField field) {
        SearchableChoice choice = new SearchableChoice("Suchen");
        choice.setId("alert-" + field.name());
        choice.setItems(field.choices().stream().map(AlertField.Choice::label).toList());
        choice.setOnlyListed();
        choice.setOnOpening(() -> choice.setUnavailable(field.choices().stream().filter(one -> !impossible(field, one).isEmpty())
                .collect(Collectors.toMap(AlertField.Choice::label, one -> impossible(field, one)))));
        choice.setOnChosen(name -> refresh());
        return new Input(field, choice, () -> field.choices().stream().filter(one -> one.label().equals(choice.getText())).map(AlertField.Choice::value).findFirst().orElse(""),
                value -> field.choices().stream().filter(one -> one.value().equals(value)).findFirst().or(() -> field.choices().stream().findFirst())
                        .ifPresent(one -> choice.setText(one.label())));
    }

    /** An entry of a drop-down; what does not go with the other fields is grey and says why. */
    private final class Option extends ListCell<AlertField.Choice> {
        private final AlertField field;

        /** @param field null for the entry that shows what is chosen */
        Option(AlertField field) {
            this.field = field;
        }

        @Override protected void updateItem(AlertField.Choice choice, boolean empty) {
            super.updateItem(choice, empty);
            String reason = empty || choice == null || field == null ? "" : impossible(field, choice);
            setText(empty || choice == null ? null : reason.isEmpty() ? choice.label() : choice.label() + " (" + reason + ")");
            setDisable(!reason.isEmpty());
        }
    }

    private String impossible(AlertField field, AlertField.Choice choice) {
        Map<String, String> settings = values();
        settings.put(field.name(), choice.value());
        try {
            return kind.impossible(settings, field.name()).orElse("");
        } catch (IllegalArgumentException incomplete) {
            return "";
        }
    }

    /** What was only proposed for one choice gives way to the proposal for the next: 70 for the RSI above, 30 below. */
    private void followPresets(AlertField chosen, AlertField.Choice before, AlertField.Choice now) {
        if (before == null || now == null) return;
        for (Input input : inputs) {
            AlertField field = input.field;
            if (field.presets().isEmpty()) continue;
            String was = field.presets().getOrDefault(chosen.name() + "=" + before.value(), field.preset());
            if (!input.value.get().isBlank() && !input.value.get().equals(shown(field, was))) continue;
            filling = true;
            input.show.accept(field.presets().getOrDefault(chosen.name() + "=" + now.value(), field.preset()));
            filling = false;
        }
    }

    /** A setting as a German reader writes it. */
    private String shown(AlertField field, String value) {
        if (value == null || value.isBlank()) return "";
        try {
            return switch (field.type()) {
                case PRICE -> AlertText.price(AlertText.read(value, ""));
                case NUMBER -> AlertText.number(AlertText.read(value, ""));
                case TIME -> MOMENT.format(Instant.parse(value).atZone(clock.getZone()));
                default -> value;
            };
        } catch (IllegalArgumentException | DateTimeParseException asItIs) {
            return value;
        }
    }

    private Optional<Input> input(String name) {
        return inputs.stream().filter(input -> input.field.name().equals(name)).findFirst();
    }

    /** What stands in the fields, and what an alarm has beyond them: the strip does not ask for everything there is. */
    private Map<String, String> values() {
        Map<String, String> values = new LinkedHashMap<>(entered.getOrDefault(kind.id(), Map.of()));
        for (Input input : inputs) values.put(input.field.name(), input.value.get() == null ? "" : input.value.get().strip());
        return values;
    }

    /** "fällt unter" for a price below the one now, "steigt über" for one above, until the user says otherwise. */
    private void followPrice() {
        if (sideChosen.contains(kind.id()) || spot == null || !kind.id().equals(PriceCondition.KIND)) return;
        Input at = input("price").orElse(null), side = input(SIDE).orElse(null);
        if (at == null || side == null) return;
        try {
            BigDecimal mark = AlertText.read(at.value.get(), "");
            filling = true;
            side.show.accept(PriceCondition.towards(mark, spot.price()).side().value());
        } catch (IllegalArgumentException stillTyping) {
            // The side follows once there is a price.
        } finally {
            filling = false;
        }
    }

    // ── Prices worth an alarm ──────────────────────────────────

    /** @param settled everything there is to know has come in, so the best of it may be filled in */
    private void offer(boolean settled) {
        presets = spot == null ? List.of() : AlertPreset.around(spot.price(), days, paid());
        showOffers();
        if (settled && !priced && spot != null) propose();
    }

    private BigDecimal paid() {
        return supplies.entry(instrument).flatMap(paid -> supplies.in(paid, currency())).map(Money::amount).orElse(null);
    }

    /** Something sensible stands there at once: for most the place where the price turned last. */
    private void propose() {
        Input at = input("price").orElse(null);
        if (at == null || !(at.control instanceof TextField field)) return;
        presets.stream().filter(preset -> !preset.above() && !preset.label().equals("Einstand")).findFirst()
                .or(() -> presets.stream().findFirst()).ifPresent(preset -> {
                    filling = true;
                    field.setText(AlertText.price(preset.price()));
                    filling = false;
                    if (field.isFocused() || field.getScene() != null && field.getScene().getFocusOwner() == field) field.selectAll();
                    followPrice();
                    refresh();
                });
    }

    private void showOffers() {
        offers.getChildren().clear();
        if (input("price").isPresent()) {
            offers.getChildren().addAll(row("Darüber", presets.stream().filter(AlertPreset::above).toList()),
                    row("Darunter", presets.stream().filter(preset -> !preset.above()).toList()));
        }
        inputs.stream().filter(input -> input.field.type() == AlertField.Type.TIME).forEach(when -> offers.getChildren().add(moments(when)));
        offers.getChildren().removeIf(row -> row instanceof FlowPane pane && pane.getChildren().size() < 2);
        offers.setVisible(!offers.getChildren().isEmpty());
        offers.setManaged(!offers.getChildren().isEmpty());
    }

    private FlowPane row(String side, List<AlertPreset> offered) {
        FlowPane row = new FlowPane(4, 4);
        Label name = new Label(side);
        name.getStyleClass().add("caption");
        name.setMinWidth(50);
        row.getChildren().add(name);
        for (AlertPreset preset : offered) {
            String at = AlertText.price(preset.price());
            row.getChildren().add(chip(preset.label() + " " + at, () -> {
                sideChosen.remove(kind.id());
                input("price").ifPresent(field -> ((TextField) field.control).setText(at));
            }));
        }
        row.setPrefWrapLength(WIDTH - 24);
        return row;
    }

    private FlowPane moments(Input when) {
        FlowPane row = new FlowPane(4, 4);
        List<String> said = new ArrayList<>(List.of("in 15 Minuten", "in 1 Stunde"));
        if (LocalTime.now(clock).isBefore(LocalTime.of(17, 0))) said.add("17:30");
        said.add("morgen 9:00");
        for (String one : said) row.getChildren().add(chip(one, () -> ((TextField) when.control).setText(one)));
        row.setPrefWrapLength(WIDTH - 24);
        return row;
    }

    private Button chip(String text, Runnable take) {
        Button chip = new Button(text);
        chip.getStyleClass().add("alert-offer");
        chip.setFocusTraversable(false);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.setOnAction(event -> {
            take.run();
            focus();
        });
        return chip;
    }

    // ── How often, how long, and what to say with it ───────────

    private Node extras() {
        times.add(false, "Einmal").add(true, "Jedes Mal");
        times.setId("alert-times");
        times.setOnChosen(every -> timesChosen = true);
        end.setId("alert-until");
        end.setOnChosen(chosen -> {
            showDay();
            refresh();
        });
        day.setId("alert-day");
        day.setPrefWidth(104);
        day.setEditable(false);
        day.setFocusTraversable(false);
        day.valueProperty().addListener((observable, before, now) -> refresh());
        note.setId("alert-note");
        note.setPromptText("Notiz");
        note.setTooltip(new Tooltip("Steht in der Meldung dabei"));
        note.setOnAction(event -> submit());
        HBox.setHgrow(note, Priority.ALWAYS);
        fillEnds();
        showDay();
        HBox extras = new HBox(Ui.GAP, times, end, day, note);
        extras.setAlignment(Pos.CENTER_LEFT);
        return extras;
    }

    /** After it has gone off once for each of its securities, an alarm for a whole list would be of no more use. */
    private void showTimes() {
        boolean whole = list != null && kind.takesList();
        times.setAvailable(false, true, whole ? "Je Wert einmal" : "Einmal", "");
        if (!timesChosen) times.setWanted(whole || kind.repeats());
    }

    private void fillEnds() {
        if (end.getItems().isEmpty()) {
            end.add(End.NEVER, "Ohne Ende").add(End.TODAY, "Nur heute").add(End.WEEK, "Diese Woche").add(End.MONTH, "30 Tage")
                    .add(End.EXPIRY, "Bis zum Verfall").add(End.DAY, "Bis …");
        }
        // An alarm on a warrant that has run out waits for nothing.
        Optional<LocalDate> last = lastDay();
        end.setAvailable(End.EXPIRY, last.isPresent(), last.map(date -> "Bis zum Verfall " + DAY.format(date)).orElse("Bis zum Verfall"), "nur bei Scheinen");
    }

    private Optional<LocalDate> lastDay() {
        return instrument == null ? Optional.empty() : supplies.links().find(instrument).lastDay();
    }

    private void showDay() {
        boolean chosen = end.value() == End.DAY;
        if (chosen && day.getValue() == null) day.setValue(LocalDate.now(clock).plusDays(7));
        day.setVisible(chosen);
        day.setManaged(chosen);
    }

    private Instant until() {
        LocalDate today = LocalDate.now(clock);
        LocalDate last = switch (end.value()) {
            case NEVER -> null;
            case TODAY -> today;
            case WEEK -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
            case MONTH -> today.plusDays(30);
            case EXPIRY -> lastDay().orElse(null);
            case DAY -> day.getValue();
        };
        return last == null ? null : last.plusDays(1).atStartOfDay(clock.getZone()).toInstant();
    }

    // ── Setting it ─────────────────────────────────────────────

    private Node foot() {
        hint.getStyleClass().add("caption");
        hint.setId("alert-hint");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);
        hint.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(hint, Priority.ALWAYS);
        set.setId("alert-set");
        set.getStyleClass().add("primary");
        set.setMinWidth(84);
        set.setOnAction(event -> submit());
        HBox foot = new HBox(10, hint, set);
        foot.setAlignment(Pos.CENTER_LEFT);
        return foot;
    }

    private AlertRequest request() {
        boolean whole = list != null && kind.takesList();
        Instrument about = kind.takesInstrument() ? instrument : null;
        if (about == null && kind.needsInstrument() && !whole) throw new IllegalArgumentException("Bitte einen Wert wählen.");
        if (about != null) kind.unavailable(about, listing).ifPresent(reason -> {
            throw new IllegalArgumentException(capital(reason) + ".");
        });
        AlertCondition waits = kind.read(values());
        AlertRequest request = AlertRequest.of(about, about == null ? null : listing, whole ? new ListCondition(list.id(), list.name(), waits) : waits)
                .note(kind.takesNote() ? note.getText() : "").repeating(Boolean.TRUE.equals(times.value())).until(until());
        if (request.until() != null && !request.until().isAfter(clock.instant())) throw new IllegalArgumentException("Dieser Tag ist schon vorbei.");
        return request;
    }

    /** What the alarm would do as it stands, below the input and as a line in the chart. */
    private void refresh() {
        if (filling || closed) return;
        String said;
        BigDecimal mark = null;
        boolean possible = true;
        try {
            AlertRequest request = request();
            if (request.condition() instanceof ListCondition) {
                said = reached();
            } else {
                AlertPreview preview = ahead(outlook.of(request, spot));
                mark = preview.mark();
                said = !preview.hint().isEmpty() ? preview.hint() : also(said(preview), other.words(mark, currency()));
            }
        } catch (IllegalArgumentException incomplete) {
            // Whoever has not begun to type needs no reproach.
            said = begun() ? incomplete.getMessage() : "";
            possible = false;
        }
        hint.setText(said);
        set.setDisable(!possible);
        lines.preview(instrument, listing, changing == null ? mark : null);
    }

    /**
     * Where the price stands above the average already, the next thing to happen is that it falls below. The proposed
     * side follows, until the user says otherwise.
     */
    private AlertPreview ahead(AlertPreview preview) {
        Input side = input(SIDE).orElse(null);
        if (!preview.already() || side == null || sideChosen.contains(kind.id()) || !EITHER_SIDE.contains(kind.id())) return preview;
        String before = side.value.get();
        filling = true;
        try {
            for (AlertField.Choice other : side.field.choices()) {
                side.show.accept(other.value());
                AlertPreview turned = outlook.of(request(), spot);
                if (!turned.already()) return turned;
            }
            side.show.accept(before);
            return preview;
        } finally {
            filling = false;
        }
    }

    /** "Noch 2,1 %" where the user has named the price, "Bei 98,20 €, noch 2,1 %" where it follows from something else. */
    private String said(AlertPreview preview) {
        if (kind.id().equals(PriceCondition.KIND) || preview.mark() == null) return capital(preview.way());
        String at = AlertText.price(preview.mark(), currency());
        return preview.way().isEmpty() || preview.way().startsWith("noch") ? "Bei " + at + (preview.way().isEmpty() ? "" : ", " + preview.way())
                : capital(preview.way()) + ", löst bei " + at + " aus";
    }

    /** "Noch 8,1 %, Aktie dann bei etwa 97,60 €". */
    private static String also(String said, String more) {
        return said.isEmpty() || more.isEmpty() ? said + more : said + ", " + more;
    }

    private boolean begun() {
        return inputs.stream().filter(Input::typed).anyMatch(input -> !input.value.get().isBlank());
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private void submit() {
        AlertRequest request;
        try {
            request = request();
        } catch (IllegalArgumentException incomplete) {
            hint.setText(incomplete.getMessage());
            return;
        }
        if (changing != null) desk.change(changing.id(), request);
        else desk.add(request);
        close.run();
    }

    // ── What is set on this security already ───────────────────

    private void showOthers() {
        if (closed) return;
        others.getChildren().clear();
        List<Alert> there = there().stream().filter(alert -> changing == null || !alert.id().equals(changing.id()) && !alert.partOf().equals(changing.id())).toList();
        for (Alert alert : there.subList(0, Math.min(OTHERS, there.size()))) others.getChildren().add(other(alert));
        if (there.size() > OTHERS) {
            Label more = new Label("und " + (there.size() - OTHERS) + " weitere");
            more.getStyleClass().add("caption");
            others.getChildren().add(more);
        }
        others.setVisible(!there.isEmpty());
        others.setManaged(!there.isEmpty());
        // The window has found its size when it opened; it follows what comes and goes.
        if (getScene() != null && getScene().getWindow() != null) getScene().getWindow().sizeToScene();
    }

    /** Its own alarms, and what those for a list it stands on watch of it; for a list those that are for the very same. */
    private List<Alert> there() {
        if (list != null) return desk.all().stream().filter(alert -> alert.on() && alert.condition() instanceof ListCondition each && each.list().equals(list.id())).toList();
        if (instrument == null) return List.of();
        List<Alert> there = new ArrayList<>(desk.alerts(instrument));
        there.addAll(desk.covering(instrument));
        return there;
    }

    private Node other(Alert alert) {
        Label text = new Label(alert.text());
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        String way = desk.view(alert.id()).map(AlertView::distance).filter(Objects::nonNull).map(distance -> distance.text()).orElse("");
        Label left = new Label(way);
        left.getStyleClass().add("caption");
        left.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, Icons.of(Icons.BELL, 13), text, left);
        Alert whole = desk.find(alert.partOf()).orElse(null);
        if (whole == null) {
            IconButton gone = new IconButton(Icons.CLOSE, "Löschen");
            gone.setOnAction(event -> desk.remove(alert.id()));
            row.getChildren().add(gone);
        } else {
            // Here it would be deleted for all the others as well; that is for the window of the alarms.
            text.setText(alert.text() + "  ·  " + whole.name());
        }
        row.getStyleClass().add("alert-other");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
