package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EarningsOutlook;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventNotice;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.EventTableImport;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.events.SourceState;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventExposure;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.HoldingPeriod;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.Toolbar;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The shared event calendar: report dates, ex-dividend and payment days and economic figures by
 * day, within a day by market capitalisation. Filters by period, kind and scope (whole market, an
 * industry, a named list such as the screener's hits or open positions, the selected security). A
 * planned holding period can be set against the events. Every row names its source and when
 * AiTrader came to know it; nothing the sources do not document is shown.
 */
public final class EventCalendarView extends BorderPane implements AutoCloseable {
    /** How long after a retrieval the sources are asked again while the view stays open. */
    private static final javafx.util.Duration LOOK_AGAIN_AFTER = javafx.util.Duration.minutes(15);
    /** How soon a source is asked again that stopped before it had read everything. */
    private static final javafx.util.Duration CONTINUE_AFTER = javafx.util.Duration.seconds(90);
    private static final String MARKET = "Gesamtmarkt";
    private static final String SELECTED = "Ausgewählter Wert";
    private static final String INDUSTRY_PREFIX = "Branche: ";
    private static final String GROUP_PREFIX = "Liste: ";

    /** One table row: the event and how it lies to the holding period, when one is set. */
    record Row(CalendarEntry entry, EventExposure exposure) {
    }

    private final DesktopContext context;
    private final FxWorkspace workspace;
    private final EventCalendar calendar;
    private final EventWatch watch;
    private final String watchId = "kalender-" + System.identityHashCode(this);
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Ereigniskalender");
    private final ToggleGroup periods = new ToggleGroup();
    private final ToggleButton today = pill("Heute", "events-today");
    private final ToggleButton week = pill("Kommende Woche", "events-week");
    private final ToggleButton span = pill("Zeitspanne", "events-span");
    private final DatePicker from = new DatePicker();
    private final DatePicker to = new DatePicker();
    private final ToggleButton earnings = pill("Zahlen", "events-kind-earnings");
    private final ToggleButton dividends = pill("Dividenden", "events-kind-dividends");
    private final ToggleButton meetings = pill("Hauptversammlungen", "events-kind-meetings");
    private final ToggleButton economic = pill("Wirtschaftsdaten", "events-kind-economic");
    private final ComboBox<String> scope = new CompactComboBox<>();
    private final TextField entryField = field("events-entry", "Einstieg, z. B. 18.01.2027 16:00");
    private final TextField exitFromField = field("events-exit-from", "Ausstieg frühestens");
    private final TextField exitToField = field("events-exit-to", "Ausstieg spätestens");
    private final TableView<Row> table = new TableView<>();
    private final TableView<Row> peers = new TableView<>();
    private final Label peersCaption = new Label();
    private final VBox peersBox = new VBox(2);
    private final VBox notices = new VBox(2);
    private final Label hint = new Label();
    private final Label status = new Label();
    private final AutoCloseable calendarSubscription;
    private final AutoCloseable noticeSubscription;
    private Instrument instrument;
    private String importNote = "";
    private String actionNote = "";
    private boolean loading;
    private boolean closed;
    private boolean adjusting;
    private boolean pending;
    private final javafx.animation.PauseTransition again = new javafx.animation.PauseTransition(LOOK_AGAIN_AFTER);

    public EventCalendarView(DesktopContext context, FxWorkspace workspace) {
        this(context, workspace, EventCalendarHome.get(), EventCalendarHome.watch());
    }

    EventCalendarView(DesktopContext context, FxWorkspace workspace, EventCalendar calendar, EventWatch watch) {
        this.context = context;
        this.workspace = workspace;
        this.calendar = calendar;
        this.watch = watch;
        getStyleClass().add("event-calendar");

        for (ToggleButton button : List.of(today, week, span)) button.setToggleGroup(periods);
        week.setSelected(true);
        periods.selectedToggleProperty().addListener((observable, before, now) -> {
            if (now == null) before.setSelected(true);
            else periodChanged();
        });
        LocalDate day = LocalDate.now(calendar.clock());
        from.setValue(day);
        to.setValue(day.plusDays(13));
        for (DatePicker picker : List.of(from, to)) {
            picker.setPrefWidth(112);
            picker.setConverter(new javafx.util.converter.LocalDateStringConverter(EventText.DATE, EventText.DATE));
            picker.valueProperty().addListener((observable, before, now) -> {
                reload();
                if (!adjusting) fetch();
            });
        }
        from.setId("events-from");
        from.setAccessibleText("Zeitspanne von");
        to.setId("events-to");
        to.setAccessibleText("Zeitspanne bis");
        for (ToggleButton kind : List.of(earnings, dividends, meetings, economic)) {
            kind.setSelected(true);
            kind.selectedProperty().addListener((observable, before, now) -> {
                reload();
                fetch();
            });
        }
        Button importButton = new Button("Tabelle einfügen …");
        importButton.setId("events-import");
        importButton.setFocusTraversable(false);
        importButton.setTooltip(new Tooltip("Eine im Browser kopierte oder als Datei gespeicherte Kalendertabelle übernehmen"));
        importButton.setOnAction(event -> new EventImportDialog(this, calendar.clock()).show(getScene() == null ? null : getScene().getWindow()));
        IconButton refresh = new IconButton(Icons.REFRESH, "Angebundene Quellen neu abrufen");
        refresh.setId("events-refresh");
        AdvisorMay.press(refresh).setOnAction(event -> refresh());
        Toolbar first = new Toolbar(today, week, span, from, to);
        first.separator();
        first.getChildren().addAll(earnings, dividends, meetings, economic);
        first.spacer();
        first.getChildren().addAll(importButton, refresh);

        scope.setId("events-scope");
        scope.setTooltip(new Tooltip("Für wen die Termine gelten"));
        scope.setPrefWidth(190);
        scope.valueProperty().addListener((observable, before, now) -> {
            if (!adjusting) reload();
        });
        Label holdingLabel = new Label("Haltezeitraum");
        holdingLabel.getStyleClass().add("caption");
        entryField.setAccessibleText("Haltezeitraum: Einstieg");
        exitFromField.setAccessibleText("Haltezeitraum: Ausstieg frühestens");
        exitToField.setAccessibleText("Haltezeitraum: Ausstieg spätestens");
        for (TextField field : List.of(entryField, exitFromField, exitToField)) {
            field.setPrefWidth(150);
            field.textProperty().addListener((observable, before, now) -> reload());
        }
        Toolbar second = new Toolbar(scope);
        second.separator();
        second.getChildren().addAll(holdingLabel, entryField, exitFromField, exitToField);
        hint.getStyleClass().add("event-hint");
        hint.setWrapText(true);
        hint.setMaxWidth(Double.MAX_VALUE);
        hint.managedProperty().bind(hint.visibleProperty());
        notices.setId("events-notices");
        notices.getStyleClass().add("event-notices");
        notices.managedProperty().bind(notices.visibleProperty());
        notices.setVisible(false);
        setTop(new VBox(first, second, hint, notices));

        buildTable(table, true);
        table.setId("events-table");
        table.setPlaceholder(new Label("Keine Ereignisse im gewählten Zeitraum bekannt"));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, now) -> showPeers());
        buildTable(peers, false);
        peers.setId("events-peers");
        peers.setPrefHeight(150);
        peers.setPlaceholder(new Label("Keine Termine von Branchenkollegen bekannt"));
        peersCaption.getStyleClass().add("caption");
        peersCaption.setPadding(new Insets(4, 8, 0, 8));
        peersBox.getChildren().addAll(peersCaption, peers);
        peersBox.managedProperty().bind(peersBox.visibleProperty());
        peersBox.setVisible(false);
        VBox.setVgrow(table, Priority.ALWAYS);
        setCenter(new VBox(table, peersBox));

        status.getStyleClass().add("panel-status");
        status.setMaxWidth(Double.MAX_VALUE);
        setBottom(status);

        calendarSubscription = calendar.onChange(changes -> Platform.runLater(() -> {
            if (!closed) reload();
        }));
        noticeSubscription = watch.onNotice(notice -> Platform.runLater(() -> {
            if (!closed && notice.watchId().equals(watchId)) addNotice(notice);
        }));
        // Connected sources are read without anyone asking for it: now, whenever the period changes and while the view stays open.
        again.setOnFinished(event -> fetch());
        periodChanged();
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** Follows the workspace selection; the scope "Ausgewählter Wert" shows this security's events and its peers. */
    public void show(Instrument selected) {
        instrument = selected;
        reload();
    }

    /** For the stock briefing: the selected security's events of the coming four weeks, with its peers below. */
    public void showOwnOnly() {
        LocalDate day = LocalDate.now(calendar.clock());
        setRange(day, day.plusDays(28));
        refreshScopes();
        scope.setValue(SELECTED);
    }

    /** Shows a free span of days, e.g. the period another market view is set to. */
    public void setRange(LocalDate first, LocalDate last) {
        adjusting = true;
        try {
            span.setSelected(true);
            from.setValue(first);
            to.setValue(last);
        } finally {
            adjusting = false;
        }
        periodChanged();
    }

    /** Restricts the list to one company by symbol or ISIN, keeping the period. */
    public void showSubject(String symbolOrIsin) {
        if (symbolOrIsin == null || symbolOrIsin.isBlank()) {
            scope.setValue(MARKET);
            return;
        }
        boolean isin = com.aresstack.aitrader.domain.Isin.valid(symbolOrIsin.strip().toUpperCase());
        show(new Instrument(symbolOrIsin, symbolOrIsin, "", "", isin ? symbolOrIsin : "", "", null, List.of(), isin ? "" : symbolOrIsin, ""));
        scope.setValue(SELECTED);
    }

    // --- Import and retrieval --------------------------------------------------------------------

    /** Takes a copied table into the calendar and reports what was read. */
    EventTableImport.Result importTable(String text, EventTableImport.Request request) {
        EventTableImport.Result result = EventTableImport.read(text, request);
        Instant now = calendar.clock().instant();
        if (result.ok()) {
            calendar.record(result.events(), result.coverage());
            calendar.note(new SourceState(request.sourceName(), SourceState.Status.OK, now, now, result.summary()));
            importNote = request.sourceName() + ": " + result.summary();
        } else {
            boolean known = calendar.all().stream().anyMatch(entry -> entry.sources().stream()
                    .anyMatch(source -> source.name().equalsIgnoreCase(request.sourceName())));
            calendar.note(new SourceState(request.sourceName(), SourceState.Status.FAILED, now,
                    calendar.sourceState(request.sourceName()).map(SourceState::lastSuccess).orElse(null),
                    result.problem() + (known ? " Der letzte gültige Stand bleibt erhalten." : "")));
            importNote = "";
        }
        reload();
        return result;
    }

    /** Reads the connected sources for the period shown, if there are any. */
    private void fetch() {
        if (closed || !calendar.hasSources()) return;
        if (loading) {
            // The running retrieval asked for another period; this one follows right after it.
            pending = true;
            return;
        }
        refresh();
    }

    private void refresh() {
        if (loading || !calendar.hasSources()) {
            if (!calendar.hasSources()) {
                actionNote = "Keine Quelle für den automatischen Abruf angebunden. Kalendertabellen lassen sich über „Tabelle einfügen …“ übernehmen.";
                renderStatus();
            }
            return;
        }
        loading = true;
        renderStatus();
        EventQuery query = query();
        context.worker().execute(() -> {
            try {
                calendar.refresh(query);
            } catch (RuntimeException | LinkageError failure) {
                // Each source reports its own failure; anything else must not take the view down.
            }
            Platform.runLater(() -> {
                loading = false;
                if (closed) return;
                reload();
                if (pending) {
                    pending = false;
                    refresh();
                    return;
                }
                // A source that stopped before its end is asked again soon, otherwise the next look is a quarter of an hour away.
                boolean more = calendar.sourceStates().stream().anyMatch(SourceState::more);
                again.setDuration(more ? CONTINUE_AFTER : LOOK_AGAIN_AFTER);
                again.playFromStart();
            });
        });
    }

    // --- Filters ---------------------------------------------------------------------------------

    private void periodChanged() {
        boolean free = span.isSelected();
        from.setDisable(!free);
        to.setDisable(!free);
        if (!adjusting) {
            reload();
            fetch();
        }
    }

    private EventQuery query() {
        LocalDate day = LocalDate.now(calendar.clock());
        EventQuery base;
        if (today.isSelected()) {
            base = EventQuery.day(day);
        } else if (week.isSelected()) {
            // The coming seven days including today, so the rest of the running week is not hidden.
            base = EventQuery.between(day, day.plusDays(7));
        } else {
            LocalDate first = from.getValue() == null ? day : from.getValue();
            LocalDate last = to.getValue() == null || to.getValue().isBefore(first) ? first : to.getValue();
            base = EventQuery.between(first, last);
        }
        Set<EventKind> kinds = EnumSet.noneOf(EventKind.class);
        if (earnings.isSelected()) kinds.addAll(List.of(EventKind.EARNINGS_RELEASE, EventKind.EARNINGS_CALL));
        if (dividends.isSelected()) kinds.addAll(List.of(EventKind.EX_DIVIDEND, EventKind.DIVIDEND_PAYMENT));
        if (meetings.isSelected()) kinds.add(EventKind.GENERAL_MEETING);
        if (economic.isSelected()) kinds.add(EventKind.ECONOMIC_RELEASE);
        return base.ofKinds(kinds);
    }

    private boolean anyKind() {
        return earnings.isSelected() || dividends.isSelected() || meetings.isSelected() || economic.isSelected();
    }

    private Optional<EventSubject> selectedSubject() {
        if (instrument == null) return Optional.empty();
        EventSubject subject = EventSubject.company(instrument.symbol(), instrument.isin(), instrument.name());
        return subject.company() ? Optional.of(subject) : Optional.empty();
    }

    private void refreshScopes() {
        List<String> options = new ArrayList<>();
        options.add(MARKET);
        options.add(SELECTED);
        calendar.groupNames().forEach(name -> options.add(GROUP_PREFIX + name));
        calendar.industries().forEach(name -> options.add(INDUSTRY_PREFIX + name));
        if (options.equals(scope.getItems())) return;
        adjusting = true;
        try {
            String current = scope.getValue();
            scope.getItems().setAll(options);
            scope.setValue(current != null && options.contains(current) ? current : MARKET);
        } finally {
            adjusting = false;
        }
    }

    // --- Rendering -------------------------------------------------------------------------------

    private void reload() {
        if (closed || adjusting) return;
        refreshScopes();
        EventQuery query = query();
        String chosen = scope.getValue() == null ? MARKET : scope.getValue();
        Optional<EventSubject> subject = selectedSubject();
        Optional<HoldingPeriod> holding = holding();
        List<CalendarEntry> entries;
        String scopeNote = "";
        if (!anyKind()) {
            entries = List.of();
            scopeNote = "Keine Ereignisart gewählt.";
        } else if (chosen.equals(SELECTED)) {
            if (subject.isEmpty()) {
                entries = List.of();
                scopeNote = "Kein Wert ausgewählt.";
            } else {
                entries = calendar.entries(query).stream().filter(entry -> entry.subject().sameAs(subject.get())).toList();
                scopeNote = outlook(subject.get());
            }
        } else if (chosen.startsWith(GROUP_PREFIX)) {
            Set<String> members = calendar.group(chosen.substring(GROUP_PREFIX.length()));
            entries = calendar.entries(query.forSubjects(members));
            if (members.isEmpty()) scopeNote = "Die Liste „" + chosen.substring(GROUP_PREFIX.length()) + "“ ist leer.";
        } else if (chosen.startsWith(INDUSTRY_PREFIX)) {
            entries = calendar.entries(query.inIndustry(chosen.substring(INDUSTRY_PREFIX.length())));
        } else {
            entries = calendar.entries(query);
        }
        Row before = table.getSelectionModel().getSelectedItem();
        table.getItems().setAll(entries.stream().map(entry -> new Row(entry, holding.map(period -> EventExposure.of(entry.timing(), period)).orElse(null))).toList());
        if (before != null) {
            table.getItems().stream().filter(row -> row.entry().id().equals(before.entry().id())).findFirst()
                    .ifPresent(row -> table.getSelectionModel().select(row));
        }
        title.set(chosen.equals(SELECTED) && instrument != null ? "Ereigniskalender · " + instrument.name() : "Ereigniskalender");
        updateWatch(chosen.equals(SELECTED) ? subject : Optional.empty(), holding);
        renderHint(query, scopeNote);
        showPeers();
        renderStatus();
    }

    private String outlook(EventSubject subject) {
        String key = !subject.isin().isEmpty() ? subject.isin() : subject.symbol();
        EarningsOutlook outlook = calendar.earnings(key);
        if (outlook.next().isPresent()) {
            CalendarEntry next = outlook.next().get();
            return "Nächster Bericht: " + EventText.day(next.timing()) + " " + EventText.time(next.timing()) + " · " + next.status().label()
                    + " · Quelle " + next.source().name() + (next.conflicting() ? " · Widerspruch: " + next.conflict() : "");
        }
        if (outlook.undated().isPresent()) {
            return "Nächster Bericht unbekannt; Quelle nennt „" + outlook.undated().get().timing().rawText() + "“ ohne eindeutiges Datum.";
        }
        return outlook.last().map(last -> "Nächster Bericht unbekannt; letzter bekannter Bericht " + EventText.day(last.timing()) + ".")
                .orElse("Kein Berichtstermin bekannt.");
    }

    /** What the list cannot say: kinds without coverage and failed or empty retrievals. */
    private void renderHint(EventQuery query, String scopeNote) {
        List<String> parts = new ArrayList<>();
        if (!scopeNote.isEmpty()) parts.add(scopeNote);
        if (anyKind()) {
            Set<EventKind> uncovered = calendar.uncovered(query);
            List<String> missing = new ArrayList<>();
            if (earnings.isSelected() && uncovered.contains(EventKind.EARNINGS_RELEASE)) missing.add("Quartalszahlen");
            if (dividends.isSelected() && uncovered.contains(EventKind.EX_DIVIDEND)) missing.add("Ex-Dividenden-Tage");
            if (economic.isSelected() && uncovered.contains(EventKind.ECONOMIC_RELEASE)) missing.add("Wirtschaftsdaten");
            if (!missing.isEmpty()) {
                parts.add("Für " + String.join(", ", missing) + " ist der Zeitraum nicht vollständig durch eine Quelle abgedeckt."
                        + " Ein leerer Tag ist dort kein Beleg für einen ereignisfreien Tag.");
            }
        }
        for (SourceState state : calendar.sourceStates()) {
            if (state.warning()) parts.add(state.name() + ": " + state.message());
        }
        hint.setText(String.join("\n", parts));
        hint.setVisible(!parts.isEmpty());
    }

    private void renderStatus() {
        List<String> parts = new ArrayList<>();
        if (loading) parts.add("Quellen werden abgerufen …");
        parts.add(table.getItems().size() + " Ereignisse");
        long conflicts = table.getItems().stream().filter(row -> row.entry().conflicting()).count();
        if (conflicts > 0) parts.add(conflicts + " mit widersprüchlichen Angaben");
        Instant latest = calendar.sourceStates().stream().map(SourceState::lastSuccess).filter(java.util.Objects::nonNull)
                .max(Instant::compareTo).orElse(null);
        if (latest != null) parts.add("Stand " + EventText.stamp(latest));
        if (!importNote.isEmpty()) parts.add(importNote);
        if (!actionNote.isEmpty()) parts.add(actionNote);
        parts.add("Zeiten in " + ZoneId.systemDefault().getId() + ", Markttage in der Zeitzone des Marktes");
        String text = String.join(" · ", parts);
        status.setText(text);
        status.setTooltip(new Tooltip(text));
    }

    private void showPeers() {
        Row selected = table.getSelectionModel().getSelectedItem();
        boolean ownScope = SELECTED.equals(scope.getValue());
        Optional<EventSubject> subject = selected != null && selected.entry().subject().company() ? Optional.of(selected.entry().subject())
                : ownScope ? selectedSubject() : Optional.empty();
        String industry = subject.map(calendar::industryOf).orElse("");
        if (subject.isEmpty() || industry.isEmpty() || !earnings.isSelected()) {
            peersBox.setVisible(false);
            return;
        }
        EventQuery query = query();
        // Peers matter around the own date too, so the span reaches a little beyond the list.
        LocalDate last = query.to().isBefore(query.from().plusDays(14)) ? query.from().plusDays(14) : query.to();
        Optional<HoldingPeriod> holding = holding();
        List<CalendarEntry> entries = calendar.peerEarnings(subject.get(), query.from(), last);
        peers.getItems().setAll(entries.stream().map(entry -> new Row(entry, holding.map(period -> EventExposure.of(entry.timing(), period)).orElse(null))).toList());
        peersCaption.setText("Berichtstermine der Branche „" + industry + "“ ohne " + subject.get().display() + " · "
                + EventText.DATE.format(query.from()) + " bis " + EventText.DATE.format(last) + " · größte zuerst");
        peersBox.setVisible(true);
    }

    // --- Holding period --------------------------------------------------------------------------

    /** The holding period from the three fields; empty while the entry is missing or unreadable. */
    Optional<HoldingPeriod> holding() {
        ZoneId zone = ZoneId.systemDefault();
        Optional<EventText.Moment> entry = EventText.moment(entryField.getText());
        mark(entryField, entry.isEmpty() && !entryField.getText().isBlank());
        Optional<EventText.Moment> earliest = EventText.moment(exitFromField.getText());
        mark(exitFromField, earliest.isEmpty() && !exitFromField.getText().isBlank());
        Optional<EventText.Moment> latest = EventText.moment(exitToField.getText());
        mark(exitToField, latest.isEmpty() && !exitToField.getText().isBlank());
        if (entry.isEmpty()) return Optional.empty();
        Instant start = entry.get().start(zone);
        try {
            if (earliest.isEmpty() && latest.isEmpty()) return Optional.of(HoldingPeriod.open(start));
            // A day without a time is an exit some time on that day.
            Instant first = earliest.map(moment -> moment.start(zone)).orElseGet(() -> latest.get().start(zone));
            Instant second = latest.map(moment -> moment.end(zone)).orElseGet(() -> earliest.get().end(zone));
            return Optional.of(HoldingPeriod.exitBetween(start, first, second));
        } catch (IllegalArgumentException order) {
            mark(exitFromField, true);
            mark(exitToField, true);
            return Optional.empty();
        }
    }

    private static void mark(TextField field, boolean invalid) {
        field.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("invalid"), invalid);
    }

    /** With a selected security and a holding period, date changes of its events arrive as one hint each. */
    private void updateWatch(Optional<EventSubject> subject, Optional<HoldingPeriod> holding) {
        if (subject.isPresent() && holding.isPresent()) {
            boolean same = watch.original(watchId).map(original -> original.subject().sameAs(subject.get())
                    && original.holding().equals(holding.get())).orElse(false);
            if (!same) {
                watch.watch(watchId, subject.get(), holding.get());
                notices.getChildren().clear();
                notices.setVisible(false);
            }
        } else {
            watch.unwatch(watchId);
        }
    }

    private void addNotice(EventNotice notice) {
        Label text = new Label(EventText.stamp(notice.change().knownAt()) + " · " + notice.text() + " Der Hinweis sperrt keine Order.");
        text.setWrapText(true);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        IconButton dismiss = new IconButton(Icons.CLOSE, "Hinweis schließen");
        HBox row = new HBox(6, text, dismiss);
        row.getStyleClass().add("event-notice");
        dismiss.setOnAction(event -> {
            notices.getChildren().remove(row);
            notices.setVisible(!notices.getChildren().isEmpty());
        });
        notices.getChildren().add(row);
        notices.setVisible(true);
    }

    // --- Table -----------------------------------------------------------------------------------

    private void buildTable(TableView<Row> view, boolean full) {
        view.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<Row, String> day = column("Datum", 112, row -> EventText.day(row.entry().timing()));
        day.setMinWidth(108);
        view.getColumns().add(day);
        TableColumn<Row, String> time = column("Zeit", 200, row -> EventText.time(row.entry().timing()));
        time.setMinWidth(150);
        view.getColumns().add(time);
        TableColumn<Row, String> symbol = column("Wert", 70, row -> row.entry().subject().company() ? row.entry().subject().display() : row.entry().subject().country());
        symbol.setMinWidth(58);
        view.getColumns().add(symbol);
        view.getColumns().add(column("Name", 170, row -> EventText.name(row.entry())));
        if (full) view.getColumns().add(column("Ereignis", 120, row -> row.entry().kind().label()));
        view.getColumns().add(column("Status", 130, row -> EventText.status(row.entry())));
        if (full) view.getColumns().add(column("Angaben", 200, row -> EventText.details(row.entry())));
        TableColumn<Row, String> cap = column("Marktkap.", 96, row -> EventText.marketCap(row.entry().subject()));
        cap.setMinWidth(84);
        view.getColumns().add(cap);
        TableColumn<Row, String> exposure = column("Haltezeitraum", 104, row -> row.exposure() == null ? "" : row.exposure().label());
        exposure.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                getStyleClass().removeAll("event-inside", "event-possibly");
                if (!empty && EventExposure.INSIDE.label().equals(item)) getStyleClass().add("event-inside");
                if (!empty && EventExposure.POSSIBLY.label().equals(item)) getStyleClass().add("event-possibly");
            }
        });
        view.getColumns().add(exposure);
        view.getColumns().add(column("Quelle", 170, row -> EventText.source(row.entry())));
        if (full) {
            TableColumn<Row, String> conflict = column("Hinweis", 150, row -> row.entry().conflicting() ? "Widerspruch: " + row.entry().conflict() : "");
            conflict.getStyleClass().add("event-conflict-column");
            view.getColumns().add(conflict);
        }
        view.setRowFactory(tableView -> {
            TableRow<Row> row = new TableRow<>() {
                @Override protected void updateItem(Row item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().removeAll("event-today", "event-past");
                    if (empty || item == null) {
                        setTooltip(null);
                        return;
                    }
                    CalendarEntry.When when = item.entry().when(calendar.clock().instant());
                    if (when == CalendarEntry.When.TODAY) getStyleClass().add("event-today");
                    if (when == CalendarEntry.When.PAST) getStyleClass().add("event-past");
                    Tooltip tooltip = new Tooltip(EventText.tooltip(item.entry()));
                    tooltip.setWrapText(true);
                    tooltip.setMaxWidth(520);
                    setTooltip(tooltip);
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) open(row.getItem().entry().subject());
            });
            return row;
        });
    }

    private static TableColumn<Row, String> column(String name, double width, Function<Row, String> value) {
        TableColumn<Row, String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        // The calendar's order (day, then market capitalisation) is the order of the list.
        column.setSortable(false);
        return column;
    }

    /** Opens the company's chart; a bare symbol is only used when the broker's search answers it unambiguously. */
    private void open(EventSubject subject) {
        if (!subject.company()) return;
        if (context.connection().state() != ConnectionController.State.CONNECTED) {
            actionNote = "Für Kurse und Charts mit dem Broker verbinden.";
            renderStatus();
            return;
        }
        context.worker().execute(() -> {
            String message;
            Instrument found = null;
            try {
                if (!subject.isin().isEmpty()) {
                    found = context.overview().findInstruments(subject.isin()).instruments().stream().findFirst().orElse(null);
                } else {
                    List<Instrument> matches = context.overview().findInstruments(subject.symbol()).instruments().stream()
                            .filter(candidate -> candidate.symbol().equalsIgnoreCase(subject.symbol())).toList();
                    if (matches.size() == 1) found = matches.get(0);
                }
                message = found == null ? subject.display() + ": beim Broker nicht eindeutig gefunden. Bitte über die Suche öffnen." : "";
            } catch (RuntimeException failure) {
                message = failure.getMessage() == null ? "Suche fehlgeschlagen." : failure.getMessage();
            }
            Instrument result = found;
            String note = message;
            Platform.runLater(() -> {
                if (closed) return;
                actionNote = note;
                renderStatus();
                if (result != null) workspace.execute(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.CHART, result, null));
            });
        });
    }

    private static ToggleButton pill(String text, String id) {
        ToggleButton button = new ToggleButton(text);
        button.setId(id);
        button.getStyleClass().add("pill");
        button.setFocusTraversable(false);
        return button;
    }

    private static TextField field(String id, String prompt) {
        TextField field = new TextField();
        field.setId(id);
        field.setPromptText(prompt);
        field.setTooltip(new Tooltip(prompt + " · Format TT.MM.JJJJ HH:mm in Ortszeit; ohne Uhrzeit gilt der ganze Tag"));
        return field;
    }

    @Override public void close() {
        closed = true;
        again.stop();
        watch.unwatch(watchId);
        try {
            calendarSubscription.close();
            noticeSubscription.close();
        } catch (Exception ignored) {
            // Removing listeners cannot fail in a way that matters on close.
        }
    }
}
