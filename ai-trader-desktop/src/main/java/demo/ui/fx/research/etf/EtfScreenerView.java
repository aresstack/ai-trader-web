package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfOrderCostPreview;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.setup.access.AccessHint;
import demo.ui.fx.setup.access.BrokerAccess;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.Toolbar;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import com.aresstack.aitrader.domain.trading.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.HashMap;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * The ETF screener: a profile or a direct search at the top, the share classes found with their
 * relation to the profile in the upper table, and for the selected share class every tradable
 * variant with ask, bid, quantity for the budget and the costs up to the exit in the lower table.
 * Direct hits, unverified products and deviating alternatives are marked apart. The view reads by
 * itself once the broker is connected and places no order.
 */
final class EtfScreenerView extends BorderPane {
    private static final String ANY = "egal";

    private final EtfWorkbench bench;
    private final Executor worker;
    private final BooleanSupplier connected;
    private final BiConsumer<Instrument, Listing> openChart;

    private final CompactComboBox<EtfProfile> profiles = new CompactComboBox<>(EtfProfile::name);
    private final SearchField search = new SearchField("ETF bei comdirect suchen: Name, ISIN oder WKN");
    private final CompactComboBox<String> ucits = choice("UCITS " + ANY, "nur UCITS");
    private final CompactComboBox<String> distribution = choice("Ausschüttung " + ANY, "thesaurierend", "ausschüttend");
    private final CompactComboBox<String> hedging = choice("Absicherung " + ANY, "ohne Absicherung", "währungsgesichert");
    private final CompactComboBox<String> replication = choice("Replikation " + ANY, "physisch", "synthetisch");
    private final TextField maxCosts = field("max. Kosten %", 92, "Höchste laufende Kosten in Prozent pro Jahr; leer für keine Vorgabe");
    private final TextField minVolume = field("min. Fondsvol. Mio.", 138,
            "Kleinstes Fondsvolumen in Millionen, z. B. 500 oder 500 USD; ohne Währung gilt die Budgetwährung. Leer für keine Vorgabe");
    private final TextField minTurnover = field("min. Umsatz Stück", 128, "Kleinster durchschnittlicher Tagesumsatz in Stück; leer für keine Vorgabe");
    private final TextField budget = field("Budget", 80, "Gesamtbudget einschließlich Kaufkosten");
    private final TextField targets = field("10; 50", 80, "Gewünschte Gewinne nach Handelskosten, vor Steuern, durch Semikolon getrennt");
    private final TextField depotModel = field("Depotmodell", 100, "Depotmodell, wie die Preisliste es nennt; leer, wenn nicht angegeben");
    private final TextField manualPurchase = field("laut Preisliste", 95, "Kaufkosten von Hand vorgeben; leer für Preisliste und Aktion");
    private final TextField manualSale = field("laut Preisliste", 95, "Verkaufskosten von Hand vorgeben; leer für die Preisliste");
    private final TableView<EtfScreening.Row> results = new TableView<>();
    private final TableView<EtfVariants.Variant> variants = new TableView<>();
    private final Label sources = new Label();
    private final Label variantTitle = new Label("Handelbare Varianten");
    private final Label detail = new Label();
    private final SimpleStringProperty title = new SimpleStringProperty("ETF-Screener");

    private EtfScreening screening;
    private EtfProduct selected;
    private List<EtfVariants.Variant> loaded = List.of();
    private long runVersion;
    private long variantVersion;
    private boolean applying;
    private boolean closed;
    /** Answers of the broker's cost preview by listing, quantity and ask; forgotten with the product. */
    private final Map<String, EtfOrderCostPreview.Answer> previews = new ConcurrentHashMap<>();
    private final Set<String> previewsAsked = ConcurrentHashMap.newKeySet();

    /**
     * @param connected whether the broker can be asked right now
     * @param openChart opens a chart for an instrument, on the given listing when one is passed
     */
    EtfScreenerView(EtfWorkbench bench, Executor worker, BooleanSupplier connected, BiConsumer<Instrument, Listing> openChart) {
        this.bench = bench;
        this.worker = worker;
        this.connected = connected;
        this.openChart = openChart;
        setId("etf-screener");
        getStyleClass().add("etf-screener");

        profiles.setId("etf-profile");
        search.setId("etf-search");
        results.setId("etf-results");
        results.setAccessibleText("Treffer");
        variants.setId("etf-variants");
        variants.setAccessibleText("Handelsplätze des gewählten ETF");
        sources.setId("etf-sources");
        detail.setId("etf-detail");
        maxCosts.setId("etf-max-costs");
        minVolume.setId("etf-min-volume");
        minTurnover.setId("etf-min-turnover");
        budget.setId("etf-budget");
        targets.setId("etf-targets");
        depotModel.setId("etf-depot");
        manualPurchase.setId("etf-manual-purchase");
        manualSale.setId("etf-manual-sale");

        IconButton reload = new IconButton(Icons.REFRESH, "Neu suchen und Kurse neu lesen");
        AdvisorMay.press(reload).setOnAction(event -> refresh());
        profiles.setAccessibleText("Profil");
        ucits.setAccessibleText("UCITS");
        distribution.setAccessibleText("Ausschüttung");
        hedging.setAccessibleText("Währungsabsicherung");
        replication.setAccessibleText("Replikation");
        search.setPrefWidth(250);
        Toolbar first = new Toolbar(profiles, search, ucits, distribution, hedging, replication, maxCosts, minVolume, minTurnover, reload).grow(search);
        Toolbar second = new Toolbar(caption("Budget"), budget, caption("Gewinnziele"), targets, caption("Depotmodell"), depotModel,
                caption("Kaufkosten"), manualPurchase, caption("Verkaufskosten"), manualSale);
        setTop(new VBox(first, second, AccessHint.of(BrokerAccess.ID, "Der Screener sucht bei comdirect. Nach der Anmeldung beginnt er von selbst.")));

        configureResults();
        configureVariants();
        variantTitle.getStyleClass().add("caption");
        variantTitle.setPadding(new Insets(4, 6, 2, 6));
        detail.getStyleClass().add("etf-detail");
        detail.setWrapText(true);
        detail.setPadding(new Insets(4, 6, 4, 6));
        detail.setMaxWidth(Double.MAX_VALUE);
        BorderPane lower = new BorderPane(variants);
        lower.setTop(variantTitle);
        lower.setBottom(detail);
        SplitPane split = new SplitPane(results, lower);
        split.setOrientation(Orientation.VERTICAL);
        split.setDividerPositions(0.5);
        setCenter(split);
        sources.getStyleClass().add("panel-status");
        sources.setMaxWidth(Double.MAX_VALUE);
        setBottom(sources);

        loadSettings();
        wire();
        if (connected.getAsBoolean()) run();
    }

    SimpleStringProperty titleProperty() {
        return title;
    }

    /** Panel menu: table import, the provider's page, promotions and profiles. */
    List<MenuItem> options() {
        MenuItem paste = new MenuItem("Tabelle einfügen (" + bench.reader().provider() + ") …");
        paste.setOnAction(event -> importDialog());
        MenuItem open = new MenuItem(bench.reader().provider() + "-ETF-Screener im Browser öffnen");
        open.setDisable(bench.reader().link().isEmpty());
        open.setOnAction(event -> browse(bench.reader().link()));
        MenuItem special = new MenuItem("ETF-Aktion für gewähltes Produkt eintragen …");
        special.setDisable(selected == null || selected.isin().isEmpty());
        special.setOnAction(event -> specialDialog());
        MenuItem removeSpecial = new MenuItem("ETF-Aktion des gewählten Produkts entfernen");
        removeSpecial.setDisable(selected == null || bench.files().specials().stream().noneMatch(entry -> entry.includes(selected.isin())));
        removeSpecial.setOnAction(event -> {
            bench.removeSpecials(selected.isin());
            reprice();
        });
        MenuItem save = new MenuItem("Aktuelle Filter als Profil speichern …");
        save.setOnAction(event -> saveProfileDialog());
        MenuItem delete = new MenuItem("Gewähltes Profil löschen");
        delete.setDisable(profiles.getItems().size() < 2);
        delete.setOnAction(event -> {
            EtfProfile current = profiles.getValue();
            if (current == null) return;
            bench.deleteProfile(current.id());
            fillProfiles(null);
        });
        return List.of(paste, open, special, removeSpecial, save, delete);
    }

    /** Search again and read the quotes again. */
    void refresh() {
        run();
    }

    /** Called when the broker connection changes. */
    void connectionChanged() {
        if (closed) return;
        if (connected.getAsBoolean() && screening == null) run();
    }

    void close() {
        closed = true;
    }

    // ── Settings and wiring ────────────────────────────────────

    private void loadSettings() {
        applying = true;
        try {
            EtfFiles.Settings settings = bench.files().settings();
            budget.setText(settings.budget());
            targets.setText(String.join("; ", settings.targets()));
            depotModel.setText(settings.depotModel());
            manualPurchase.setText(settings.manualPurchaseFee());
            manualSale.setText(settings.manualSaleFee());
            fillProfiles(settings.activeProfile());
        } finally {
            applying = false;
        }
    }

    private void fillProfiles(String wanted) {
        boolean was = applying;
        applying = true;
        try {
            List<EtfProfile> all = bench.profiles();
            profiles.getItems().setAll(all);
            EtfProfile chosen = all.stream().filter(profile -> profile.id().equals(wanted)).findFirst().orElse(all.get(0));
            profiles.setValue(chosen);
            showFilter(chosen.filter());
        } finally {
            applying = was;
        }
        if (!was && connected.getAsBoolean()) run();
    }

    private void showFilter(EtfFilter filter) {
        ucits.getSelectionModel().select(filter.ucits() == EtfProduct.Ucits.YES ? 1 : 0);
        distribution.getSelectionModel().select(filter.distribution() == null ? 0 : filter.distribution() == EtfProduct.Distribution.ACCUMULATING ? 1 : 2);
        hedging.getSelectionModel().select(filter.hedging() == null ? 0 : filter.hedging() == EtfProduct.Hedging.UNHEDGED ? 1 : 2);
        replication.getSelectionModel().select(filter.replication() == null ? 0 : filter.replication() == EtfProduct.Replication.SYNTHETIC ? 2 : 1);
        maxCosts.setText(filter.maxOngoingCharges() == null ? "" : filter.maxOngoingCharges().toPlainString().replace('.', ','));
        minVolume.setText(filter.minFundVolume() == null ? "" : EtfText.millions(filter.minFundVolume()));
        minTurnover.setText(filter.minAverageVolume() == null ? "" : EtfText.quantity(filter.minAverageVolume()));
    }

    /** The profile's filter with what the filter controls say. */
    private EtfFilter filter(EtfFilter base) {
        BigDecimal costs = EtfText.number(maxCosts.getText());
        BigDecimal turnover = EtfText.number(minTurnover.getText());
        return base.withUcits(ucits.getSelectionModel().getSelectedIndex() == 1 ? EtfProduct.Ucits.YES : null)
                .withDistribution(switch (distribution.getSelectionModel().getSelectedIndex()) {
                    case 1 -> EtfProduct.Distribution.ACCUMULATING;
                    case 2 -> EtfProduct.Distribution.DISTRIBUTING;
                    default -> null;
                })
                .withHedging(switch (hedging.getSelectionModel().getSelectedIndex()) {
                    case 1 -> EtfProduct.Hedging.UNHEDGED;
                    case 2 -> EtfProduct.Hedging.HEDGED;
                    default -> null;
                }, base.hedgeCurrency())
                .withReplication(switch (replication.getSelectionModel().getSelectedIndex()) {
                    case 1 -> EtfProduct.Replication.PHYSICAL;
                    case 2 -> EtfProduct.Replication.SYNTHETIC;
                    default -> null;
                })
                .withMaxOngoingCharges(costs == null || costs.signum() <= 0 ? null : costs)
                .withMinFundVolume(EtfText.millions(minVolume.getText(), bench.files().settings().currency()))
                .withMinAverageVolume(turnover == null || turnover.signum() <= 0 ? null : turnover);
    }

    private void wire() {
        profiles.valueProperty().addListener((property, was, value) -> {
            if (applying || value == null) return;
            applying = true;
            try {
                showFilter(value.filter());
                search.setText("");
            } finally {
                applying = false;
            }
            savePlan();
            run();
        });
        for (CompactComboBox<String> box : List.of(ucits, distribution, hedging, replication)) {
            box.valueProperty().addListener((property, was, value) -> {
                if (!applying) run();
            });
        }
        for (TextField field : List.of(maxCosts, minVolume, minTurnover)) field.setOnAction(event -> run());
        search.textField().setOnAction(event -> run());
        for (TextField field : List.of(budget, targets, depotModel, manualPurchase, manualSale)) {
            field.setOnAction(event -> planChanged());
            field.focusedProperty().addListener((property, was, focused) -> {
                if (!focused) planChanged();
            });
        }
        results.getSelectionModel().selectedItemProperty().addListener((property, was, row) -> {
            if (!applying) select(row == null ? null : row.product());
        });
        variants.getSelectionModel().selectedItemProperty().addListener((property, was, variant) -> showDetail(variant));
    }

    private void planChanged() {
        if (applying) return;
        EtfFiles.Settings before = bench.files().settings();
        savePlan();
        if (!before.equals(bench.files().settings())) reprice();
    }

    private void savePlan() {
        EtfFiles.Settings old = bench.files().settings();
        List<String> wanted = Arrays.stream(targets.getText().split("[;\\s]+")).map(String::strip).filter(text -> !text.isEmpty()).toList();
        EtfProfile profile = profiles.getValue();
        bench.files().saveSettings(new EtfFiles.Settings(budget.getText().strip(), old.currency(), wanted, old.broker(), depotModel.getText().strip(),
                manualPurchase.getText().strip(), manualSale.getText().strip(), profile == null ? old.activeProfile() : profile.id()));
    }

    // ── Screening ──────────────────────────────────────────────

    private EtfProfile effectiveProfile() {
        String text = search.getText() == null ? "" : search.getText().strip();
        EtfProfile base = profiles.getValue() == null ? EtfProfile.msciWorld() : profiles.getValue();
        if (!text.isEmpty()) return EtfProfile.adHoc(text).withFilter(filter(EtfFilter.any()));
        return base.withFilter(filter(base.filter()));
    }

    private void run() {
        if (closed) return;
        EtfProfile profile = effectiveProfile();
        long request = ++runVersion;
        status("Suche „" + profile.name() + "“ läuft …");
        worker.execute(() -> {
            EtfScreening result;
            try {
                result = bench.screener().run(profile);
            } catch (RuntimeException failure) {
                String reason = failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage();
                Platform.runLater(() -> {
                    if (!closed && request == runVersion) status(reason);
                });
                return;
            }
            Platform.runLater(() -> {
                if (closed || request != runVersion) return;
                show(result, false);
                if (bench.screener().incomplete(result)) complete(result, request);
            });
        });
    }

    /** Read the missing master data of the shown share classes in the background and show the hits again with them. */
    private void complete(EtfScreening shown, long request) {
        status(sourceLine(shown) + " · Stammdaten werden gelesen …");
        worker.execute(() -> {
            EtfScreening completed;
            try {
                completed = bench.screener().complete(shown);
            } catch (RuntimeException failure) {
                return;
            }
            Platform.runLater(() -> {
                if (!closed && request == runVersion) show(completed, true);
            });
        });
    }

    /**
     * @param keepQuotes only the automatic master data completion keeps the loaded quotes of the share class
     *                   that stays selected; a run the user asked for reads them again
     */
    private void show(EtfScreening result, boolean keepQuotes) {
        screening = result;
        results.setPlaceholder(new Label("Keine ETFs gefunden."));
        String keep = selected == null ? null : selected.key();
        List<EtfScreening.Row> ordered = new ArrayList<>(result.rows());
        // Direct hits first, deviating alternatives last; within a group the sources' order stays.
        ordered.sort(Comparator.comparing(row -> row.match().grade()));
        applying = true;
        try {
            results.getItems().setAll(ordered);
            EtfScreening.Row again = ordered.stream().filter(row -> row.product().key().equals(keep)).findFirst()
                    .orElse(ordered.stream().filter(row -> row.product().instrument().isPresent()).findFirst().orElse(null));
            if (again != null) results.getSelectionModel().select(again);
            else results.getSelectionModel().clearSelection();
        } finally {
            applying = false;
        }
        title.set("ETF-Screener · " + result.profile().name());
        status(sourceLine(result));
        EtfScreening.Row row = results.getSelectionModel().getSelectedItem();
        if (keepQuotes && row != null && row.product().key().equals(keep) && !loaded.isEmpty()) {
            // The same share class with more stated values: the quotes stay, only the description changes.
            selected = row.product();
            showDetail(variants.getSelectionModel().getSelectedItem());
        } else {
            select(row == null ? null : row.product());
        }
    }

    private String sourceLine(EtfScreening result) {
        List<String> parts = new ArrayList<>();
        parts.add(result.rows(EtfMatch.Grade.DIRECT).size() + " direkte Treffer, " + result.rows(EtfMatch.Grade.UNVERIFIED).size()
                + " ungeprüft, " + result.rows(EtfMatch.Grade.ALTERNATIVE).size() + " abweichend");
        for (EtfScreening.SourceReport report : result.sources()) {
            String text = switch (report.status()) {
                case CURRENT -> report.hits() + " Treffer, Stand " + EtfText.stamp(report.asOf().orElse(null));
                case LAST_VALID -> "letzter gültiger Stand " + EtfText.stamp(report.asOf().orElse(null)) + " (" + report.note() + ")";
                case FAILED -> "nicht verfügbar (" + report.note() + ")";
                case NOT_CONNECTED -> report.note();
            };
            if (report.status() == EtfScreening.SourceStatus.CURRENT && !report.note().isEmpty()) text += " (" + report.note() + ")";
            parts.add(report.source() + " [" + report.access().label() + "]: " + text);
        }
        if (!bench.tariffVerified()) parts.add("Ohne Preisliste bleiben die regulären Gebühren offen");
        return String.join(" · ", parts);
    }

    // ── Variants ───────────────────────────────────────────────

    private void select(EtfProduct product) {
        selected = product;
        previews.clear();
        previewsAsked.clear();
        long request = ++variantVersion;
        loaded = List.of();
        variants.getItems().clear();
        detail.setText("");
        if (product == null) {
            variantTitle.setText("Handelbare Varianten");
            return;
        }
        variantTitle.setText("Handelbare Varianten · " + product.name() + (product.isin().isEmpty() ? "" : " · " + product.isin()));
        if (product.instrument().isEmpty()) {
            detail.setText("Bei comdirect nicht gefunden: keine Kurse und keine Kostenrechnung. Das Produkt wird nicht durch ein ähnliches ersetzt.");
            return;
        }
        detail.setText("Kurse aller Handelsplätze werden gelesen …");
        EtfVariants.Plan plan = bench.plan();
        worker.execute(() -> {
            List<EtfVariants.Variant> rows;
            String failure = null;
            try {
                rows = bench.variants().load(product, plan);
            } catch (RuntimeException failed) {
                rows = List.of();
                failure = failed.getMessage() == null ? "Kurse nicht verfügbar." : failed.getMessage();
            }
            List<EtfVariants.Variant> delivered = rows;
            String reason = failure;
            Platform.runLater(() -> {
                if (closed || request != variantVersion) return;
                loaded = delivered;
                showVariants(delivered);
                if (reason != null) detail.setText(reason);
            });
        });
    }

    private void reprice() {
        if (selected == null || loaded.isEmpty()) return;
        long request = ++variantVersion;
        EtfProduct product = selected;
        List<EtfVariants.Variant> current = loaded;
        EtfVariants.Plan plan = bench.plan();
        worker.execute(() -> {
            List<EtfVariants.Variant> rows = bench.variants().reprice(product, current, plan);
            Map<String, Money> known = knownPreviews(rows);
            if (!known.isEmpty()) rows = bench.variants().reprice(product, current, plan, known);
            List<EtfVariants.Variant> priced = rows;
            Platform.runLater(() -> {
                if (closed || request != variantVersion) return;
                loaded = priced;
                showVariants(priced);
            });
        });
    }

    // ── Broker cost preview ────────────────────────────────────

    private static String previewKey(EtfVariants.Variant variant) {
        EtfCostComparison costs = variant.costs().orElse(null);
        if (costs == null || costs.quantity().signum() <= 0 || variant.ask().isEmpty()) return null;
        return variant.listing().id().value() + "|" + costs.quantity().toPlainString() + "|" + variant.ask().get().toPlainString();
    }

    /** Purchase costs the broker's preview named for exactly these quantities and asks, by listing id. */
    private Map<String, Money> knownPreviews(List<EtfVariants.Variant> rows) {
        Map<String, Money> known = new HashMap<>();
        for (EtfVariants.Variant row : rows) {
            String key = previewKey(row);
            EtfOrderCostPreview.Answer answer = key == null ? null : previews.get(key);
            if (answer != null && answer.available()) known.put(row.listing().id().value(), answer.purchaseCosts().get());
        }
        return known;
    }

    /** Ask the broker's non-binding cost preview once per variant, quantity and ask; nothing is ordered. */
    private void requestPreview(EtfVariants.Variant variant) {
        String key = previewKey(variant);
        if (key == null || !previewsAsked.add(key)) return;
        long request = variantVersion;
        BigDecimal quantity = variant.costs().get().quantity();
        BigDecimal ask = variant.ask().get();
        worker.execute(() -> {
            EtfOrderCostPreview.Answer answer = bench.preview().purchase(variant.listing(), quantity, ask);
            Platform.runLater(() -> {
                if (closed || request != variantVersion) return;
                previews.put(key, answer);
                if (answer.available()) reprice();
                else showDetail(variants.getSelectionModel().getSelectedItem());
            });
        });
    }

    private void showVariants(List<EtfVariants.Variant> rows) {
        Listing keep = variants.getSelectionModel().getSelectedItem() == null ? null : variants.getSelectionModel().getSelectedItem().listing();
        rebuildTargetColumns();
        variants.getItems().setAll(rows);
        EtfVariants.Variant again = rows.stream().filter(row -> keep != null && row.listing().id().equals(keep.id())).findFirst()
                .orElse(rows.stream().filter(row -> row.costs().isPresent()).findFirst().orElse(rows.isEmpty() ? null : rows.get(0)));
        if (again != null) variants.getSelectionModel().select(again);
        showDetail(again);
        if (rows.isEmpty()) detail.setText("comdirect nennt für dieses Produkt keinen Handelsplatz.");
    }

    private void showDetail(EtfVariants.Variant variant) {
        if (variant == null) return;
        List<String> lines = new ArrayList<>();
        if (variant.costs().isEmpty()) {
            lines.add(variant.listing().venue() + ": " + variant.note());
        } else {
            EtfCostComparison costs = variant.costs().get();
            lines.add(variant.listing().venue() + ": Kauf " + EtfText.fee(costs.purchaseFee()) + " (" + costs.purchaseFee().status().label()
                    + "), Verkauf " + EtfText.fee(costs.saleFeeNow()) + " (" + costs.saleFeeNow().status().label() + "). "
                    + "Ergebnis = Stück × (Geld − Brief) − Kaufkosten − Verkaufskosten, vor Steuern; die Spanne steckt in den beiden Kursen.");
            if (costs.purchasePromotion().special().isPresent()) lines.add("Kauf: " + costs.purchasePromotion().summary() + ".");
            if (costs.salePromotion().special().isPresent()) lines.add("Verkauf: " + costs.salePromotion().summary() + ".");
            for (Finding finding : costs.findings()) lines.add(finding.message());
            if (costs.gridVerified()) lines.add("Nötige Kurse liegen auf dem Preisraster des Handelsplatzes.");
            String key = previewKey(variant);
            EtfOrderCostPreview.Answer answer = key == null ? null : previews.get(key);
            if (answer != null && answer.available()) {
                lines.add("Orderkostenvorschau des Brokers (unverbindlich): " + EtfText.money(answer.purchaseCosts().get()) + " Kaufkosten für "
                        + EtfText.quantity(costs.quantity()) + " Stück.");
            } else if (answer != null) {
                lines.add(answer.note());
            } else {
                requestPreview(variant);
            }
        }
        if (selected != null && !selected.provenance().isEmpty()) {
            lines.add("Herkunft der Angaben: " + String.join(", ", selected.provenance().entrySet().stream()
                    .map(entry -> entry.getKey() + " aus " + entry.getValue()).toList()) + ".");
        }
        detail.setText(String.join("\n", lines));
    }

    // ── Tables ─────────────────────────────────────────────────

    private void configureResults() {
        // Before the first answer there is nothing to say about hits.
        results.setPlaceholder(new Label());
        results.getColumns().add(column("Treffer", 120, (EtfScreening.Row row) -> row.match().grade().label()));
        results.getColumns().add(column("Name", 280, row -> row.product().name()));
        results.getColumns().add(column("ISIN", 110, row -> row.product().isin().isEmpty() ? row.product().ticker() : row.product().isin()));
        results.getColumns().add(column("WKN", 64, row -> row.product().wkn()));
        results.getColumns().add(column("Index", 150, row -> row.product().index().display()));
        results.getColumns().add(column("Anteilsklasse", 170, row -> row.product().shareClass()));
        results.getColumns().add(column("UCITS", 70, row -> row.product().ucits().label()));
        results.getColumns().add(column("Replikation", 90, row -> row.product().replication().label()));
        results.getColumns().add(column("Lfd. Kosten", 80, row -> row.product().ongoingCharges() == null ? EtfText.OPEN
                : EtfText.amount(row.product().ongoingCharges()) + " %"));
        results.getColumns().add(column("Fondsvolumen", 110, row -> EtfText.assets(row.product().fundVolume())));
        results.getColumns().add(column("comdirect", 130, row -> row.tradability().label()));
        results.getColumns().add(column("Quelle", 110, row -> String.join(", ", row.product().sources())));
        results.getColumns().add(column("Hinweis", 260, row -> {
            List<String> notes = new ArrayList<>(row.match().reasons());
            if (!row.product().leverage().plain() && row.product().leverage() != EtfProduct.Leverage.UNKNOWN
                    && notes.stream().noneMatch(note -> note.contains(row.product().leverage().label()))) notes.add(row.product().leverage().label());
            return String.join("; ", notes);
        }));
        results.setRowFactory(table -> {
            TableRow<EtfScreening.Row> row = new TableRow<>() {
                @Override protected void updateItem(EtfScreening.Row item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().removeAll("etf-direct", "etf-unverified", "etf-alternative");
                    setTooltip(null);
                    if (empty || item == null) return;
                    getStyleClass().add(switch (item.match().grade()) {
                        case DIRECT -> "etf-direct";
                        case UNVERIFIED -> "etf-unverified";
                        case ALTERNATIVE -> "etf-alternative";
                    });
                    if (!item.match().reasons().isEmpty()) setTooltip(new Tooltip(item.match().grade().label() + ": " + item.match().explanation()));
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) row.getItem().product().instrument().ifPresent(instrument -> openChart.accept(instrument, null));
            });
            return row;
        });
    }

    private void configureVariants() {
        variants.setPlaceholder(new Label("Ein Produkt wählen, das comdirect handelt."));
        variants.setRowFactory(table -> {
            TableRow<EtfVariants.Variant> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty() && selected != null) {
                    selected.instrument().ifPresent(instrument -> openChart.accept(instrument, row.getItem().listing()));
                }
            });
            return row;
        });
        rebuildTargetColumns();
    }

    /** The fixed columns plus one per profit target of the plan. */
    private void rebuildTargetColumns() {
        List<BigDecimal> wanted = bench.plan().profitTargets();
        variants.getColumns().clear();
        variants.getColumns().add(column("Handelsplatz", 110, (EtfVariants.Variant row) -> row.listing().venue()));
        variants.getColumns().add(column("Währung", 60, row -> row.listing().currency()));
        variants.getColumns().add(right(column("Brief", 76, row -> EtfText.price(row.ask()))));
        variants.getColumns().add(right(column("Geld", 76, row -> EtfText.price(row.bid()))));
        variants.getColumns().add(column("Zeit", 84, row -> EtfText.time(row.quoteTime(), bench.clock().instant())));
        variants.getColumns().add(right(column("Spanne", 64, row -> EtfText.price(row.spread()))));
        variants.getColumns().add(right(column("Stück", 56, row -> costs(row, costs -> EtfText.quantity(costs.quantity())))));
        variants.getColumns().add(right(column("Kaufkosten", 96, row -> costs(row, costs -> EtfText.fee(costs.purchaseFee())))));
        variants.getColumns().add(right(column("Restbudget", 96, row -> costs(row, costs -> EtfText.money(costs.remainingBudget())))));
        variants.getColumns().add(right(column("Verkaufskosten", 104, row -> costs(row, costs -> EtfText.fee(costs.saleFeeNow())))));
        variants.getColumns().add(right(column("Sofort verkaufen", 112, row -> costs(row, costs -> EtfText.money(costs.immediateExit())))));
        variants.getColumns().add(right(column("Kostendeckung bei", 128, row -> costs(row, costs -> target(costs.breakEven())))));
        for (BigDecimal profit : wanted) {
            variants.getColumns().add(right(column("+" + EtfText.amount(profit) + " bei", 128, row -> costs(row, costs -> costs.targets().stream()
                    .filter(target -> target.profit().amount().compareTo(profit) == 0).findFirst().map(EtfScreenerView::target).orElse(EtfText.OPEN)))));
        }
        variants.getColumns().add(column("Aktion", 220, row -> costs(row, costs -> costs.purchasePromotion().special().isPresent()
                ? costs.purchasePromotion().summary() : "")));
        variants.getColumns().add(column("Kurs", 90, row -> row.costs().isEmpty() ? row.note() : row.quality()));
    }

    private static String costs(EtfVariants.Variant row, Function<EtfCostComparison, String> text) {
        return row.costs().map(text).orElse("–");
    }

    /** Needed bid with the rise from today's bid, e.g. "100,62 (+0,72 %)". */
    private static String target(EtfCostComparison.PriceTarget target) {
        if (target.bid().isEmpty()) return EtfText.OPEN;
        return EtfText.price(target.bid().get()) + target.moveFromBid().map(move -> " (" + EtfText.percent(move) + ")").orElse("");
    }

    private static <T> TableColumn<T, String> column(String name, double width, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        return column;
    }

    private static <T> TableColumn<T, String> right(TableColumn<T, String> column) {
        column.setStyle("-fx-alignment: CENTER-RIGHT;");
        column.setSortable(false);
        return column;
    }

    // ── Dialogs ────────────────────────────────────────────────

    private void importDialog() {
        Dialog<ButtonType> dialog = Dialogs.decorate(new Dialog<>());
        dialog.setTitle("ETF-Tabelle einfügen");
        TextArea area = new TextArea();
        area.setId("etf-import-text");
        area.setPromptText("Tabelle mit Kopfzeile aus dem " + bench.reader().provider() + "-ETF-Screener kopieren und hier einfügen");
        area.setPrefSize(640, 300);
        Label hint = new Label("AiTrader ruft die Seite nicht selbst ab. Die eingefügte Tabelle bleibt bis zum nächsten Einfügen stehen; "
                + "Spalten werden an ihrer Überschrift erkannt (Ticker oder ISIN, Name, Expense, AUM).");
        hint.setWrapText(true);
        hint.setMaxWidth(640);
        Label problem = new Label();
        problem.getStyleClass().add("price-down");
        problem.setWrapText(true);
        problem.setMaxWidth(640);
        dialog.getDialogPane().setContent(new VBox(8, hint, area, problem));
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            try {
                bench.importTable(area.getText());
            } catch (RuntimeException refused) {
                problem.setText(refused.getMessage());
                event.consume();
            }
        });
        if (dialog.showAndWait().filter(ButtonType.OK::equals).isPresent()) run();
    }

    private void specialDialog() {
        EtfProduct product = selected;
        if (product == null || product.isin().isEmpty()) return;
        EtfVariants.Variant variant = variants.getSelectionModel().getSelectedItem();
        Dialog<ButtonType> dialog = Dialogs.decorate(new Dialog<>());
        dialog.setTitle("ETF-Aktion eintragen");
        TextField label = new TextField("ETF-Aktion");
        TextField venues = new TextField(variant == null ? "" : variant.listing().venue());
        venues.setPromptText("Handelsplätze, durch Komma getrennt; leer für alle");
        TextField minimum = new TextField();
        minimum.setPromptText("Mindest-Ordervolumen in EUR; leer für keines");
        DatePicker until = new DatePicker();
        until.setPromptText("letzter Tag; leer für unbefristet");
        TextField excluded = new TextField();
        excluded.setPromptText("ausgeschlossene Depotmodelle, durch Komma getrennt");
        TextField fee = new TextField("0");
        TextField thirdParty = new TextField();
        thirdParty.setPromptText("leer, wenn die Bedingungen sie nicht nennen");
        CheckBox sale = new CheckBox("gilt auch für den Verkauf");
        TextField source = new TextField();
        source.setPromptText("wo die Bedingungen stehen");
        Label hint = new Label("Mit dem Eintrag bestätigen Sie, dass " + product.name() + " (" + product.isin()
                + ") laut den aktuellen Bedingungen teilnimmt. Die Aktion gilt für Einmalorders, nicht für Sparpläne.");
        hint.setWrapText(true);
        hint.setMaxWidth(460);
        Label problem = new Label();
        problem.getStyleClass().add("price-down");
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        int row = 0;
        grid.add(hint, 0, row++, 2, 1);
        for (Object[] line : new Object[][]{{"Bezeichnung", label}, {"Handelsplätze", venues}, {"Mindestvolumen", minimum}, {"Gilt bis", until},
                {"Nicht für Depotmodelle", excluded}, {"Kaufkosten unter der Aktion", fee}, {"Fremdkosten je Order", thirdParty},
                {"", sale}, {"Quelle", source}}) {
            grid.add(new Label((String) line[0]), 0, row);
            grid.add((javafx.scene.Node) line[1], 1, row++);
        }
        grid.add(problem, 0, row, 2, 1);
        dialog.getDialogPane().setContent(grid);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(ButtonType.OK).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            BigDecimal cost = EtfText.number(fee.getText());
            BigDecimal least = EtfText.number(minimum.getText());
            if (cost == null || cost.signum() < 0) {
                problem.setText("Bitte die Kaufkosten unter der Aktion als Zahl angeben.");
                event.consume();
                return;
            }
            if (!minimum.getText().isBlank() && least == null) {
                problem.setText("Das Mindestvolumen ist keine Zahl.");
                event.consume();
                return;
            }
            Set<OrderDraft.Side> sides = sale.isSelected() ? Set.of(OrderDraft.Side.BUY, OrderDraft.Side.SELL) : Set.of(OrderDraft.Side.BUY);
            LocalDate last = until.getValue();
            bench.saveSpecial(new EtfSpecial("special-" + product.isin().toLowerCase(Locale.ROOT), label.getText(), Set.of(product.isin()),
                    list(venues.getText()), sides, EtfSpecial.Execution.SINGLE_ORDER, least, least == null ? null : VolumeOperator.GTE,
                    bench.files().settings().currency(), null, last, Set.of(), list(excluded.getText()),
                    new FeeSchedule(cost, null, null, null), EtfText.number(thirdParty.getText()), source.getText(), bench.clock().instant()));
        });
        if (dialog.showAndWait().filter(ButtonType.OK::equals).isPresent()) reprice();
    }

    private void saveProfileDialog() {
        EtfProfile base = profiles.getValue() == null ? EtfProfile.msciWorld() : profiles.getValue();
        javafx.scene.control.TextInputDialog dialog = new javafx.scene.control.TextInputDialog(base.name());
        Dialogs.decorate(dialog);
        dialog.setTitle("Profil speichern");
        dialog.setHeaderText(null);
        dialog.setContentText("Name des Profils");
        dialog.showAndWait().map(String::strip).filter(name -> !name.isEmpty()).ifPresent(name -> {
            String id = name.equals(base.name()) ? base.id() : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
            String text = search.getText() == null ? "" : search.getText().strip();
            EtfProfile stored = text.isEmpty()
                    ? new EtfProfile(id, name, base.indexFamily(), base.indexModifiers(), base.searchTerms(), base.screenerQuery(), filter(base.filter()))
                    : new EtfProfile(id, name, bench.names().index(text).family(), bench.names().index(text).modifiers(), List.of(text), "", filter(EtfFilter.any()));
            bench.saveProfile(stored);
            applying = true;
            try {
                search.setText("");
            } finally {
                applying = false;
            }
            fillProfiles(id);
        });
    }

    // ── Helpers ────────────────────────────────────────────────

    private void status(String text) {
        sources.setText(text);
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(640);
        sources.setTooltip(tooltip);
    }

    private static Set<String> list(String text) {
        Set<String> values = new LinkedHashSet<>();
        if (text != null) for (String part : text.split(",")) if (!part.isBlank()) values.add(part.strip());
        return values;
    }

    private static CompactComboBox<String> choice(String... values) {
        CompactComboBox<String> box = new CompactComboBox<>(value -> value);
        box.getItems().setAll(values);
        box.getSelectionModel().select(0);
        return box;
    }

    private static TextField field(String prompt, double width, String tooltip) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setPrefWidth(width);
        field.setTooltip(new Tooltip(tooltip));
        return field;
    }

    private static Label caption(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("caption");
        label.setAlignment(Pos.CENTER_LEFT);
        return label;
    }

    private static void browse(String url) {
        Thread opener = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (Exception ignored) {
                // Opening a browser is a convenience; the address is in the menu text's target.
            }
        }, "etf-browse");
        opener.setDaemon(true);
        opener.start();
    }

    Optional<EtfProduct> selectedProduct() {
        return Optional.ofNullable(selected);
    }
}
