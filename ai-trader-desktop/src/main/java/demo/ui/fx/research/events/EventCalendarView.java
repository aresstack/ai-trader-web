package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarScope;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.DaySlot;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.EventTableImport;
import com.aresstack.aitrader.application.events.ItemBrief;
import com.aresstack.aitrader.application.events.SourceState;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.events.EventSubject;
import demo.ui.fx.panel.ListPick;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.OnScreen;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.ObservableMap;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The calendar of what moves prices: company reports, central banks and economic figures, dividends and expiry days,
 * a week at a glance, as a list or a month. The own securities come first and are marked, big names are bigger, times
 * are German. A click on a date says what to reckon with and what came of it before.
 */
public final class EventCalendarView extends BorderPane implements AutoCloseable {
    /** So much width the five days of a week need beside each other. */
    private static final double DATES_WIDTH = 5 * WeekBoard.NARROWEST_DAY + 12;
    private static final double DETAIL_WIDTH = 320, DETAIL_HEIGHT = 280;
    /** From this width on the details stand beside the dates, and without a chosen date what counts in the week. */
    static final double BESIDE = DATES_WIDTH + 250;
    /** Narrower windows put them below, and low ones in place of the dates until they are closed. */
    static final double BELOW = 560;
    /** So many reports beside the own ones get their history read, the ones everybody talks about. */
    private static final int HISTORIES = 12;
    /** How far ahead the next date is looked for when the shown days have none. */
    private static final int NEXT = 120;

    private final EventDesk desk;
    private final EventChoices choices;
    private final EventActions actions;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("Ereigniskalender");
    private final IconButton back = AdvisorMay.press(new IconButton(Icons.ARROW_LEFT, "Eine Woche zurück"));
    private final IconButton forward = AdvisorMay.press(new IconButton(Icons.ARROW_RIGHT, "Eine Woche weiter"));
    private final Button now = AdvisorMay.press(new Button("Heute"));
    private final Label period = new Label();
    private final ChoiceMenu<EventChoices.Layout> layout = new ChoiceMenu<>("Ansicht");
    private final ChoiceMenu<CalendarSelection> selection = new ChoiceMenu<>("Welche Termine");
    private final EventScope scope;
    private final EventStand stand = new EventStand();
    private final Label note = new Label();
    private final PauseTransition noteEnds = new PauseTransition(Duration.seconds(8));
    private final ContextMenu moreMenu = new ContextMenu();

    private final WeekBoard week;
    private final MonthBoard month;
    private final EventList list;
    private final ScrollPane weekScroll = new ScrollPane(), monthScroll = new ScrollPane();
    private final EmptyState empty = new EmptyState(Icons.CALENDAR, "");
    private final StackPane main = new StackPane();
    private final EventDetail detail;
    private final EventDigest digest;
    private final EventSplit split;

    private final List<AutoCloseable> subscriptions = new ArrayList<>();
    /** Many answers arrive together; the window looks at them once. */
    private final PauseTransition soon = new PauseTransition(Duration.millis(120));
    private final PauseTransition briefs = new PauseTransition(Duration.millis(120));
    /** Midnight passes while the window is open: today moves on. */
    private final PauseTransition clock = new PauseTransition(Duration.minutes(1));
    private LocalDate start;
    private LocalDate today;
    private EventPage page;
    private CalendarItem chosen;
    /** What the security shown in the linked windows and the companies it belongs to are called in the dates. */
    private Set<String> followed = Set.of();
    private final ListPick<CalendarItem> picks;
    /** Where the dates are scrolled to once they are there; null for nowhere in particular. */
    private Runnable reveal;
    /** The date another window asked for, until its days are there; null for none. */
    private EventDesk.Wanted wanted;
    /** Numbers of the look at the calendar begun last and of the one shown. */
    private long asked, answered;
    /** A reminder came or went: the tiles are made anew although the dates are the same. */
    private boolean belled;
    private boolean closed, atToday = true;
    private final EventPresentation presentation = new EventPresentation(this);

    /** What a click on a date does, wherever it is shown. */
    private final EventTile.Clicks clicks = new EventTile.Clicks() {
        @Override public void choose(CalendarItem item) {
            EventCalendarView.this.choose(item);
        }

        @Override public void menu(CalendarItem item, Node owner, double screenX, double screenY) {
            actions.menu(item, owner, screenX, screenY);
        }
    };

    EventCalendarView(EventDesk desk, EventChoices choices, FxWorkspace workspace) {
        this.desk = desk;
        this.choices = choices;
        actions = new EventActions(desk, workspace, this::tell);
        scope = new EventScope(workspace, selection, () -> {
            // What was said about the country before is no longer so.
            tell("");
            load();
        });
        today = desk.today();
        start = EventPage.start(choices.layout(), EventPage.opening(today));
        getStyleClass().add("event-calendar");
        // A small name stands alone, unless nobody would guess what happens: a meeting, a split, a first day at the exchange.
        week = new WeekBoard(item -> tile(item, item.size() == CalendarItem.Size.SMALL && !CalendarSelection.COMPANY.shows(item)), this::openInList, this::scrollToToday);
        month = new MonthBoard(item -> tile(item, true), this::openWeek);
        list = new EventList(subject -> desk.history().known(subject).orElse(null), clicks);
        rule(ListPick.in(list, workspace, actions::transfer));
        picks = rule(ListPick.tiles(this, workspace, () -> page == null ? List.of() : page.chosen(), actions::transfer));
        detail = new EventDetail(desk, actions, clicks, this::closeDetail);
        digest = new EventDigest(this::brief, clicks);

        setTop(new VBox(toolbar(), noteLine()));
        board(weekScroll, week);
        board(monthScroll, month);
        weekScroll.viewportBoundsProperty().addListener((observable, before, bounds) -> week.setRoom(bounds.getHeight()));
        monthScroll.viewportBoundsProperty().addListener((observable, before, bounds) -> month.setRoom(bounds.getHeight()));
        empty.loading("Termine werden gelesen");
        main.getChildren().setAll(empty);
        main.setMinSize(0, 0);
        split = new EventSplit(size -> choices.side(beside(), size));
        split.show(main, null, true, DETAIL_WIDTH, 0);
        setCenter(split);
        widthProperty().addListener((observable, before, width) -> arrange());
        heightProperty().addListener((observable, before, height) -> arrange());
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && chosen != null) {
                closeDetail();
                event.consume();
            }
        });

        soon.setOnFinished(event -> load());
        briefs.setOnFinished(event -> renewBriefs());
        clock.setOnFinished(event -> {
            if (!desk.today().equals(today)) load();
            clock.playFromStart();
        });
        clock.play();
        subscriptions.add(desk.calendar().onChange(changes -> later(soon)));
        subscriptions.add(desk.onOwnChange(() -> later(soon)));
        subscriptions.add(desk.upkeep().onChange(() -> Platform.runLater(() -> {
            showStand();
            // Nothing was found: then nobody else says that the reading is over.
            if (!closed && !desk.upkeep().busy() && page != null && page.all().isEmpty()) load();
        })));
        subscriptions.add(desk.history().onChange(subject -> later(briefs)));
        subscriptions.add(desk.onConnection(() -> {
            if (chosen != null) detail.refresh();
        }));
        Subscription reminders = actions.onReminders(() -> Platform.runLater(() -> {
            belled = true;
            load();
        }));
        if (reminders != null) subscriptions.add(reminders::close);
        desk.upkeep().read(query());
        load();
        // A calendar left open in another perspective must not take the date the one before the user is asked for.
        subscriptions.add(desk.onWanted(() -> {
            if (OnScreen.seen(this)) showWanted();
        }));
        subscriptions.add(OnScreen.follow(this, seen -> {
            if (seen) showWanted();
        }));
        showWanted();
    }

    public ObservableValue<String> titleProperty() {
        return title.getReadOnlyProperty();
    }

    // --- The row above the dates ---------------------------------------------------------------

    private Node toolbar() {
        back.setId("events-back");
        back.setOnAction(event -> turn(-1));
        forward.setId("events-forward");
        forward.setOnAction(event -> turn(1));
        now.setId("events-today");
        now.setFocusTraversable(false);
        now.setMinWidth(Region.USE_PREF_SIZE);
        now.setOnAction(event -> goTo(EventPage.opening(desk.today())));
        period.setId("events-period");
        period.getStyleClass().add("event-period");
        period.setMinWidth(Region.USE_PREF_SIZE);
        layout.setId("events-layout");
        for (EventChoices.Layout choice : EventChoices.Layout.values()) layout.add(choice, choice.label());
        layout.setWanted(choices.layout());
        layout.setOnChosen(choice -> {
            choices.layout(choice);
            goTo(page != null && page.contains(today) ? EventPage.opening(today) : start);
        });
        selection.setId("events-selection");
        for (CalendarSelection choice : CalendarSelection.values()) selection.add(choice, choice.label());
        CalendarSelection before = choices.selection();
        selection.setWanted(before == null ? CalendarSelection.MINE : before);
        ownAvailable(true);
        selection.setOnChosen(this::select);
        IconButton more = AdvisorMay.open(new IconButton(Icons.MORE, "Weitere Befehle"), this::commands);
        more.setId("events-more");
        more.setOnAction(event -> {
            moreMenu.getItems().setAll(commands());
            moreMenu.show(more, Side.BOTTOM, 0, 2);
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        FitRow row = new FitRow(Ui.GAP);
        row.getStyleClass().addAll("toolbar", "event-toolbar");
        row.setAlignment(Pos.CENTER_LEFT);
        // In a narrow window the heads of the days still say which week it is, and the arrows lead back to today.
        Node today = row.givesWay(now, Ui.GAP), shown = row.givesWay(period, Ui.GAP);
        row.getChildren().addAll(back, today, forward, shown, spacer, selection, layout, stand, more);
        return row;
    }

    private Node noteLine() {
        note.setId("events-note");
        note.getStyleClass().add("event-hint");
        note.setWrapText(true);
        note.setMaxWidth(Double.MAX_VALUE);
        note.managedProperty().bind(note.visibleProperty());
        note.setVisible(false);
        noteEnds.setOnFinished(event -> note.setVisible(false));
        return note;
    }

    /** One sentence about what the last click did; it goes by itself. */
    private void tell(String text) {
        note.setText(text);
        note.setVisible(!text.isEmpty());
        if (!text.isEmpty()) noteEnds.playFromStart();
    }

    private List<MenuItem> commands() {
        MenuItem save = new MenuItem("Gezeigte Termine als Kalenderdatei speichern …");
        save.setOnAction(event -> actions.export(page == null ? List.of() : page.chosen(), "Termine " + period.getText(), getScene().getWindow()));
        save.setDisable(page == null || page.chosen().isEmpty());
        MenuItem read = new MenuItem("Jetzt neu lesen");
        read.setOnAction(event -> desk.upkeep().read(query()));
        MenuItem take = new MenuItem("Tabelle einfügen …");
        take.setOnAction(event -> new EventImportDialog(this::importTable, desk.calendar().clock()).show(getScene().getWindow()));
        List<MenuItem> items = new ArrayList<>(List.of(save, read, new SeparatorMenuItem(), take));
        if (layout.value() == EventChoices.Layout.LIST) items.add(1, list.columns().menu());
        return items;
    }

    private void select(CalendarSelection what) {
        selection.setWanted(what);
        choices.selection(what);
        tell("");
        load();
    }

    /** @param owned whether one of the own values belongs to the chosen country and line of business */
    private void ownAvailable(boolean owned) {
        boolean own = !desk.own().isEmpty();
        selection.setAvailable(CalendarSelection.MINE, own && owned, CalendarSelection.MINE.label(),
                own ? "keiner " + CalendarScope.from(scope.chosen()) : "Depot und Watchlists sind leer");
    }

    /** The window is narrowed to a country and a line of business now, chosen here or in a window linked with it. */
    void narrow(MarketScope chosen) {
        scope.heard(chosen);
    }

    /** Why the dates cannot be narrowed to one of them as things stand; for the title. */
    ObservableMap<MarketScope.Part, String> gaps() {
        return scope.gaps();
    }

    private void showStand() {
        if (!closed) stand.show(desk.calendar(), desk.upkeep().busy());
    }

    // --- Which days ----------------------------------------------------------------------------

    private void turn(int steps) {
        goTo(EventPage.step(layout.value(), start, steps));
    }

    /** Shows the week or month of a day. */
    private void goTo(LocalDate day) {
        start = EventPage.start(layout.value(), day);
        atToday = true;
        desk.upkeep().read(query());
        load();
    }

    /** Another window has asked for a date: its days are shown, and the date is chosen as soon as they are there. */
    private void showWanted() {
        EventDesk.Wanted date = desk.takeWanted();
        if (date == null) return;
        wanted = date;
        if (layout.value() == EventChoices.Layout.LIST) reveal = () -> list.reveal(date.day(), null);
        goTo(date.day());
    }

    private void openWeek(LocalDate day) {
        layout.setWanted(EventChoices.Layout.WEEK);
        choices.layout(EventChoices.Layout.WEEK);
        goTo(day);
    }

    /** A part of a day has more dates than a board can hold: the list has them all. */
    private void openInList(LocalDate day, DaySlot slot) {
        layout.setWanted(EventChoices.Layout.LIST);
        reveal = () -> list.reveal(day, slot);
        goTo(day);
    }

    private EventQuery query() {
        EventPage.Span span = EventPage.span(layout.value(), start);
        return EventQuery.between(span.from(), span.to());
    }

    /** Gathers the chosen dates in the background; what is shown stays until they are there. */
    private void load() {
        if (closed) return;
        soon.stop();
        today = desk.today();
        if (desk.own().isEmpty()) ownAvailable(false);
        EventChoices.Layout shape = layout.value();
        CalendarSelection wish = selection.wanted();
        MarketScope narrowed = scope.chosen();
        EventPage.Span span = EventPage.span(shape, start);
        LocalDate day = today;
        period.setText(EventPage.text(shape, span, day));
        back.setTooltipText(shape == EventChoices.Layout.MONTH ? "Einen Monat zurück" : "Eine Woche zurück");
        forward.setTooltipText(shape == EventChoices.Layout.MONTH ? "Einen Monat weiter" : "Eine Woche weiter");
        now.setDisable(start.equals(EventPage.start(shape, EventPage.opening(day))));
        showStand();
        long number = ++asked;
        EventPage before = page;
        try {
            desk.worker().execute(() -> {
                List<CalendarItem> dates = desk.between(span.from(), span.to());
                EventScope.Narrowed found = EventScope.Narrowed.of(desk.scope(), narrowed, wish, desk.own(), dates);
                EventPage fresh = EventPage.of(shape, found.selection(), day, span, found.scope(), found.within(), dates);
                CalendarItem next = fresh.chosen().isEmpty() ? next(fresh, day) : null;
                // What is on the screen stays there: nobody wants a tile to be replaced under the mouse.
                boolean same = !fresh.chosen().isEmpty() && fresh.equals(before);
                Platform.runLater(() -> {
                    if (closed || number != asked) return;
                    narrowed(found, wish);
                    show(fresh, next, same && page == before);
                });
                // The dates go first: what there is to choose shows only once somebody opens the list.
                EventScope.Offer offer = EventScope.Offer.of(desk.scope(), narrowed, found, dates);
                Platform.runLater(() -> {
                    if (closed || number != asked) return;
                    scope.show(offer);
                    answered = number;
                });
            });
        } catch (RuntimeException rejected) {
            // The program is closing.
        }
    }

    /** The next date of what is chosen after the shown days; null when none is known. */
    private CalendarItem next(EventPage shown, LocalDate today) {
        LocalDate from = shown.to().isBefore(today) ? today : shown.to().plusDays(1);
        return desk.scope().narrow(desk.between(from, from.plusDays(NEXT)), shown.scope()).stream().filter(shown.selection()::shows).min(CalendarItems.BY_TIME).orElse(null);
    }

    /** Whether own values are among what is chosen, and what of it has no effect; a choice made here that leaves none of them says so. */
    private void narrowed(EventScope.Narrowed found, CalendarSelection wish) {
        ownAvailable(found.owned());
        scope.show(found);
        if (scope.chosenHere() && wish == CalendarSelection.MINE && !found.owned() && !desk.own().isEmpty()) {
            tell("Keiner deiner Werte kommt " + CalendarScope.from(scope.chosen()) + ", deshalb steht hier „" + found.selection().label() + "“.");
        }
    }

    // --- Showing them --------------------------------------------------------------------------

    /** @param same the dates are those that are shown already */
    private void show(EventPage fresh, CalendarItem next, boolean same) {
        page = fresh;
        histories(fresh);
        if (!same || belled) {
            belled = false;
            Node content = content(fresh, next);
            if (main.getChildren().size() != 1 || main.getChildren().get(0) != content) main.getChildren().setAll(content);
            digest.show(fresh);
        }
        boolean led = false;
        if (wanted != null) {
            String entry = wanted.entryId();
            CalendarItem there = fresh.all().stream().filter(item -> item.entries().stream().anyMatch(known -> known.id().equals(entry))).findFirst().orElse(wanted.item());
            wanted = null;
            if (there != null) {
                led = true;
                chosen = there;
                if (reveal == null) reveal = () -> bring(there.id());
            }
        }
        if (chosen != null) {
            // The same date with what has come in since: a result, another day, another hour.
            String id = chosen.id();
            CalendarItem renewed = fresh.all().stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
            if (renewed != null) chosen = renewed;
            if (renewed != null || led) detail.show(chosen);
        }
        mark();
        arrange();
        if (atToday) {
            atToday = false;
            Platform.runLater(this::scrollToToday);
        }
        if (reveal != null) {
            Platform.runLater(reveal);
            reveal = null;
        }
    }

    private Node content(EventPage fresh, CalendarItem next) {
        if (fresh.chosen().isEmpty()) {
            nothing(fresh, next);
            return empty;
        }
        return switch (fresh.layout()) {
            case WEEK -> {
                week.show(fresh);
                yield weekScroll;
            }
            case MONTH -> {
                month.show(fresh);
                yield monthScroll;
            }
            case LIST -> {
                list.show(fresh, chosen == null ? "" : chosen.id());
                yield list;
            }
        };
    }

    private void nothing(EventPage fresh, CalendarItem next) {
        if (fresh.selection() != CalendarSelection.MINE && desk.upkeep().busy() && fresh.all().isEmpty()) {
            empty.loading("Termine werden gelesen").action(null, null);
            return;
        }
        EmptyPage nothing = EmptyPage.of(fresh, next);
        Runnable step = switch (nothing.step()) {
            case NOTHING -> null;
            case THERE -> () -> {
                goTo(next.day());
                choose(next);
            };
            case IMPORTANT -> () -> select(CalendarSelection.IMPORTANT);
            case ALL -> () -> select(CalendarSelection.ALL);
            case UNFILTERED -> scope::everything;
        };
        empty.show(Icons.CALENDAR, nothing.sentence()).action(step == null ? null : nothing.step().label(), step);
    }

    private static void board(ScrollPane scroll, Region board) {
        scroll.setContent(board);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("event-scroll");
    }

    private void scrollToToday() {
        weekScroll.applyCss();
        weekScroll.layout();
        double height = week.getHeight() - weekScroll.getViewportBounds().getHeight();
        weekScroll.setVvalue(height <= 0 ? 0 : Math.min(1, week.todayAt() / height));
        if (page != null && page.layout() == EventChoices.Layout.LIST && page.contains(today)) list.reveal(today, null);
    }

    private EventTile tile(CalendarItem item, boolean oneLine) {
        EventTile tile = new EventTile(item, brief(item), oneLine, actions.reminded(item), today, clicks);
        picks.tile(tile, item);
        return tile;
    }

    /** A date passes its security on in the list as in the week and the month. Of several dates of a company the next one is framed. */
    private ListPick<CalendarItem> rule(ListPick<CalendarItem> dates) {
        return dates.by(CalendarItem::id).everyRow().does(actions::pick).also(this::follows).prefer(item -> !item.day().isBefore(today));
    }

    private boolean follows(CalendarItem item) {
        return item.group().security() && item.entries().stream().anyMatch(entry -> followed.contains(entry.subject().isin()) || followed.contains(entry.subject().symbol()));
    }

    private ItemBrief brief(CalendarItem item) {
        EarningsRecord record = item.group() == CalendarItem.Group.REPORT ? desk.history().known(item.entry().subject()).orElse(null) : null;
        return ItemBrief.of(item, record);
    }

    /** Reads the former reports of the own values and of the names everybody watches; the rest is read on a click. */
    private void histories(EventPage fresh) {
        List<EventSubject> wanted = new ArrayList<>();
        fresh.within().stream().filter(item -> item.group() == CalendarItem.Group.REPORT).filter(item -> item.mine() || item.size() == CalendarItem.Size.LARGE)
                .sorted(CalendarItems.BY_IMPORTANCE).limit(HISTORIES).forEach(item -> wanted.add(item.entry().subject()));
        // The one asked for last is read first, and the own values stand at the top of the list.
        for (int index = wanted.size() - 1; index >= 0; index--) desk.history().request(wanted.get(index));
    }

    private void renewBriefs() {
        if (closed || page == null) return;
        for (CalendarItem item : page.chosen()) {
            if (item.group() != CalendarItem.Group.REPORT) continue;
            EventTile tile = page.layout() == EventChoices.Layout.WEEK ? week.tile(item.id()) : page.layout() == EventChoices.Layout.MONTH ? month.tile(item.id()) : null;
            if (tile != null) tile.brief(brief(item));
        }
        if (page.layout() == EventChoices.Layout.LIST) list.refreshBriefs();
        digest.refresh();
        if (chosen != null) detail.refresh();
    }

    // --- The chosen date -----------------------------------------------------------------------

    private void choose(CalendarItem item) {
        chosen = item;
        detail.show(item);
        mark();
        arrange();
    }

    private void closeDetail() {
        String last = chosen == null ? "" : chosen.id();
        chosen = null;
        mark();
        arrange();
        // In a small window the days come back now, and another window may have led to a date further down.
        if (!last.isEmpty()) Platform.runLater(() -> bring(last));
    }

    /** Scrolls the days just so far that the tile of a date can be seen. */
    private void bring(String id) {
        if (page == null || page.layout() == EventChoices.Layout.LIST) return;
        boolean months = page.layout() == EventChoices.Layout.MONTH;
        ScrollPane scroll = months ? monthScroll : weekScroll;
        scroll.applyCss();
        scroll.layout();
        EventTile tile = months ? month.tile(id) : week.tile(id);
        if (tile == null || !tile.isVisible()) return;
        Region board = months ? month : week;
        double seen = scroll.getViewportBounds().getHeight(), hidden = board.getHeight() - seen;
        if (hidden <= 0) return;
        Bounds at = board.sceneToLocal(tile.localToScene(tile.getLayoutBounds()));
        double top = scroll.getVvalue() * hidden;
        if (at.getMinY() < top) top = at.getMinY() - Ui.GAP;
        else if (at.getMaxY() > top + seen) top = at.getMaxY() + Ui.GAP - seen;
        else return;
        scroll.setVvalue(Math.clamp(top / hidden, 0, 1));
    }

    private void mark() {
        String id = chosen == null ? "" : chosen.id();
        week.choose(id);
        month.choose(id);
        list.choose(id);
    }

    /** The linked windows show this security now; the frame goes to its next date, if that is among the shown days. */
    public void show(Instrument selected) {
        followed = selected == null ? Set.of() : Set.copyOf(desk.links().of(selected).keys());
    }

    // --- Where the details stand ---------------------------------------------------------------

    private boolean beside() {
        return getWidth() >= BESIDE;
    }

    /** Beside the dates in a wide window, below them in a high one, in place of them in a small one. */
    private void arrange() {
        double width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        boolean beside = beside(), below = !beside && height >= BELOW;
        Node side = chosen != null ? detail : beside && page != null ? digest : null;
        double kept = choices.side(beside), size = kept > 0 ? kept : beside ? DETAIL_WIDTH : DETAIL_HEIGHT;
        // Only the preset gives way to the days; what the user has dragged stays as it was dragged.
        split.show(side != null && !beside && !below ? null : main, side, beside, size, beside && kept <= 0 ? DATES_WIDTH : 0);
    }

    // --- Import --------------------------------------------------------------------------------

    /** Takes a copied table into the calendar and reports what was read. */
    EventTableImport.Result importTable(String text, EventTableImport.Request request) {
        EventTableImport.Result result = EventTableImport.read(text, request);
        Instant at = desk.calendar().clock().instant();
        if (result.ok()) {
            desk.calendar().record(result.events(), result.coverage());
            desk.calendar().note(new SourceState(request.sourceName(), SourceState.Status.OK, at, at, result.summary()));
            tell(request.sourceName() + ": " + result.summary());
        } else {
            Instant before = desk.calendar().sourceState(request.sourceName()).map(SourceState::lastSuccess).orElse(null);
            desk.calendar().note(new SourceState(request.sourceName(), SourceState.Status.FAILED, at, before, result.problem()));
        }
        showStand();
        return result;
    }

    // --- For the advisors ----------------------------------------------------------------------

    Presentable presentable() {
        return presentation;
    }

    /** What it shows right now; null before the first dates are there. */
    EventPage page() {
        return page;
    }

    CalendarItem chosen() {
        return chosen;
    }

    EventScope scope() {
        return scope;
    }

    /** Whether something that was chosen is not on the screen yet. */
    boolean loading() {
        return page == null || scope.underway() || answered != asked;
    }

    EventChoices.Layout shape() {
        return layout.value();
    }

    String periodText() {
        return period.getText();
    }

    /** Turns to the week or month this many steps from today on. */
    void ahead(int steps) {
        goTo(EventPage.step(layout.value(), EventPage.start(layout.value(), EventPage.opening(desk.today())), steps));
    }

    /** The dates the user can see without opening anything. */
    List<CalendarItem> visibleItems() {
        if (page == null) return List.of();
        return switch (page.layout()) {
            case WEEK -> week.visibleTiles().stream().map(EventTile::item).toList();
            case MONTH -> month.visibleTiles().stream().map(EventTile::item).toList();
            case LIST -> List.of();
        };
    }

    /** Opens a date for an advisor; gives what to point at. */
    Node point(CalendarItem item) {
        choose(item);
        EventTile tile = page.layout() == EventChoices.Layout.WEEK ? week.tile(item.id()) : page.layout() == EventChoices.Layout.MONTH ? month.tile(item.id()) : null;
        return tile != null && tile.isVisible() && split.shows(main) ? tile : detail;
    }

    /** Back to what the user had open before the advisor pointed at something. */
    void back(CalendarItem before) {
        if (before == null) closeDetail();
        else choose(before);
    }

    private static void later(PauseTransition wait) {
        Platform.runLater(() -> {
            // Runs already: the look that is due sees this change as well.
            if (wait.getStatus() != javafx.animation.Animation.Status.RUNNING) wait.playFromStart();
        });
    }

    @Override public void close() {
        closed = true;
        detail.close();
        for (PauseTransition wait : List.of(soon, briefs, clock, noteEnds)) wait.stop();
        for (AutoCloseable subscription : subscriptions) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // The subscriptions of the calendar throw nothing.
            }
        }
    }
}
