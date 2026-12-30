package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanDraft;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.application.trading.plan.PlanOutlook;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import demo.ui.fx.settings.FeeSettings;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.ValueChip;
import demo.ui.fx.workspace.DesktopContext;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The second level of a plan: the reasoning behind the idea, what was observed, selling in parts, buying for a fixed
 * amount, and how the plan came about. One word each; a click opens its page, another one closes it. A page is
 * filled when it is opened.
 */
final class PlanDetails extends VBox implements AutoCloseable {
    /** The pages in the order of their words. */
    enum Page {
        REASONS("Begründung", "Was für die Idee spricht, was dagegen, und wann sie widerlegt ist"),
        OBSERVATIONS("Beobachtungen", "Nachrichten, Termine und Signale, auf denen der Plan beruht"),
        SALE("Verkauf in Teilen", "Wann wie viel verkauft wird und was davon nach Gebühren übrig bleibt"),
        AMOUNT("Fester Betrag", "Wie viele Stück es für eine feste Summe gibt, Gebühren eingerechnet"),
        HISTORY("Verlauf", "Was wann geändert wurde");

        private final String label;
        private final String purpose;

        Page(String label, String purpose) {
            this.label = label;
            this.purpose = purpose;
        }
    }

    private static final PseudoClass UNAVAILABLE = PseudoClass.getPseudoClass("unavailable"), SHOWN = PseudoClass.getPseudoClass("shown");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d. MMMM yyyy, HH:mm", Locale.GERMANY);
    /** From this width on the reasons stand in two columns. */
    private static final double TWO_COLUMNS = 640;

    private final TradingDesk desk;
    private final Async async;
    private final Map<Page, ToggleButton> words = new EnumMap<>(Page.class);
    private final StackPane shown = new StackPane();
    private final Consumer<Page> keepOpen;
    private Runnable onOpened = () -> { };
    private Page open;

    private final TextArea invalidation = area("plan-invalidation", "Was müsste passieren, damit du dich geirrt hast?");
    private final TextArea counter = area("plan-counter", "Was spricht dagegen? Ein Punkt je Zeile");
    private final TextArea overreaction = area("plan-overreaction", "Warum hat der Markt übertrieben?");
    private final TextArea assumption = area("plan-assumption", "Was am Unternehmen ist weiter gut?");
    private final TextField regime = TradingUi.field("plan-regime", "z. B. Seitwärts", 160);
    private final TextField deviation = TradingUi.field("plan-deviation", "Was im Chart passt nicht dazu?", 160);
    private final TextField source = TradingUi.field("plan-source", "z. B. eine Meldung", 160);
    private final TextField published = TradingUi.field("plan-published", "TT.MM.JJJJ", 160);
    private final ValueChip buying = new ValueChip("Worauf der Einstieg beruht");
    private final ValueChip selling = new ValueChip("Welche Strategien melden sollen, dass es Zeit für den Verkauf ist");
    private final GridPane reasons = TradingUi.form();
    private final PlanObservationsView observations;
    private final ValueChip venue = new ValueChip("Handelsplatz, mit dessen Gebühren gerechnet wird");
    private final ExitPlanView sale;
    private final EntrySizingView amount;
    private final VBox salePage;
    private final ListView<PlanVersion> history = new ListView<>();

    private Consumer<PlanDraft.Reasoning> onReasoning = written -> { };
    private Consumer<StrategySpec> onBuying = strategy -> { };
    private Consumer<List<StrategySpec>> onSelling = strategies -> { };
    private BiConsumer<String, Instant> onSource = (text, at) -> { };
    private Consumer<PlanVersion> onVersion = version -> { };
    private PlanEditor editor;
    private boolean filling;
    private Boolean wide;

    /** What the sale and the fixed amount are worked out for. */
    private record Priced(InstrumentRef reference, List<Listing> listings, String issuer, String group, String instrumentId) {
    }

    private String pricedFor = "";
    private String observedFor = "";
    private Priced priced;
    private Listing listing;

    /**
     * @param wanted   the page that was open the last time; {@code null} for none
     * @param keepOpen remembers another choice, {@code null} for none
     */
    PlanDetails(DesktopContext context, TradingWorkbench workbench, Page wanted, Consumer<Page> keepOpen) {
        super(4);
        this.desk = context.trading();
        this.keepOpen = keepOpen;
        async = new Async(context.worker());
        sale = new ExitPlanView(desk, workbench.exitPlans(), after -> FeeSettings.open(context.research(), this, after));
        amount = new EntrySizingView(desk, context.research().find(TraderProfiles.class).map(profiles -> profiles.current().stakePerTrade().amount()).orElse(null),
                workbench.windows());
        observations = new PlanObservationsView(workbench.observations(), context.research(), desk.environment().clock(), context.worker(), desk.data()::instrument);
        setId("plan-details");

        FlowPane row = new FlowPane(2, 2);
        row.setId("plan-pages");
        for (Page page : Page.values()) {
            ToggleButton word = new ToggleButton(page.label);
            word.setId("plan-page-" + page.name().toLowerCase(Locale.ROOT));
            word.getStyleClass().setAll("plan-page");
            word.setTooltip(PlanPriceField.tip(page.purpose));
            word.setOnAction(event -> turn(page));
            words.put(page, word);
            row.getChildren().add(word);
        }
        shown.setAlignment(javafx.geometry.Pos.TOP_LEFT);
        getChildren().addAll(row, shown);

        venue.setId("plan-venue-chip");
        venue.setItems(this::venues);
        salePage = new VBox(6, venue, sale);
        reasons.setId("plan-reasons");
        reasons.widthProperty().addListener((observable, before, width) -> arrange(width.doubleValue() >= TWO_COLUMNS));
        arrange(false);
        for (TextInputControl field : List.of(invalidation, counter, overreaction, assumption, regime, deviation)) {
            field.textProperty().addListener((observable, before, after) -> {
                if (!filling) onReasoning.accept(reasoning());
            });
        }
        for (TextInputControl field : List.of(source, published)) {
            field.textProperty().addListener((observable, before, after) -> {
                if (!filling) onSource.accept(source.getText(), publishedAt());
            });
        }
        buying.setId("plan-buy-signal");
        buying.setItems(this::buySignals);
        selling.setId("plan-sale-signals");
        selling.setItems(this::saleSignals);
        for (ValueChip chip : List.of(buying, selling)) {
            chip.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            chip.setMaxWidth(Double.MAX_VALUE);
            chip.setMinWidth(0);
        }
        history.setId("plan-history");
        history.fixedCellSizeProperty().bind(ThemeManager.get().row(24));
        history.fixedCellSizeProperty().addListener((observable, before, height) -> measureHistory());
        history.setCellFactory(view -> new VersionCell());
        history.setOnMouseClicked(event -> {
            PlanVersion version = history.getSelectionModel().getSelectedItem();
            if (version != null) onVersion.accept(version);
        });
        open = wanted;
        showPage();
    }

    private static TextArea area(String id, String prompt) {
        TextArea area = new TextArea();
        area.setId(id);
        area.setPromptText(prompt);
        area.setPrefRowCount(2);
        area.setWrapText(true);
        return area;
    }

    void setOnReasoning(Consumer<PlanDraft.Reasoning> handler) {
        onReasoning = handler;
    }

    void setOnSource(BiConsumer<String, Instant> handler) {
        onSource = handler;
    }

    /** @param handler hears the strategy the purchase rests on, {@code null} for none */
    void setOnBuySignal(Consumer<StrategySpec> handler) {
        onBuying = handler;
    }

    /** @param handler hears the strategies that tell when to sell */
    void setOnSaleSignals(Consumer<List<StrategySpec>> handler) {
        onSelling = handler;
    }

    /** @param handler hears which kept version is to be shown */
    void setOnVersion(Consumer<PlanVersion> handler) {
        onVersion = handler;
    }

    /** @param handler is called after the user has opened a page, so that it can be brought into sight */
    void setOnOpened(Runnable handler) {
        onOpened = handler;
    }

    ExitPlanView sale() {
        return sale;
    }

    EntrySizingView amount() {
        return amount;
    }

    PlanObservationsView observations() {
        return observations;
    }

    // ---- which page ----

    private void turn(Page page) {
        if (reason(page).isPresent()) {
            words.get(page).setSelected(false);
            return;
        }
        open = page == open ? null : page;
        // What has happened since is looked for again whenever somebody wants to see it.
        if (open == Page.OBSERVATIONS) observedFor = "";
        keepOpen.accept(open);
        showPage();
        fillPage();
        if (open != null) onOpened.run();
    }

    /** Opens a page as if its word had been clicked; one that is open stays open. */
    void turnTo(Page page) {
        if (page != open) turn(page);
    }

    private void showPage() {
        Page page = open == null || reason(open).isPresent() ? null : open;
        words.forEach((each, word) -> {
            word.setSelected(each == page);
            Optional<String> why = reason(each);
            word.pseudoClassStateChanged(UNAVAILABLE, why.isPresent());
            word.setTooltip(PlanPriceField.tip(why.orElse(each.purpose)));
        });
        Node node = page == null ? null : switch (page) {
            case REASONS -> reasons;
            case OBSERVATIONS -> observations;
            case SALE -> salePage;
            case AMOUNT -> amount;
            case HISTORY -> history;
        };
        if (node == null) shown.getChildren().clear();
        else if (!shown.getChildren().equals(List.of(node))) shown.getChildren().setAll(node);
        shown.setManaged(node != null);
        shown.setVisible(node != null);
    }

    /** Why a page has nothing to show; empty when it has. */
    private Optional<String> reason(Page page) {
        if (page == Page.REASONS) return Optional.empty();
        if (editor == null || editor.plan().isEmpty()) return Optional.of("Geht, sobald der Plan gespeichert ist.");
        return Optional.empty();
    }

    // ---- filling it ----

    void show(PlanEditor now) {
        editor = now;
        showPage();
        fillPage();
    }

    void clear() {
        editor = null;
        pricedFor = observedFor = "";
        showPage();
    }

    private void fillPage() {
        if (editor == null || open == null || reason(open).isPresent()) return;
        switch (open) {
            case REASONS -> fillReasons();
            case OBSERVATIONS -> observe();
            case SALE, AMOUNT -> price();
            case HISTORY -> fillHistory();
        }
    }

    private void fillReasons() {
        PlanDraft.Reasoning reasoning = editor.reasoning();
        filling = true;
        try {
            // Whoever is typing a blank at the end of a line keeps it.
            if (!reasoning().equals(reasoning)) {
                invalidation.setText(reasoning.invalidation());
                counter.setText(String.join("\n", reasoning.counterArguments()));
                overreaction.setText(reasoning.overreaction());
                assumption.setText(reasoning.assumption());
                regime.setText(reasoning.regime());
                deviation.setText(reasoning.chartDeviation());
            }
            if (!source.isFocused()) source.setText(editor.source());
            if (!published.isFocused()) published.setText(editor.publishedAt() == null ? "" : TradingText.date(editor.publishedAt().atZone(ZoneId.systemDefault()).toLocalDate()));
        } finally {
            filling = false;
        }
        for (TextInputControl field : List.of(invalidation, counter, overreaction, assumption, regime, deviation, source, published)) field.setEditable(!editor.readOnly());
        buying.setValue(editor.entryRule().map(this::name).orElse("Keines"));
        List<StrategySpec> exits = editor.exitRules();
        selling.setValue(exits.isEmpty() ? "Keines" : name(exits.get(0)) + (exits.size() > 1 ? " und " + (exits.size() - 1) + (exits.size() == 2 ? " weiteres" : " weitere") : ""));
        for (ValueChip chip : List.of(buying, selling)) chip.setDisable(editor.readOnly());
    }

    private String name(StrategySpec strategy) {
        return desk.strategies().definition(strategy.strategyId()).map(StrategyDefinition::name).orElse("Unbekannte Strategie");
    }

    private List<MenuItem> buySignals() {
        List<MenuItem> items = new ArrayList<>();
        if (editor == null || editor.readOnly()) return items;
        String now = editor.entryRule().map(StrategySpec::strategyId).orElse("");
        items.add(signal("Keines", now.isEmpty(), () -> onBuying.accept(null)));
        for (StrategyDefinition strategy : desk.strategies().catalog()) {
            if (strategy.kind() != StrategyDefinition.Kind.ENTRY) continue;
            items.add(signal(strategy.name(), strategy.id().equals(now), () -> desk.strategies().defaults(strategy.id()).ifPresent(onBuying)));
        }
        return items;
    }

    private List<MenuItem> saleSignals() {
        List<MenuItem> items = new ArrayList<>();
        if (editor == null || editor.readOnly()) return items;
        List<StrategySpec> now = editor.exitRules();
        items.add(signal("Keines", now.isEmpty(), () -> onSelling.accept(List.of())));
        for (StrategyDefinition strategy : desk.strategies().catalog()) {
            if (strategy.kind() != StrategyDefinition.Kind.EXIT) continue;
            boolean chosen = now.stream().anyMatch(rule -> rule.strategyId().equals(strategy.id()));
            items.add(signal(strategy.name(), chosen, () -> {
                List<StrategySpec> next = new ArrayList<>(now);
                if (chosen) next.removeIf(rule -> rule.strategyId().equals(strategy.id()));
                else desk.strategies().defaults(strategy.id()).ifPresent(next::add);
                onSelling.accept(next);
            }));
        }
        return items;
    }

    private static MenuItem signal(String name, boolean chosen, Runnable take) {
        CheckMenuItem item = new CheckMenuItem(name);
        item.setMnemonicParsing(false);
        item.setSelected(chosen);
        item.setOnAction(event -> take.run());
        return item;
    }

    private PlanDraft.Reasoning reasoning() {
        return new PlanDraft.Reasoning(overreaction.getText(), assumption.getText(), invalidation.getText(), Arrays.asList(counter.getText().split("\\R")), regime.getText(),
                deviation.getText());
    }

    private Instant publishedAt() {
        return TradingText.parseDate(published.getText()).map(day -> day.atStartOfDay(ZoneId.systemDefault()).toInstant()).orElse(null);
    }

    private void arrange(boolean two) {
        if (wide != null && wide == two) return;
        wide = two;
        reasons.getChildren().clear();
        reasons.getColumnConstraints().clear();
        ColumnConstraints names = new ColumnConstraints();
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        fields.setFillWidth(true);
        reasons.getColumnConstraints().addAll(names, fields);
        if (two) {
            ColumnConstraints others = new ColumnConstraints(), moreFields = new ColumnConstraints();
            fields.setPercentWidth(36);
            moreFields.setPercentWidth(36);
            reasons.getColumnConstraints().addAll(others, moreFields);
        }
        int place = 0;
        for (Map.Entry<String, Node> entry : List.<Map.Entry<String, Node>>of(Map.entry("Widerlegt, wenn", invalidation), Map.entry("Was dagegen spricht", counter),
                Map.entry("Übertrieben, weil", overreaction), Map.entry("Bleibt richtig", assumption), Map.entry("Marktumfeld", regime), Map.entry("Chart widerspricht", deviation),
                Map.entry("Kaufsignal", buying), Map.entry("Verkaufssignale", selling), Map.entry("Quelle", source), Map.entry("Veröffentlicht am", published))) {
            Label name = new Label(entry.getKey());
            name.getStyleClass().add("kv-key");
            name.setMinWidth(Region.USE_PREF_SIZE);
            name.setLabelFor(entry.getValue());
            int row = two ? place / 2 : place, column = two ? place % 2 * 2 : 0;
            reasons.add(name, column, row);
            reasons.add(entry.getValue(), column + 1, row);
            GridPane.setValignment(name, entry.getValue() instanceof TextArea ? javafx.geometry.VPos.TOP : javafx.geometry.VPos.CENTER);
            place++;
        }
    }

    private void observe() {
        TradePlan plan = editor.plan().orElseThrow();
        String about = plan.id().value() + "|" + editor.version().map(PlanVersion::number).orElse(0);
        if (about.equals(observedFor)) return;
        observedFor = about;
        observations.show(plan, editor.basis().share(), !editor.readOnly());
    }

    private void fillHistory() {
        List<PlanVersion> versions = new ArrayList<>(editor.plan().orElseThrow().versions());
        java.util.Collections.reverse(versions);
        if (!history.getItems().equals(versions)) history.getItems().setAll(versions);
        measureHistory();
        history.refresh();
    }

    private void measureHistory() {
        double height = Math.min(8, history.getItems().size()) * history.getFixedCellSize() + 4;
        history.setPrefHeight(height);
        history.setMinHeight(Math.min(height, 52));
        history.setMaxHeight(height);
    }

    private final class VersionCell extends ListCell<PlanVersion> {
        @Override protected void updateItem(PlanVersion version, boolean empty) {
            super.updateItem(version, empty);
            boolean current = !empty && version != null && editor != null && editor.version().map(now -> now.number() == version.number()).orElse(false);
            pseudoClassStateChanged(SHOWN, current);
            if (empty || version == null) {
                setText(null);
                setTooltip(null);
                return;
            }
            String what = version.reason().isBlank() ? "Plan angelegt" : version.reason();
            setText(STAMP.format(version.createdAt().atZone(ZoneId.systemDefault())) + "   " + what);
            setTooltip(PlanPriceField.tip(what));
        }
    }

    // ---- what needs a venue and its fees ----

    /** Look up where the product is traded and what that costs; once for each product. */
    private void price() {
        PlanVersion version = editor.version().orElseThrow();
        TradePlan plan = editor.plan().orElseThrow();
        Instrument share = editor.basis().share();
        Listing home = editor.basis().listing();
        InstrumentRef reference = version.product().orElse(plan.underlyingInstrument());
        boolean own = !reference.sameInstrument(plan.underlyingInstrument());
        Optional<DerivativeTerms> terms = version.productTerms();
        String about = plan.id().value() + "|" + version.number() + "|" + reference.key();
        if (about.equals(pricedFor)) {
            // What a piece costs is often known only a moment after the page was opened.
            sale.suggest(suggestion());
            return;
        }
        pricedFor = about;
        venue.setVisible(false);
        venue.setManaged(false);
        async.run(() -> {
            Optional<Instrument> found = desk.data().instrument(reference);
            List<Listing> listings = new ArrayList<>(desk.data().listings(reference));
            if (listings.isEmpty() && !own) listings.add(home);
            String issuer = terms.map(DerivativeTerms::issuer).filter(text -> text != null && !text.isEmpty())
                    .orElse(found.map(Instrument::issuer).filter(text -> !text.isEmpty()).orElse(own ? "" : share.issuer()));
            return new Priced(reference, listings, issuer, ProductGroups.of(terms.orElse(null), found.orElse(own ? null : share)),
                    found.map(Instrument::id).orElse(reference.instrumentId()));
        }, ready -> {
            priced = ready;
            listing = ready.listings().stream().filter(candidate -> Objects.equals(candidate, listing)).findFirst().orElse(ready.listings().stream().findFirst().orElse(null));
            fees(plan);
        }, failure -> {
            pricedFor = "";
            sale.show(null, null, "");
            amount.show(null, null);
        });
    }

    private void fees(TradePlan plan) {
        venue.setVisible(priced.listings().size() > 1);
        venue.setManaged(priced.listings().size() > 1);
        if (listing == null) {
            sale.show(null, null, "");
            amount.show(null, null);
            return;
        }
        Priced ready = priced;
        Listing place = listing;
        venue.setValue(place.venue());
        sale.setVenues(ready.listings());
        String key = plan.id().value() + "|" + ready.reference().key() + "|" + place.exchangeId();
        async.run(() -> desk.data().priceGrid(place), grid -> show(plan, ready, place, key, grid), failure -> show(plan, ready, place, key, PriceGrid.unknown()));
    }

    private void show(TradePlan plan, Priced ready, Listing place, String key, PriceGrid grid) {
        ExitPlanModel.Product product = new ExitPlanModel.Product(place, ready.issuer(), ready.group(), grid);
        amount.show(plan, product);
        sale.show(product, key, ready.instrumentId(), suggestion());
    }

    /** What the plan itself buys, and what a piece of it is worth at the target and at the stop. */
    private ExitPlanView.Suggestion suggestion() {
        PlanOutlook outlook = editor == null ? null : editor.outlook().filter(result -> !result.none()).orElse(null);
        if (outlook == null) return null;
        // The fees of the plan are those of buying and selling together.
        return new ExitPlanView.Suggestion(outlook.quantity(), cents(outlook.buy()), cents(outlook.costs().amount().divide(BigDecimal.TWO, 4, RoundingMode.HALF_UP)),
                cents(outlook.atTarget()), cents(outlook.atStop()));
    }

    private static BigDecimal cents(BigDecimal value) {
        return value == null || value.signum() <= 0 ? null : value.setScale(value.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
    }

    /** The instrument of the product as the broker knows it; empty until it was looked up. */
    Optional<String> instrumentId() {
        return Optional.ofNullable(priced).map(Priced::instrumentId).filter(id -> !id.isEmpty());
    }

    private List<MenuItem> venues() {
        List<MenuItem> items = new ArrayList<>();
        if (priced == null || editor == null || editor.plan().isEmpty()) return items;
        for (Listing place : priced.listings()) {
            MenuItem item = new MenuItem(place.venue());
            item.setOnAction(event -> {
                listing = place;
                editor.plan().ifPresent(this::fees);
            });
            items.add(item);
        }
        return items;
    }

    /** Whether the page is open right now. */
    boolean shows(Page page) {
        return open == page && reason(page).isEmpty();
    }

    @Override public void close() {
        async.close();
        sale.close();
        amount.close();
        observations.close();
    }
}
