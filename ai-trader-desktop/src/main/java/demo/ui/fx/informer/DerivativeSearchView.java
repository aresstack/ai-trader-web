package demo.ui.fx.informer;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CollapsibleSearchMask;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.ui.ValueChip;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * One of the provider's derivative finders inside AiTrader. The filters are the provider's
 * own form, rendered generically; the underlying comes from the selection or a lookup; the
 * search runs at the provider and its result table is shown verbatim with the provider's
 * paging and sorting. A hit goes on into the chart, a watchlist or the order ticket through
 * the broker search, exactly like any other instrument.
 */
public final class DerivativeSearchView extends BorderPane implements AutoCloseable {
    private static final java.util.regex.Pattern CURRENT = java.util.regex.Pattern.compile("Aktuell:\\s*([^|)]+?)\\s*\\|\\s*([^|)]+?)\\s*\\|\\s*([^)]+?)\\s*\\)");
    private final FinderKind kind;
    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final DerivativeFinder finder;
    private final ReadOnlyStringWrapper title;
    private final ValueChip typeChip = new ValueChip("Zertifikate-Typ");
    private final SearchField underlying = new SearchField("Basiswert: Name, ISIN oder WKN");
    private final ToggleIconButton follow = new ToggleIconButton(Icons.TARGET, "Auswahl als Basiswert übernehmen");
    private final ToggleIconButton more = new ToggleIconButton(Icons.FILTER, "Mehr Kriterien ein-/ausblenden");
    private final IconButton search = new IconButton(Icons.SEARCH, "Bei comdirect suchen", "Enter");
    private final FlowPane filters = new FlowPane(8, 6);
    private final List<Node> moreNodes = new ArrayList<>();
    private final List<Supplier<Map<String, String>>> editors = new ArrayList<>();
    /** Each set field as a short phrase for the folded search mask, empty while unset. */
    private final List<Supplier<Optional<Criterion>>> descriptions = new ArrayList<>();
    private CollapsibleSearchMask mask;
    /** The summary of the criteria the shown result was searched with. */
    private Criteria searched;
    /** Fold the mask when the result of a search the user started arrives with hits. */
    private boolean foldOnResult;
    /** Set a field from a stored value, keyed by the provider's parameter name. */
    private final Map<String, java.util.function.Consumer<String>> setters = new LinkedHashMap<>();
    private final Label underlyingQuote = new Label();
    private final IconButton takeOver = new IconButton(Icons.CANDLES, "Basiswert übernehmen: Chart oder Watchlist");
    private final IconButton actions = new IconButton(Icons.MORE, "Kriterien als Standard speichern oder zurücksetzen");
    private final ReadOnlyStringWrapper tabTitle = new ReadOnlyStringWrapper("Neue Suche");
    private Instrument underlyingInstrument;
    /** True while the broker instrument is the selection itself or the only hit for the name, not merely the first of several. */
    private boolean underlyingCertain;
    /** The provider id of the underlying the rows in the table were searched for; empty for a search without one. */
    private String shownUnderlyingId = "";
    private final TableView<DerivativeHit> table = new TableView<>();
    private final IconButton previous = new IconButton(Icons.ARROW_RIGHT, "Vorherige Seite");
    private final IconButton next = new IconButton(Icons.ARROW_RIGHT, "Nächste Seite");
    private final Label pageLabel = new Label();
    private final Label summary = new Label();
    private final Label status = new Label();
    private FinderForm form;
    private FinderResultPage page;
    private String underlyingId = "";
    private String underlyingName = "";
    private String followedIsin = "";
    private String sort = "";
    private boolean closed;
    private boolean applyingSort;
    /** The query of a restored result whose values go into the form once it is read. */
    private FinderQuery restoring;

    public DerivativeSearchView(FinderKind kind, DesktopContext context, FxWorkspace workspace) {
        this(kind, context, workspace, true);
    }

    /** @param restoreLast show the finder's last result at once (the first tab); a further tab starts empty */
    public DerivativeSearchView(FinderKind kind, DesktopContext context, FxWorkspace workspace, boolean restoreLast) {
        this.kind = kind;
        this.context = context;
        this.workspace = workspace;
        this.finder = context.derivatives();
        title = new ReadOnlyStringWrapper(kind.label());
        mask = new CollapsibleSearchMask(new VBox(toolbar(), filterRow()));
        mask.setId("finder-mask");
        mask.expandedProperty().addListener((observable, was, open) -> {
            if (!open) refreshMaskSummary();
        });
        setTop(mask);
        // The table takes all room the folded mask frees.
        setCenter(table);
        setBottom(footer());
        configureTable();
        if (finder == null) {
            status.setText("Informer-Datenerhebung nicht verfügbar.");
            filters.getChildren().setAll(InformerUi.placeholder("Der Finder braucht die Informer-Anbindung."));
        } else {
            Optional<FinderResultPage> last = restoreLast ? finder.lastResult(kind) : Optional.empty();
            last.ifPresent(result -> {
                // The fields must describe the restored result, so paging continues the same search.
                restoring = result.query();
                sort = result.query().sort();
                String restoredId = result.query().values().get("ID_NOTATION_UNDERLYING");
                shownUnderlyingId = restoredId == null ? "" : restoredId;
                render(result);
            });
            loadForm(last.map(result -> result.query().productType()).orElse(""));
        }
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Short name for a tab: the underlying once one is set. */
    public ObservableValue<String> tabTitleProperty() {
        return tabTitle.getReadOnlyProperty();
    }

    /** The search mask of this tab, folded once a search has shown hits. */
    public CollapsibleSearchMask searchMask() {
        return mask;
    }

    public boolean follows() {
        return follow.isSelected();
    }

    // ── Layout ─────────────────────────────────────────────────

    private Toolbar toolbar() {
        typeChip.setMinWidth(Region.USE_PREF_SIZE);
        typeChip.setValue(kind == FinderKind.CERTIFICATES ? "Alle Zertifikate" : "");
        typeChip.setVisible(kind == FinderKind.CERTIFICATES);
        typeChip.setManaged(kind == FinderKind.CERTIFICATES);
        typeChip.setItems(() -> {
            List<MenuItem> items = new ArrayList<>();
            if (form == null) return items;
            ToggleGroup group = new ToggleGroup();
            for (FinderOption type : form.productTypes()) {
                RadioMenuItem item = new RadioMenuItem(type.label());
                item.setToggleGroup(group);
                item.setSelected(type.value().equals(form.productType()));
                item.setOnAction(event -> loadForm(type.value()));
                items.add(item);
            }
            return items;
        });
        underlying.setId("finder-underlying");
        underlying.textField().setOnAction(event -> lookupUnderlying(underlying.getText(), true));
        underlying.textProperty().addListener((observable, oldValue, text) -> {
            // Editing the text drops the resolved id; the next search resolves again.
            if (!text.equals(underlyingName)) underlyingId = "";
        });
        follow.setSelected(true);
        more.setOnAction(event -> moreNodes.forEach(node -> {
            node.setVisible(more.isSelected());
            node.setManaged(more.isSelected());
        }));
        search.setId("finder-search");
        search.setOnAction(event -> {
            foldOnResult = true;
            search(1);
        });
        underlyingQuote.setId("finder-underlying-quote");
        underlyingQuote.getStyleClass().add("caption");
        underlyingQuote.setMinWidth(Region.USE_PREF_SIZE);
        ContextMenu takeOverMenu = new ContextMenu();
        takeOver.setId("finder-take-over");
        takeOver.setDisable(true);
        takeOver.setOnAction(event -> {
            MenuItem chart = new MenuItem("Basiswert im Chart anzeigen");
            chart.setOnAction(ignored -> takeOverUnderlying(PanelKind.CHART));
            MenuItem watchlist = new MenuItem("Basiswert zur Watchlist hinzufügen");
            watchlist.setOnAction(ignored -> takeOverUnderlying(PanelKind.WATCHLIST));
            takeOverMenu.getItems().setAll(chart, watchlist);
            takeOverMenu.show(takeOver, Side.BOTTOM, 0, 0);
        });
        ContextMenu actionMenu = new ContextMenu();
        actions.setId("finder-actions");
        actions.setOnAction(event -> {
            MenuItem save = new MenuItem("Aktuelle Kriterien als Standard speichern");
            save.setDisable(form == null);
            save.setOnAction(ignored -> {
                FinderDefaults.get().save(kind, form.productType(), criteria());
                status.setText("Standard für " + FinderDefaults.describe(FinderDefaults.key(kind, form.productType())) + " gespeichert.");
            });
            MenuItem clear = new MenuItem("Standard entfernen");
            clear.setDisable(form == null || FinderDefaults.get().defaults(kind, form.productType()).isEmpty());
            clear.setOnAction(ignored -> {
                FinderDefaults.get().clear(kind, form.productType());
                status.setText("Standard entfernt.");
            });
            MenuItem reset = new MenuItem("Kriterien auf Standard zurücksetzen");
            reset.setDisable(form == null);
            reset.setOnAction(ignored -> {
                buildEditors();
                status.setText("Kriterien zurückgesetzt.");
            });
            actionMenu.getItems().setAll(save, clear, new SeparatorMenuItem(), reset);
            actionMenu.show(actions, Side.BOTTOM, 0, 0);
        });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        return new Toolbar(typeChip, underlying, underlyingQuote, takeOver, follow, grow, more, actions, search).grow(underlying);
    }

    /** The criteria the user entered, without the provider constants and the page. */
    Map<String, String> criteria() {
        Map<String, String> values = new LinkedHashMap<>();
        if (!underlyingId.isEmpty()) {
            values.put("ID_NOTATION_UNDERLYING", underlyingId);
            values.put("UNDERLYING_NAME_SEARCH", underlyingName);
        }
        for (Supplier<Map<String, String>> editor : editors) values.putAll(editor.get());
        return values;
    }

    /** Put stored values into the fields; unknown names are ignored, the underlying is resolved by name. */
    private void applyValues(Map<String, String> values) {
        if (values == null || values.isEmpty()) return;
        values.forEach((name, value) -> {
            java.util.function.Consumer<String> setter = setters.get(name);
            if (setter != null) setter.accept(value);
        });
        String id = values.getOrDefault("ID_NOTATION_UNDERLYING", "");
        String name = values.getOrDefault("UNDERLYING_NAME_SEARCH", "");
        if (!id.isEmpty() && !name.isEmpty() && underlyingId.isEmpty()) setUnderlying(new FinderOption(id, name));
    }

    /** The underlying goes on like any hit: into the chart as the group's selection or into the watchlist. */
    private void takeOverUnderlying(PanelKind target) {
        if (underlyingName.isEmpty()) return;
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Chart und Watchlist mit dem Broker verbinden.");
            return;
        }
        context.worker().execute(() -> {
            Optional<Instrument> instrument = Optional.ofNullable(underlyingInstrument);
            if (instrument.isEmpty()) {
                try {
                    instrument = context.overview().findInstruments(underlyingName).instruments().stream().findFirst();
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage()));
                    return;
                }
            }
            Optional<Instrument> found = instrument;
            if (found.isEmpty()) {
                Platform.runLater(() -> status.setText(underlyingName + ": beim Broker nicht gefunden."));
                return;
            }
            if (target == PanelKind.WATCHLIST) {
                try {
                    Optional<Listing> listing = context.listingPreference().choose(found.get(), context.overview().listings(found.get()));
                    if (listing.isEmpty()) {
                        Platform.runLater(() -> status.setText("Kein Handelsplatz für " + found.get().name() + "."));
                        return;
                    }
                    workspace.execute(new WorkspaceCommand.AddToWatchlist(null, found.get().name(), listing.get()));
                    Platform.runLater(() -> status.setText(found.get().name() + " zur Watchlist hinzugefügt."));
                } catch (RuntimeException failure) {
                    Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Handelsplätze nicht verfügbar." : failure.getMessage()));
                }
                return;
            }
            Platform.runLater(() -> {
                if (closed) return;
                workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, found.get(), null));
            });
        });
    }

    /** Show the underlying's last price from the broker when connected; the provider's figure follows a search. */
    private void refreshUnderlyingQuote() {
        underlyingQuote.setText("");
        if (underlyingName.isEmpty() || context.connection().state() != ConnectionController.State.CONNECTED) return;
        String name = underlyingName;
        context.worker().execute(() -> {
            try {
                Optional<Instrument> instrument = Optional.ofNullable(underlyingInstrument);
                boolean certain = instrument.isPresent() && underlyingCertain;
                if (instrument.isEmpty()) {
                    var result = context.overview().findInstruments(name);
                    instrument = result.instruments().stream().findFirst();
                    // One hit counts only when the broker answered completely: nothing unresolved, nothing left out.
                    certain = result.instruments().size() == 1 && result.totalHits() == 1 && result.unresolvedIds().isEmpty()
                            && result.omittedHits() == 0;
                }
                if (instrument.isEmpty()) return;
                Instrument found = instrument.get();
                boolean unambiguous = certain;
                // Who the underlying is does not depend on a price: publish it before venue and quote, which may fail.
                Platform.runLater(() -> {
                    if (closed || !name.equals(underlyingName)) return;
                    underlyingInstrument = found;
                    underlyingCertain = unambiguous;
                    takeOver.setDisable(false);
                });
                Optional<Listing> listing = context.listingPreference().choose(found, context.overview().listings(found));
                if (listing.isEmpty()) return;
                var snapshot = context.overview().marketData(listing.get());
                Platform.runLater(() -> {
                    if (closed || !name.equals(underlyingName)) return;
                    snapshot.last().ifPresent(quote -> underlyingQuote.setText(String.format(java.util.Locale.GERMANY, "%,.2f %s · %s",
                            quote.price(), listing.get().currency(), listing.get().venue())));
                });
            } catch (RuntimeException ignored) {
                // The provider's figure in the result summary still tells the price after a search.
            }
        });
    }

    private Node filterRow() {
        filters.setPadding(new Insets(4, 8, 6, 8));
        filters.setAlignment(Pos.CENTER_LEFT);
        filters.getChildren().add(InformerUi.placeholder("Formular wird vom Comdirect Informer gelesen …"));
        return filters;
    }

    private Node footer() {
        previous.setRotate(180);
        previous.setOnAction(event -> {
            if (page != null && page.hasPrevious()) search(page.page() - 1);
        });
        next.setOnAction(event -> {
            if (page != null && page.hasNext()) search(page.page() + 1);
        });
        previous.setDisable(true);
        next.setDisable(true);
        pageLabel.getStyleClass().add("caption");
        pageLabel.setMinWidth(Region.USE_PREF_SIZE);
        summary.getStyleClass().add("caption");
        summary.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(summary, Priority.ALWAYS);
        Toolbar paging = new Toolbar(previous, pageLabel, next, summary);
        status.setId("finder-status");
        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        return new VBox(paging, status);
    }

    private void configureTable() {
        table.setId("finder-results");
        table.setPlaceholder(new Label("Kriterien wählen und bei comdirect suchen."));
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        // Sorting is the provider's: the chosen column is sent as SORT, nothing is sorted locally.
        table.setSortPolicy(view -> true);
        table.getSortOrder().addListener((javafx.collections.ListChangeListener<TableColumn<DerivativeHit, ?>>) change -> {
            if (applyingSort || page == null) return;
            if (table.getSortOrder().isEmpty()) {
                if (!sort.isEmpty()) {
                    sort = "";
                    search(1);
                }
                return;
            }
            TableColumn<DerivativeHit, ?> column = table.getSortOrder().get(0);
            String key = page.sortKeys().get(column.getText());
            if (key == null) return;
            String wanted = key + ":" + (column.getSortType() == TableColumn.SortType.DESCENDING ? "DESCENDING" : "ASCENDING");
            if (!wanted.equals(sort)) {
                sort = wanted;
                search(1);
            }
        });
        ContextMenu menu = new ContextMenu();
        MenuItem open = new MenuItem("Im Chart anzeigen");
        open.setOnAction(event -> selected().ifPresent(hit -> select(hit, PanelKind.CHART)));
        MenuItem watch = new MenuItem("Zur Watchlist hinzufügen");
        watch.setOnAction(event -> selected().ifPresent(this::addToWatchlist));
        MenuItem order = new MenuItem("Order vorbereiten");
        order.setOnAction(event -> selected().ifPresent(hit -> select(hit, PanelKind.ORDER)));
        MenuItem browse = new MenuItem("Bei comdirect öffnen");
        browse.setOnAction(event -> selected().ifPresent(hit -> InformerUi.browse(hit.url())));
        MenuItem compare = new MenuItem("Mit Handelsplan vergleichen");
        compare.setOnAction(event -> {
            java.util.List<DerivativeHit> chosen = table.getSelectionModel().getSelectedItems().size() > 1
                    ? java.util.List.copyOf(table.getSelectionModel().getSelectedItems()) : java.util.List.copyOf(table.getItems());
            if (!chosen.isEmpty()) demo.ui.fx.trading.TradingActions.compare(context, workspace, kind, shownUnderlying(false), chosen);
        });
        MenuItem toPlan = new MenuItem("Als Produkt in den Handelsplan übernehmen");
        toPlan.setOnAction(event -> selected().ifPresent(hit ->
                demo.ui.fx.trading.TradingActions.takeProduct(context, workspace, kind, hit,
                        // Only an underlying that is known for certain goes into the plan; a first hit of several stays out.
                        shownUnderlying(true), status::setText)));
        menu.getItems().addAll(open, watch, order, new SeparatorMenuItem(), compare, toPlan, new SeparatorMenuItem(), browse);
        table.setContextMenu(menu);
        table.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) selected().ifPresent(hit -> select(hit, PanelKind.CHART));
        });
        // A hit goes into any instrument-bound window by drag-and-drop; the broker resolves it on drop.
        demo.ui.fx.dnd.InstrumentDrag.source(table, () -> selected()
                .filter(hit -> !hit.identifier().isBlank())
                .map(hit -> demo.ui.fx.dnd.InstrumentTransfer.byId(hit.identifier(), hit.name())));
    }

    private Optional<DerivativeHit> selected() {
        return Optional.ofNullable(table.getSelectionModel().getSelectedItem());
    }

    // ── Form ───────────────────────────────────────────────────

    private void loadForm(String productType) {
        status.setText("Formular wird vom Comdirect Informer gelesen …");
        context.worker().execute(() -> {
            try {
                FinderForm loaded = finder.form(kind, productType);
                Platform.runLater(() -> {
                    if (closed) return;
                    form = loaded;
                    buildEditors();
                    if (restoring != null) {
                        searched = currentCriteria();
                        refreshMaskSummary();
                    }
                    restoring = null;
                    typeChip.setValue(loaded.productTypes().stream().filter(type -> type.value().equals(loaded.productType()))
                            .map(FinderOption::label).findFirst().orElse(loaded.productType().isEmpty() ? "Alle Zertifikate" : loaded.productType()));
                    status.setText(loaded.fields().stream().filter(FinderField::editable).count() + " Kriterien · " + loaded.source()
                            + " · Formular vom " + InformerUi.stamp(loaded.collectedAt()));
                });
            } catch (RuntimeException failure) {
                Platform.runLater(() -> {
                    if (closed) return;
                    status.setText(failure.getMessage() == null ? "Formular konnte nicht gelesen werden." : failure.getMessage());
                    filters.getChildren().setAll(InformerUi.placeholder("Das Finder-Formular konnte nicht gelesen werden."));
                });
            }
        });
    }

    /** One compact editor per provider field, "Mehr Kriterien" folded away until asked for. */
    private void buildEditors() {
        filters.getChildren().clear();
        editors.clear();
        descriptions.clear();
        setters.clear();
        moreNodes.clear();
        for (FinderField field : form.fields()) {
            if (!field.editable() || field.type() == FinderField.Type.UNDERLYING) continue;
            Node editor = editor(field);
            if (editor == null) continue;
            boolean hidden = field.group().equalsIgnoreCase("Mehr Kriterien");
            if (hidden) {
                moreNodes.add(editor);
                editor.setVisible(more.isSelected());
                editor.setManaged(more.isSelected());
            }
            filters.getChildren().add(editor);
        }
        more.setDisable(moreNodes.isEmpty());
        boolean restore = restoring != null && restoring.productType().equals(form.productType());
        applyValues(restore ? restoring.values() : FinderDefaults.get().defaults(kind, form.productType()));
    }

    private Node editor(FinderField field) {
        Label caption = new Label(field.label());
        caption.getStyleClass().add("caption");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        switch (field.type()) {
            case CHOICE, MULTI_CHOICE -> {
                CompactComboBox<FinderOption> combo = new CompactComboBox<>(FinderOption::label);
                combo.getItems().setAll(field.options());
                combo.setPrefWidth(Math.min(220, 60 + field.options().stream().mapToInt(option -> option.label().length()).max().orElse(10) * 6.5));
                field.options().stream().filter(option -> option.value().equals(field.preset())).findFirst().ifPresent(combo::setValue);
                if (combo.getValue() == null && !field.options().isEmpty()) combo.setValue(field.options().get(0));
                editors.add(() -> combo.getValue() == null || combo.getValue().value().isEmpty() ? Map.of() : Map.of(field.name(), combo.getValue().value()));
                FinderOption initial = combo.getValue();
                // The folded line names only what differs from the form's own default, e.g. not "jetzt · endlos".
                descriptions.add(() -> combo.getValue() == null || combo.getValue().value().isEmpty() || combo.getValue().equals(initial) ? Optional.empty()
                        : Optional.of(new Criterion(field.label(), combo.getValue().label(), false)));
                setters.put(field.name(), value -> field.options().stream().filter(option -> option.value().equals(value)).findFirst().ifPresent(combo::setValue));
                return row(caption, combo);
            }
            case FLAG -> {
                CheckBox box = new CheckBox(field.label());
                box.setSelected(!field.preset().isEmpty());
                editors.add(() -> box.isSelected() ? Map.of(field.name(), "true") : Map.of());
                descriptions.add(() -> box.isSelected() ? Optional.of(new Criterion(field.label(), "ja", false)) : Optional.empty());
                setters.put(field.name(), value -> box.setSelected("true".equalsIgnoreCase(value)));
                return box;
            }
            case RANGE -> {
                TextField from = number("von");
                TextField to = number("bis");
                editors.add(() -> {
                    Map<String, String> values = new LinkedHashMap<>();
                    if (!from.getText().isBlank()) values.put(field.name() + FinderField.FROM, from.getText().strip());
                    if (!to.getText().isBlank()) values.put(field.name() + FinderField.TO, to.getText().strip());
                    return values;
                });
                descriptions.add(() -> {
                    String low = from.getText().strip();
                    String high = to.getText().strip();
                    if (low.isEmpty() && high.isEmpty()) return Optional.empty();
                    String value = low.isEmpty() ? "bis " + high : high.isEmpty() ? "ab " + low : low + "–" + high;
                    return Optional.of(new Criterion(field.label(), value, true));
                });
                setters.put(field.name() + FinderField.FROM, from::setText);
                setters.put(field.name() + FinderField.TO, to::setText);
                Label dash = new Label("–");
                return row(caption, from, dash, to);
            }
            case NUMBER -> {
                TextField value = number(field.unit().isEmpty() ? "z. B. 10,0" : field.unit());
                String base = field.name().endsWith(FinderField.VALUE) ? field.name().substring(0, field.name().length() - FinderField.VALUE.length()) : field.name();
                setters.put(field.name(), value::setText);
                if (field.options().isEmpty()) {
                    editors.add(() -> value.getText().isBlank() ? Map.of() : Map.of(field.name(), value.getText().strip()));
                    descriptions.add(() -> value.getText().isBlank() ? Optional.empty()
                            : Optional.of(new Criterion(field.label(), value.getText().strip(), true)));
                    return row(caption, value);
                }
                CompactComboBox<FinderOption> comparator = new CompactComboBox<>(FinderOption::label);
                comparator.getItems().setAll(field.options());
                comparator.setPrefWidth(52);
                field.options().stream().filter(option -> option.value().equals(field.preset())).findFirst().ifPresent(comparator::setValue);
                if (comparator.getValue() == null) comparator.setValue(field.options().get(0));
                editors.add(() -> {
                    if (value.getText().isBlank()) return Map.of();
                    Map<String, String> values = new LinkedHashMap<>();
                    values.put(base + FinderField.COMPARATOR, comparator.getValue() == null ? field.options().get(0).value() : comparator.getValue().value());
                    values.put(field.name(), value.getText().strip());
                    return values;
                });
                descriptions.add(() -> value.getText().isBlank() ? Optional.empty() : Optional.of(new Criterion(field.label(),
                        (comparator.getValue() == null ? "" : comparator.getValue().label() + " ") + value.getText().strip(), true)));
                setters.put(base + FinderField.COMPARATOR, chosen -> field.options().stream().filter(option -> option.value().equals(chosen))
                        .findFirst().ifPresent(comparator::setValue));
                return row(caption, comparator, value);
            }
            case DATE -> {
                TextField date = new TextField();
                date.setPromptText("tt.mm.jjjj");
                date.setPrefWidth(90);
                editors.add(() -> date.getText().isBlank() ? Map.of() : Map.of(field.name(), date.getText().strip()));
                descriptions.add(() -> date.getText().isBlank() ? Optional.empty()
                        : Optional.of(new Criterion(field.label(), date.getText().strip(), true)));
                setters.put(field.name(), date::setText);
                return row(caption, date);
            }
            case TEXT -> {
                TextField text = new TextField(field.preset());
                text.setPrefWidth(150);
                editors.add(() -> text.getText().isBlank() ? Map.of() : Map.of(field.name(), text.getText().strip()));
                descriptions.add(() -> text.getText().isBlank() ? Optional.empty()
                        : Optional.of(new Criterion(field.label(), text.getText().strip(), true)));
                setters.put(field.name(), text::setText);
                return row(caption, text);
            }
            default -> {
                return null;
            }
        }
    }

    private static TextField number(String prompt) {
        TextField field = new TextField();
        field.setPromptText(prompt);
        field.setPrefWidth(66);
        return field;
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(4, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    // ── Underlying ─────────────────────────────────────────────

    /** The selection becomes the underlying while the link is on; resolved at the provider by ISIN, then by name. */
    public void followSelection(Instrument instrument) {
        if (instrument == null || finder == null || !follow.isSelected()) return;
        String isin = instrument.isin().strip();
        if (isin.isEmpty() || isin.equalsIgnoreCase(followedIsin)) return;
        followedIsin = isin;
        context.worker().execute(() -> {
            List<FinderOption> options = finder.underlyings(kind, isin);
            boolean byIsin = !options.isEmpty();
            if (options.isEmpty() && instrument.name().length() >= 3) options = finder.underlyings(kind, instrument.name());
            List<FinderOption> found = options;
            // Found by ISIN, the provider's underlying is the selection. Found by name only, that holds for a single hit;
            // the first of several may be another company, so it is shown but never handed on as the underlying.
            boolean sameUnderlying = byIsin || found.size() == 1;
            Platform.runLater(() -> {
                if (closed || !isin.equalsIgnoreCase(followedIsin)) return;
                if (found.isEmpty()) {
                    status.setText(instrument.name() + ": beim Informer kein Basiswert gefunden.");
                    return;
                }
                setUnderlying(found.get(0));
                // After setUnderlying, which drops the instrument of another name: the selection itself is the underlying.
                underlyingInstrument = instrument;
                underlyingCertain = sameUnderlying;
                takeOver.setDisable(false);
                status.setText("Basiswert aus der Auswahl: " + found.get(0).label());
            });
        });
    }

    private void lookupUnderlying(String text, boolean showChoices) {
        if (finder == null || text == null || text.strip().length() < 3) return;
        String needle = text.strip();
        status.setText("Basiswert wird beim Informer gesucht …");
        context.worker().execute(() -> {
            List<FinderOption> options = finder.underlyings(kind, needle);
            Platform.runLater(() -> {
                if (closed) return;
                if (options.isEmpty()) {
                    status.setText("Kein Basiswert für „" + needle + "“ gefunden.");
                } else if (options.size() == 1 || !showChoices) {
                    setUnderlying(options.get(0));
                    status.setText("Basiswert: " + options.get(0).label());
                } else {
                    ContextMenu choices = new ContextMenu();
                    for (FinderOption option : options.subList(0, Math.min(15, options.size()))) {
                        MenuItem item = new MenuItem(option.label());
                        item.setOnAction(event -> {
                            setUnderlying(option);
                            status.setText("Basiswert: " + option.label());
                        });
                        choices.getItems().add(item);
                    }
                    choices.show(underlying, Side.BOTTOM, 0, 0);
                }
            });
        });
    }

    /**
     * The broker instrument of the underlying the shown rows were searched for; {@code null} once the field
     * names another underlying than the table, so rows of one search never get the underlying of the next.
     */
    private Instrument shownUnderlying(boolean certainOnly) {
        if (underlyingId.isEmpty() || !underlyingId.equals(shownUnderlyingId)) return null;
        return certainOnly && !underlyingCertain ? null : underlyingInstrument;
    }

    private void setUnderlying(FinderOption option) {
        if (!option.label().equals(underlyingName)) {
            underlyingInstrument = null;
            underlyingCertain = false;
        }
        underlyingName = option.label();
        underlyingId = option.value();
        underlying.setText(option.label());
        title.set(kind.label() + " · " + option.label());
        tabTitle.set(option.label());
        takeOver.setDisable(underlyingName.isEmpty());
        refreshUnderlyingQuote();
    }

    // ── Search ─────────────────────────────────────────────────

    private FinderQuery query(int pageNumber) {
        Map<String, String> values = new LinkedHashMap<>();
        for (FinderField field : form.fields()) {
            if (field.type() == FinderField.Type.HIDDEN && !field.preset().isEmpty()) values.put(field.name(), field.preset());
        }
        if (!underlyingId.isEmpty()) {
            values.put("ID_NOTATION_UNDERLYING", underlyingId);
            values.put("UNDERLYING_NAME_SEARCH", underlyingName);
        }
        for (Supplier<Map<String, String>> editor : editors) values.putAll(editor.get());
        return new FinderQuery(kind, form.productType(), values, pageNumber, sort);
    }

    private void search(int pageNumber) {
        if (finder == null || form == null) {
            status.setText("Das Formular ist noch nicht gelesen.");
            return;
        }
        if (underlyingId.isEmpty() && !underlying.getText().isBlank() && !underlying.getText().equals(underlyingName)) {
            // A typed but unresolved underlying is resolved first; the search follows on the next click.
            lookupUnderlying(underlying.getText(), true);
            return;
        }
        FinderQuery query = query(pageNumber);
        Criteria used = currentCriteria();
        String searchedFor = underlyingId;
        status.setText("Suche läuft bei comdirect …");
        search.setDisable(true);
        context.worker().execute(() -> {
            FinderResultPage result = finder.search(query);
            Platform.runLater(() -> {
                if (closed) return;
                search.setDisable(false);
                searched = used;
                shownUnderlyingId = searchedFor;
                render(result);
            });
        });
    }

    private void render(FinderResultPage result) {
        page = result;
        applyingSort = true;
        try {
            table.getColumns().clear();
            table.getSortOrder().clear();
            for (String column : result.columns()) {
                TableColumn<DerivativeHit, String> created = new TableColumn<>(column);
                created.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().cell(column)));
                created.setSortable(result.sortKeys().containsKey(column));
                created.setPrefWidth(column.equalsIgnoreCase("ISIN") ? 118 : column.equalsIgnoreCase("WKN") ? 70 : Math.max(76, 24 + column.length() * 7));
                if (!column.equalsIgnoreCase("ISIN") && !column.equalsIgnoreCase("WKN") && !column.equalsIgnoreCase("Emittent")
                        && !column.toLowerCase().contains("börse")) created.setStyle("-fx-alignment: CENTER-RIGHT;");
                table.getColumns().add(created);
            }
            table.getItems().setAll(result.hits());
            // Show the provider's sort on the rebuilt column, so the next click asks for the other direction.
            String key = result.query().sort();
            int colon = key.lastIndexOf(':');
            if (colon > 0) {
                String sortKey = key.substring(0, colon);
                boolean descending = key.endsWith("DESCENDING");
                result.sortKeys().entrySet().stream().filter(entry -> entry.getValue().equals(sortKey)).map(Map.Entry::getKey).findFirst()
                        .flatMap(name -> table.getColumns().stream().filter(column -> column.getText().equals(name)).findFirst())
                        .ifPresent(column -> {
                            column.setSortType(descending ? TableColumn.SortType.DESCENDING : TableColumn.SortType.ASCENDING);
                            table.getSortOrder().add(column);
                        });
            }
        } finally {
            applyingSort = false;
        }
        previous.setDisable(!result.hasPrevious());
        next.setDisable(!result.hasNext());
        pageLabel.setText(result.hits().isEmpty() && result.page() == 1 ? "" : "Seite " + result.page()
                + (result.pageCount() > 0 ? " von " + result.pageCount() : ""));
        summary.setText(result.summary());
        if (underlyingQuote.getText().isEmpty()) {
            java.util.regex.Matcher current = CURRENT.matcher(result.summary());
            if (current.find()) underlyingQuote.setText(current.group(1) + " · " + current.group(3) + " · " + current.group(2));
        }
        summary.setTooltip(result.summary().isEmpty() ? null : new Tooltip(result.summary()));
        boolean hits = !result.failed() && !result.hits().isEmpty();
        mask.setCollapsible(hits);
        refreshMaskSummary();
        if (foldOnResult && hits) mask.setExpanded(false);
        if (!hits) mask.setExpanded(true);
        foldOnResult = false;
        if (result.failed()) {
            status.setText(result.error());
            table.setPlaceholder(new Label(result.error()));
        } else {
            table.setPlaceholder(new Label("Keine Treffer."));
            status.setText(InformerUi.provenance(result.source(), result.collectedAt(), false)
                    + (result.totalHits() == null ? "" : " · " + result.hits().size() + " von " + result.totalHits() + " Treffern"));
        }
    }

    // ── Folded search mask ─────────────────────────────────────

    /** One set field: its label and value; the label is left out of the short line where the value speaks for itself. */
    record Criterion(String label, String value, boolean labelled) {
        String compact() {
            return labelled ? label + " " + value : value;
        }

        String full() {
            return label + ": " + value;
        }
    }

    /** The criteria in one short line and one per line for the tooltip. */
    record Criteria(String compact, String full) { }

    /** What the fields hold now: product type, underlying and every set criterion. */
    Criteria currentCriteria() {
        List<String> compact = new ArrayList<>();
        List<String> full = new ArrayList<>();
        if (kind == FinderKind.CERTIFICATES && typeChip.getText() != null && !typeChip.getText().isBlank() && !"–".equals(typeChip.getText())) {
            compact.add(typeChip.getText());
            full.add("Typ: " + typeChip.getText());
        }
        String name = underlying.getText() == null ? "" : underlying.getText().strip();
        compact.add(name.isEmpty() ? "alle Basiswerte" : name);
        full.add("Basiswert: " + (name.isEmpty() ? "alle" : name));
        for (Supplier<Optional<Criterion>> description : descriptions) {
            description.get().ifPresent(criterion -> {
                compact.add(criterion.compact());
                full.add(criterion.full());
            });
        }
        if (!sort.isEmpty()) full.add("Sortierung: " + sortLabel());
        return new Criteria(String.join(" · ", compact), String.join("\n", full));
    }

    private String sortLabel() {
        if (page == null) return sort;
        String key = sort.substring(0, Math.max(0, sort.indexOf(':')));
        String column = page.sortKeys().entrySet().stream().filter(entry -> entry.getValue().equals(key))
                .map(Map.Entry::getKey).findFirst().orElse(key);
        return column + (sort.endsWith("DESCENDING") ? " absteigend" : " aufsteigend");
    }

    /** The folded line names the criteria of the shown result; edits not yet searched are marked. */
    private void refreshMaskSummary() {
        Criteria now = currentCriteria();
        Criteria shown = searched == null ? now : searched;
        boolean edited = searched != null && !searched.compact().equals(now.compact());
        String hits = page == null || page.totalHits() == null ? "" : page.totalHits() + " Treffer";
        String compact = (edited ? "(geändert) " : "") + shown.compact() + (hits.isEmpty() ? "" : " · " + hits);
        String full = shown.full() + (hits.isEmpty() ? "" : "\n" + hits)
                + (edited ? "\n\nGeändert, noch nicht gesucht:\n" + now.full() : "");
        mask.setSummary(kind.label(), compact, full);
    }

    // ── Hit actions ────────────────────────────────────────────

    /** Resolve the paper at the broker and make it the group's selection; then open the chart or the order ticket. */
    private void select(DerivativeHit hit, PanelKind target) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für Kurse, Charts und Orders mit dem Broker verbinden.");
            return;
        }
        context.worker().execute(() -> {
            Optional<Instrument> instrument = resolve(hit);
            Platform.runLater(() -> {
                if (closed) return;
                if (instrument.isEmpty()) {
                    status.setText(hit.identifier() + ": beim Broker nicht gefunden.");
                    return;
                }
                if (target == PanelKind.ORDER) {
                    // The order ticket follows group A.
                    workspace.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument.get()));
                    workspace.execute(new WorkspaceCommand.ShowTool(PerspectiveTemplates.ORDER, true));
                } else {
                    workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, instrument.get(), null));
                }
            });
        });
    }

    private void addToWatchlist(DerivativeHit hit) {
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            status.setText("Für eine Watchlist mit Kursen mit dem Broker verbinden.");
            return;
        }
        context.worker().execute(() -> {
            Optional<Instrument> instrument = resolve(hit);
            if (instrument.isEmpty()) {
                Platform.runLater(() -> status.setText(hit.identifier() + ": beim Broker nicht gefunden."));
                return;
            }
            try {
                Optional<Listing> listing = context.listingPreference().choose(instrument.get(), context.overview().listings(instrument.get()));
                if (listing.isEmpty()) {
                    Platform.runLater(() -> status.setText("Kein Handelsplatz für " + instrument.get().name() + "."));
                    return;
                }
                workspace.execute(new WorkspaceCommand.AddToWatchlist(null, instrument.get().name(), listing.get()));
                Platform.runLater(() -> status.setText(instrument.get().name() + " zur Watchlist hinzugefügt."));
            } catch (RuntimeException failure) {
                Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Handelsplätze nicht verfügbar." : failure.getMessage()));
            }
        });
    }

    private Optional<Instrument> resolve(DerivativeHit hit) {
        try {
            List<Instrument> found = context.overview().findInstruments(hit.identifier()).instruments();
            if (found.isEmpty() && !hit.wkn().isEmpty() && !hit.wkn().equals(hit.identifier())) {
                found = context.overview().findInstruments(hit.wkn()).instruments();
            }
            return found.stream().findFirst();
        } catch (RuntimeException failure) {
            Platform.runLater(() -> status.setText(failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage()));
            return Optional.empty();
        }
    }

    @Override public void close() {
        closed = true;
    }
}
