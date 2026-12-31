package demo.ui.fx.research.finder;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.finder.FittingProducts.Numbered;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.derivative.UnderlyingLink;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.Offline;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.informer.FinderDefaults;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.research.news.MarketIntelUi;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.trading.TradingActions;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The provider's own finder with every criterion he has, for the share of the window. The list is there as soon as the
 * share is and follows every change; there is nothing to press. What was found stays known with its time, so that
 * whoever comes back to a share or a criterion sees it at once, and the provider is only asked again when it is old.
 */
public final class CriteriaView extends Region implements AutoCloseable {
    /** The user goes through his watchlist with the arrow keys; only where he stays something is asked. */
    private static final Duration SHARE_PAUSE = Duration.millis(450), CHOICE_PAUSE = Duration.millis(200);
    private static final java.time.Duration FRESH = java.time.Duration.ofMinutes(5);
    /** In a lower window the criteria are folded away until the user opens them. */
    private static final double LOW = 420;
    /** The list keeps at least this height, however many criteria there are. */
    private static final double LEAST_LIST = 130, LINE = 28;
    private static final String RESET = "Kriterien zurücksetzen", SHOW = "Kriterien zeigen", HIDE = "Kriterien einklappen";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY), DAY_AND_TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMANY);

    /** What the products are to be about: the share of the window, all, or one of several the provider knows by its name. */
    private record About(String name, FinderOption option, boolean all) {
        static final About ALL = new About("Alle Basiswerte", null, true);
    }

    private final FinderKind kind;
    private final FinderDesk desk;
    private final DerivativeFinder finder;
    private final CriteriaMemory memory;
    private final FxWorkspace workspace;
    private final HandOver hand;
    private final CriteriaForm form;
    private final ScrollPane criteria;
    private final TypeBox types;
    /** The one product somebody has a number of; while there is one nothing else counts. */
    private final CriteriaField code = CriteriaField.number("WKN, ISIN");
    private final CompactComboBox<About> about = new CompactComboBox<>(About::name);
    private final Label says = new Label(), status = new Label();
    private final ProgressIndicator turning = new ProgressIndicator();
    private final IconButton reset = new IconButton(Icons.CLOSE, RESET), fold = new IconButton(Icons.CHEVRON_UP, HIDE);
    private final HBox line;
    private final CriteriaHits hits = new CriteriaHits(this::sorted, this::turnedTo);
    private final PauseTransition soon = new PauseTransition(SHARE_PAUSE);
    private final Subscription login;

    private Instrument share;
    private FinderForm sheet;
    private String type, sort = "", issuer = "";
    /** Of several underlyings with the name of the share, those the user can choose from. */
    private List<FinderOption> candidates = List.of();
    private boolean everywhere, filling, working, again, anyway, waiting, signedOut, closed;
    private int number = 1;
    /** What the number stands for; null as long as none is looked for or it is not known. */
    private Numbered one;
    private FinderResultPage page;

    public CriteriaView(FinderKind kind, FinderDesk desk, FxWorkspace workspace) {
        this.kind = kind;
        this.desk = desk;
        this.workspace = workspace;
        finder = desk.context().derivatives();
        memory = desk.memory(kind);
        hand = new HandOver(desk, workspace, this::problem);
        type = memory.type();
        form = new CriteriaForm(desk::today);
        getStyleClass().addAll("finder", "criteria");
        types = new TypeBox(this::take);
        if (kind == FinderKind.CERTIFICATES) form.begin("Art", types);
        about.setId("criteria-about");
        about.setAccessibleText("Basiswert");
        about.setPromptText("Auswählen");
        about.setMinWidth(0);
        about.setMaxWidth(Double.MAX_VALUE);
        about.valueProperty().addListener((observable, before, chosen) -> {
            if (!filling && chosen != null) take(chosen);
        });
        form.begin("Basiswert", about);
        code.setId("criteria-code");
        code.setOnChanged(() -> {
            one = null;
            words();
            begin();
        });
        form.begin("WKN, ISIN", code);
        form.setOnChanged(this::changed);
        form.unfold(memory.further());
        form.setOnUnfolded(shown -> {
            memory.further(shown);
            requestLayout();
        });
        criteria = new ScrollPane(form);
        criteria.setFitToWidth(true);
        criteria.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        line = new HBox(6, form.moreButton(), says, turning, status, reset, fold);
        line();
        rows();
        setMinSize(0, 0);
        getChildren().addAll(criteria, line, hits);
        soon.setOnFinished(event -> ask());
        sceneProperty().addListener((observable, before, scene) -> {
            if (scene != null && waiting) ask();
        });
        addEventFilter(MouseEvent.MOUSE_ENTERED, event -> refreshWhenOld());
        login = Offline.follow(bank(), this::login);
        busy(false);
        offer();
        ask();
    }

    private void line() {
        line.getStyleClass().add("criteria-line");
        line.setAlignment(Pos.CENTER_LEFT);
        says.setId("criteria-says");
        says.getStyleClass().add("caption");
        says.setMinWidth(0);
        says.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(says, Priority.ALWAYS);
        says.setOnMouseClicked(event -> {
            if (folded()) fold(false);
        });
        turning.setPrefSize(14, 14);
        turning.setMinSize(14, 14);
        turning.setMaxSize(14, 14);
        status.setId("finder-status");
        status.getStyleClass().add("caption");
        status.setMinWidth(USE_PREF_SIZE);
        reset.setId("criteria-reset");
        reset.setOnAction(event -> reset());
        AdvisorMay.press(reset);
        fold.setId("criteria-fold");
        fold.setOnAction(event -> fold(!folded()));
        AdvisorMay.press(fold);
    }

    // ── What is looked for ──────────────────────────────────────

    /** What a share is chosen with while the window has none. */
    public void offer(Node field) {
        hits.offer(field);
    }

    /** The share of the window; null while it has none. */
    public void follow(Instrument next) {
        if (next == null && share == null) return;
        if (next != null && share != null && InstrumentRef.of(next).sameInstrument(InstrumentRef.of(share))) {
            share = next;
            return;
        }
        boolean first = share == null;
        share = next;
        candidates = List.of();
        offer();
        if (sheet != null) form.show(sheet, aboutShare(), held());
        if (everywhere) return;
        anyNumber();
        // The hits of another share would be read as those of this one.
        page = null;
        number = 1;
        if (comeBack()) return;
        hits.loading("Treffer werden geladen …");
        status.setText("");
        later(first ? CHOICE_PAUSE : SHARE_PAUSE);
    }

    /** A further search begins where the one before it stands. */
    public void like(CriteriaView other) {
        type = other.type;
        everywhere = other.everywhere;
        sort = other.sort;
        sheet = other.sheet;
        offer();
        if (sheet == null) return;
        types.show(sheet);
        form.show(sheet, aboutShare(), held(other.form.values()));
        issuer = other.issuer;
        words();
        later(CHOICE_PAUSE);
    }

    /** What is set, as it holds for what the search is about now: a strike belongs to one share and is back when the share is. */
    private Map<String, String> held() {
        return held(form.values());
    }

    private Map<String, String> held(Map<String, String> values) {
        Map<String, String> held = FormLine.withoutLevels(values);
        held.putAll(memory.levels(type(), scope()));
        return held;
    }

    /** What strikes and barriers are kept for. */
    private String scope() {
        return aboutShare() ? InstrumentRef.of(share).key() : "";
    }

    /** Back from the one product to the list. */
    private void anyNumber() {
        one = null;
        if (!code.value().isEmpty() || !code.getText().isEmpty()) code.show("");
    }

    private boolean aboutShare() {
        return share != null && !everywhere;
    }

    /** What the provider calls the share, once somebody has asked; null before. */
    private FinderOption named() {
        return share == null ? null : desk.named(kind, share);
    }

    private void take(String wanted) {
        type = wanted;
        memory.type(type);
        sheet = null;
        begin();
    }

    private void take(About wanted) {
        everywhere = wanted.all();
        if (wanted.option() != null) desk.named(kind, share, wanted.option());
        offer();
        anyNumber();
        if (sheet != null) form.show(sheet, aboutShare(), held());
        words();
        begin();
    }

    private void changed() {
        anyNumber();
        memory.values(type(), scope(), form.values());
        // Whose products the user wants is said once for all searches; the other tabs stay as they are.
        form.issuer().filter(chosen -> !chosen.equals(issuer)).ifPresent(chosen -> {
            issuer = chosen;
            desk.issuer(chosen);
        });
        words();
        begin();
    }

    private void sorted(String wanted) {
        sort = wanted;
        memory.sort(type(), sort);
        begin();
    }

    private void begin() {
        number = 1;
        later(CHOICE_PAUSE);
    }

    private void turnedTo(int wanted) {
        number = wanted;
        ask();
    }

    void reset() {
        if (sheet == null) return;
        anyNumber();
        form.set(standard());
        sort = "";
        memory.sort(type(), sort);
        everywhere = false;
        offer();
        changed();
    }

    /** What a search begins with: what the user has saved for this type, otherwise the form as it comes, for the issuer he usually takes. */
    private Map<String, String> standard() {
        return form.from(desk.issuerInForms(), saved());
    }

    private Map<String, String> saved() {
        return FinderDefaults.get().defaults(kind, type());
    }

    private String type() {
        return sheet == null ? type : sheet.productType();
    }

    private void later(Duration pause) {
        soon.setDuration(pause);
        soon.playFromStart();
    }

    // ── Asking ──────────────────────────────────────────────────

    /** The hits again although nothing has changed, because the prices are to be new. */
    public void refresh() {
        anyway = true;
        ask();
    }

    private void refreshWhenOld() {
        if (page != null && !working && old(page)) refresh();
    }

    private boolean old(FinderResultPage found) {
        return found.collectedAt().plus(FRESH).isBefore(desk.clock().instant());
    }

    /**
     * Step by step to the hits: the provider's form, his name for the share, the list. Only one question is under way
     * at a time; whatever changes meanwhile is asked for afterwards, once.
     */
    private void ask() {
        soon.stop();
        if (closed) return;
        if (finder == null) {
            hits.nothing(Icons.ALERT, "Die Suche bei comdirect ist nicht eingerichtet.");
            return;
        }
        // A window nobody sees asks when it is seen.
        waiting = getScene() == null;
        if (waiting) return;
        if (working) {
            again = true;
            return;
        }
        again = false;
        if (sheet == null) {
            finder.knownForm(kind, type).ifPresentOrElse(this::opened, () -> work(() -> finder.form(kind, type), this::opened));
            return;
        }
        if (!code.value().isEmpty()) {
            String wanted = code.value();
            anyway = false;
            if (one == null) hits.loading("„" + wanted + "“ wird gesucht …");
            status.setText("");
            work(() -> desk.products().numbered(wanted.length() == 12 ? new InstrumentRef("", "", wanted, "") : InstrumentRef.ofWkn(wanted, "")), found -> {
                if (!again && wanted.equals(code.value())) show(wanted, found);
            });
            return;
        }
        if (share == null && !everywhere) {
            hits.choose("Zu welcher Aktie suchst du ein Produkt?").action(About.ALL.name(), () -> take(About.ALL));
            status.setText("");
            return;
        }
        if (aboutShare() && named() == null) {
            if (!candidates.isEmpty()) return;
            Instrument wanted = share;
            work(() -> finder.underlying(kind, wanted).map(List::of).orElseGet(() -> finder.candidates(kind, wanted)), found -> named(wanted, found));
            return;
        }
        FinderQuery query = query();
        Optional<FinderResultPage> known = finder.known(query);
        known.ifPresent(this::show);
        if (known.isPresent() && !old(known.get()) && !anyway) return;
        anyway = false;
        if (page == null) hits.loading("Treffer werden geladen …");
        work(() -> finder.search(query), found -> {
            // The user may be somewhere else by now; what was found stays known for his way back.
            if (!again && query.equals(query())) show(found);
        });
    }

    private <T> void work(Supplier<T> job, Consumer<T> then) {
        busy(true);
        desk.context().worker().execute(() -> {
            try {
                T found = job.get();
                Platform.runLater(() -> done(() -> then.accept(found)));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> done(() -> failed(failure.getMessage())));
            }
        });
    }

    private void done(Runnable next) {
        busy(false);
        if (closed) return;
        next.run();
        if (again) ask();
    }

    private void opened(FinderForm read) {
        sheet = read;
        filling = true;
        types.show(sheet);
        filling = false;
        sort = memory.sort(type());
        form.show(sheet, aboutShare(), Map.of());
        form.set(memory.values(type(), scope()).map(values -> form.from(desk.issuerInForms(), values)).orElseGet(this::standard));
        issuer = form.issuer().orElse("");
        words();
        requestLayout();
        ask();
    }

    private void named(Instrument wanted, List<FinderOption> found) {
        if (share == null || !InstrumentRef.of(wanted).sameInstrument(InstrumentRef.of(share))) return;
        if (found.size() == 1) {
            desk.named(kind, share, found.getFirst());
            ask();
            return;
        }
        candidates = found;
        offer();
        if (found.isEmpty()) hits.nothing(Icons.SEARCH, "comdirect führt „" + share.name() + "“ nicht als Basiswert.").action(About.ALL.name(), () -> take(About.ALL));
        else hits.nothing(Icons.SEARCH, "comdirect kennt mehrere Basiswerte, die „" + share.name() + "“ heißen.").action("Auswählen", about::show);
    }

    private FinderQuery query() {
        Map<String, String> values = new LinkedHashMap<>();
        for (FinderField field : sheet.fields()) {
            if (field.type() == FinderField.Type.HIDDEN && !field.preset().isEmpty()) values.put(field.name(), field.preset());
        }
        FinderOption underlying = aboutShare() ? named() : null;
        if (underlying != null) {
            values.put(sheet.underlyingField().map(FinderField::name).orElse("ID_NOTATION_UNDERLYING"), underlying.value());
            values.put("UNDERLYING_NAME_SEARCH", underlying.label());
        }
        values.putAll(form.values());
        return new FinderQuery(kind, sheet.productType(), values, number, sort);
    }

    /** What was found for this share before is there at once; only when it is old it is asked for again. */
    private boolean comeBack() {
        if (finder == null || sheet == null || aboutShare() && named() == null) return false;
        FinderResultPage known = finder.known(query()).orElse(null);
        if (known == null) return false;
        show(known);
        if (old(known)) later(SHARE_PAUSE);
        return true;
    }

    // ── Showing ─────────────────────────────────────────────────

    private void show(FinderResultPage found) {
        if (found.failed()) {
            failed(found.error());
            return;
        }
        page = found;
        if (found.hits().isEmpty()) {
            String about = aboutShare() ? " auf " + share.name() : "", set = String.join(" · ", set());
            boolean limited = !form.says().isEmpty();
            var nothing = hits.nothing(Icons.SEARCH, limited ? "Zu diesen Kriterien gibt es" + about + " nichts:\n" + set : "comdirect führt" + about + " gerade nichts.");
            if (limited) nothing.action("Zurücksetzen", this::open);
        } else {
            hits.show(found);
        }
        Instant at = found.collectedAt();
        boolean today = at.atZone(desk.clock().getZone()).toLocalDate().equals(desk.today());
        String count = found.totalHits() != null ? AlertText.number(BigDecimal.valueOf(found.totalHits())) : found.hits().size() + (found.hasNext() ? "+" : "");
        status.setMinWidth(USE_PREF_SIZE);
        status.setText((found.hits().isEmpty() ? "" : count + " Treffer · ") + (today ? TIME : DAY_AND_TIME).format(at.atZone(desk.clock().getZone())));
        status.setTooltip(new Tooltip("Stand der Preise, von " + found.source() + ". Die Liste lädt von selbst neu, sobald sie älter als fünf Minuten ist."));
    }

    /** The one product with this number, and whether the provider's list has it. */
    private void show(String wanted, Numbered found) {
        one = found;
        page = null;
        if (found.hit() == null) {
            one = null;
            hits.nothing(Icons.SEARCH, "„" + wanted + "“ wurde nicht gefunden.")
                    .reason(hand.online() ? found.message() : "Ohne Anmeldung lässt sich eine WKN nicht nachschlagen.").action("Ganze Liste", this::wholeList);
            return;
        }
        FinderQuery asked = new FinderQuery(found.family().finder().orElse(kind), found.family().finder().filter(kind::equals).isPresent() ? sheet.productType() : "", Map.of("WKN", wanted), 1, "");
        page = new FinderResultPage(asked, List.copyOf(found.hit().cells().keySet()), Map.of(), "", List.of(found.hit()), 1, 1, 1, desk.clock().instant(), found.source(), "", null);
        hits.show(page);
        hits.table().getSelectionModel().select(0);
        List<String> parts = new ArrayList<>();
        Instrument about = found.underlying();
        if (about != null && (share == null || !InstrumentRef.of(about).sameInstrument(InstrumentRef.of(share)))) parts.add("auf " + about.name());
        if (!found.listed()) parts.add("fehlt in der Liste von comdirect");
        parts.add(TIME.format(page.collectedAt().atZone(desk.clock().getZone())));
        String text = String.join(" · ", parts);
        problem(text);
        status.setTooltip(new Tooltip(found.listed() ? "Aus der Liste von " + found.source() + "." : "Die Suche von comdirect führt dieses Papier nicht. Die Angaben sind von seiner eigenen Seite."));
    }

    private void wholeList() {
        anyNumber();
        words();
        ask();
    }

    /** Takes back what limits the list; where that is only what the user always begins with, this as well. */
    private void open() {
        if (!form.is(standard())) {
            reset();
            return;
        }
        form.set(Map.of());
        changed();
    }

    private void failed(String reason) {
        String why = reason == null || reason.isBlank() ? "comdirect antwortet gerade nicht." : reason;
        if (page != null) {
            status.setText("Nicht aktuell");
            status.setTooltip(new Tooltip(why));
            return;
        }
        signedOut = Offline.is(bank());
        if (signedOut) Offline.show(hits.nothing(Icons.PLUG, ""), bank(), kind.label());
        else hits.nothing(Icons.ALERT, "Die Suche hat nicht geklappt.").reason(why).action("Erneut suchen", this::refresh);
    }

    private ConnectionController bank() {
        return desk.context().connection();
    }

    /** Somebody logs in or out: what was looked for in vain without the login is looked for again after it. */
    private void login() {
        if (closed || page != null) return;
        if (!Offline.is(bank())) refresh();
        else if (signedOut && !working) Offline.show(hits.nothing(Icons.PLUG, ""), bank(), kind.label());
    }

    private void problem(String text) {
        status.setText(text);
        status.setMinWidth(0);
        status.setTooltip(new Tooltip(text));
    }

    private void busy(boolean now) {
        working = now;
        turning.setVisible(now);
        turning.setManaged(now);
    }

    /** The choice of the underlying: the share of the window, or all. */
    private void offer() {
        List<About> offered = new ArrayList<>();
        FinderOption named = named();
        if (share != null && named == null) candidates.forEach(option -> offered.add(new About(option.label(), option, false)));
        if (share != null && offered.isEmpty()) offered.add(new About(share.name(), null, false));
        offered.add(About.ALL);
        filling = true;
        if (!offered.equals(about.getItems())) about.getItems().setAll(offered);
        about.setValue(everywhere ? About.ALL : share != null && (candidates.isEmpty() || named != null) ? offered.getFirst() : null);
        filling = false;
    }

    /** The kind of certificate and what the fields hold, in words. */
    private List<String> set() {
        List<String> parts = new ArrayList<>();
        if (types.getValue() != null) parts.add(types.getValue().label());
        String said = form.says();
        if (!said.isEmpty()) parts.add(said);
        return parts;
    }

    /** What is set, for the line that stays when the criteria are folded away. */
    private void words() {
        boolean numbered = !code.value().isEmpty();
        List<String> parts = numbered ? new ArrayList<>(List.of(code.value())) : set();
        if (everywhere && !numbered) parts.addFirst(About.ALL.name());
        form.aside(numbered);
        says.setText(parts.isEmpty() ? "Ohne Einschränkung" : String.join(" · ", parts));
        says.setTooltip(new Tooltip(String.join("\n", says.getText().split(" · "))));
        boolean standard = !numbered && (form.isEmpty() || form.is(standard()) && !(everywhere && share != null));
        reset.setVisible(!standard);
        reset.setManaged(!standard);
    }

    // ── Room ────────────────────────────────────────────────────

    private boolean folded() {
        return memory.folded().orElse(getHeight() < LOW);
    }

    private void fold(boolean wanted) {
        memory.folded(wanted);
        requestLayout();
    }

    @Override protected void layoutChildren() {
        double width = getWidth(), height = getHeight();
        boolean folded = folded();
        double whole = folded ? 0 : form.prefHeight(width), room = folded ? 0 : Math.min(whole, Math.max(0, height - LINE - LEAST_LIST));
        criteria.setVbarPolicy(whole > room ? ScrollPane.ScrollBarPolicy.ALWAYS : ScrollPane.ScrollBarPolicy.NEVER);
        criteria.setVisible(!folded);
        criteria.resizeRelocate(0, 0, width, room);
        // Folded away the line says what is set; otherwise it leads to the rest of the criteria.
        says.setVisible(folded);
        form.moreButton().setVisible(!folded && form.hasMore());
        form.moreButton().setManaged(form.moreButton().isVisible());
        line.resizeRelocate(0, room, width, LINE);
        hits.resizeRelocate(0, room + LINE, width, Math.max(0, height - room - LINE));
        if (folded != fold.icon().equals(Icons.CHEVRON_DOWN)) {
            fold.setIcon(folded ? Icons.CHEVRON_DOWN : Icons.CHEVRON_UP);
            fold.setTooltipText(folded ? SHOW : HIDE);
        }
    }

    @Override protected double computePrefWidth(double height) {
        return 620;
    }

    @Override protected double computePrefHeight(double width) {
        return 480;
    }

    // ── What can be done with a hit ─────────────────────────────

    private void rows() {
        ContextMenu menu = new ContextMenu();
        MenuItem buy = new MenuItem("Order"), chart = new MenuItem("Chart öffnen"), compare = new MenuItem("Vergleichen"), plan = new MenuItem("Handelsplan"),
                open = new MenuItem("Seite bei comdirect öffnen");
        buy.setOnAction(event -> hits.selected().ifPresent(hit -> hand.order(paper(hit), subject(), null, hit.amount("Brief").orElse(null))));
        chart.setOnAction(event -> chart());
        compare.setOnAction(event -> {
            List<DerivativeHit> several = hits.several();
            if (!several.isEmpty()) desk.compare(workspace, kind(), subject(), several, page.collectedAt(), this::problem);
        });
        plan.setOnAction(event -> hits.selected().ifPresent(hit -> TradingActions.takeProduct(desk.context(), workspace, kind(), hit, subject(), this::problem)));
        open.setOnAction(event -> hits.selected().ifPresent(hit -> MarketIntelUi.browse(hit.url())));
        menu.getItems().addAll(buy, chart, compare, plan, InstrumentActions.place(), new SeparatorMenuItem(), open);
        menu.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWING, event -> {
            boolean one = hits.selected().isPresent();
            buy.setDisable(!one || !hand.online());
            chart.setDisable(!one || !hand.online());
            // Side by side stand products on one share.
            compare.setDisable(!one || subject() == null);
            plan.setDisable(!one);
            open.setDisable(hits.selected().filter(hit -> !hit.url().isBlank()).isEmpty());
        });
        InstrumentActions.attach(desk.context().research(), menu, () -> hits.selected().filter(hit -> !hit.identifier().isBlank())
                .map(hit -> new InstrumentActions.Target(hand.instrument(paper(hit), subject()), null, null, kind == FinderKind.WARRANTS ? PanelKind.WARRANTS : PanelKind.CERTIFICATES, hits.table())));
        hits.equip(menu, this::chart, table -> InstrumentDrag.source(table, () -> hits.selected().filter(hit -> !hit.identifier().isBlank())
                .map(hit -> InstrumentTransfer.byId(hit.identifier(), hit.name()))));
    }

    private void chart() {
        hits.selected().ifPresent(hit -> hand.chart(paper(hit), subject()));
    }

    /** What moves the hits, as far as it is known for certain; null when they are about all kinds of underlyings. */
    private Instrument subject() {
        return one != null ? one.underlying() : aboutShare() ? share : null;
    }

    /** Of which finder the hits are; a number may be that of a product the other window is for. */
    private FinderKind kind() {
        return page == null ? kind : page.query().kind();
    }

    private HandOver.Paper paper(DerivativeHit hit) {
        DerivativeTerms terms = desk.context().trading().derivatives().terms(kind(), hit).map(read -> UnderlyingLink.attach(read, subject())).orElse(null);
        return HandOver.Paper.of(hit, terms);
    }

    /** What the menu of the window offers here. */
    public List<MenuItem> options() {
        List<MenuItem> items = new ArrayList<>();
        MenuItem save = new MenuItem("Kriterien als Standard merken"), forget = new MenuItem("Standard vergessen"), back = new MenuItem(RESET);
        save.setDisable(sheet == null);
        save.setOnAction(event -> {
            // A strike in dollars says nothing about the next share.
            String said = form.saysForEveryShare(), sort = types.getValue() == null ? "" : types.getValue().label();
            FinderDefaults.get().save(kind, type(), FormLine.withoutLevels(form.values()), String.join(" · ", Stream.of(sort, said).filter(part -> !part.isEmpty()).toList()));
            words();
        });
        forget.setDisable(sheet == null || saved().isEmpty());
        forget.setOnAction(event -> {
            FinderDefaults.get().clear(kind, type());
            words();
        });
        back.setDisable(sheet == null || !reset.isVisible());
        back.setOnAction(event -> reset());
        items.addAll(List.of(back, save, forget));
        hits.columns().ifPresent(items::add);
        return items;
    }

    // ── For tests ───────────────────────────────────────────────

    CriteriaForm form() {
        return form;
    }

    CriteriaHits hits() {
        return hits;
    }

    /** The page in the list; null while there is none. */
    FinderResultPage shown() {
        return page;
    }

    String stateText() {
        return status.getText();
    }

    boolean isBusy() {
        return working || soon.getStatus() == javafx.animation.Animation.Status.RUNNING;
    }

    @Override public void close() {
        closed = true;
        soon.stop();
        login.close();
    }
}
