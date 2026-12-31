package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shows the user what {@link Notifications} tells: as a card at the lower right of the main window, in the history
 * behind the bell, with a sound, read aloud, and through the operating system while the program is not in front.
 * How much of that the user wants stands in {@link NoticeSettings}.
 *
 * <p>An alarm stands and rings until somebody has seen it. Clicking its card, putting it away and opening the
 * history all settle it, and so does whoever told it ({@link Notifications#settle}).</p>
 */
public final class NoticeCenter implements AutoCloseable {
    /** What stays on the screen until it is settled; the rest leaves by itself and waits in the history. */
    private static final Set<Notice.Kind> STAYS = EnumSet.of(Notice.Kind.ALARM, Notice.Kind.PROBLEM);
    /** What is worth a sound. */
    private static final Set<Notice.Kind> HEARD = EnumSet.of(Notice.Kind.ALARM, Notice.Kind.ORDER);
    /** What the operating system shows while the program is behind other windows. */
    private static final Set<Notice.Kind> OUTSIDE = EnumSet.of(Notice.Kind.ALARM, Notice.Kind.ORDER, Notice.Kind.REPORT);
    /** Several alarms of the same moment ring once. */
    private static final java.time.Duration ONE_SOUND = java.time.Duration.ofMillis(1500);

    /** @param shown how long a passing card stands; @param tick how often it is looked whether an alarm has to ring again */
    record Timing(Duration shown, Duration tick) {
        static final Timing USUAL = new Timing(Duration.seconds(9), Duration.seconds(5));
    }

    private final Notifications notifications;
    private final NoticeHistory history;
    private final NoticeSettings settings;
    private final Clock clock;
    private final Clock wall;
    private final NoticeSignals signals;
    private final Timing timing;
    private final List<Subscription> subscriptions = new ArrayList<>();
    // From here on only touched on the JavaFX thread.
    private final Repeats repeats = new Repeats();
    private final Map<String, Notice> ringing = new LinkedHashMap<>();
    private final List<Runnable> beforeAttached = new ArrayList<>();
    private final Timeline ticking;
    private NoticeCards cards;
    private NoticeBell bell;
    private Stage stage;
    private Runnable openSettings;
    private Instant lastSound = Instant.EPOCH;

    /**
     * @param clock the program's time, for writing down when something happened
     */
    public NoticeCenter(Notifications notifications, NoticeHistory history, NoticeSettings settings, Clock clock) {
        this(notifications, history, settings, clock, Clock.systemDefaultZone(), NoticeSignals.ofProgram(), Timing.USUAL);
    }

    /** @param wall the time at the user's desk, for the quiet hours and for ringing again; the demo's own clock may stand still */
    NoticeCenter(Notifications notifications, NoticeHistory history, NoticeSettings settings, Clock clock, Clock wall, NoticeSignals signals,
                 Timing timing) {
        this.notifications = notifications;
        this.history = history;
        this.settings = settings;
        this.clock = clock;
        this.wall = wall;
        this.signals = signals;
        this.timing = timing;
        ticking = new Timeline(new KeyFrame(timing.tick(), event -> ringAgain()));
        ticking.setCycleCount(Timeline.INDEFINITE);
        subscriptions.add(notifications.listen(this::told));
        subscriptions.add(notifications.onAmended(notice -> {
            history.amend(notice);
            onFx(() -> whenAttached(() -> amended(notice)));
        }));
        subscriptions.add(notifications.onSettled(id -> {
            history.read(id);
            onFx(() -> putAway(id));
        }));
        subscriptions.add(history.onChange(() -> onFx(this::showUnread)));
        subscriptions.add(settings.onChange(() -> onFx(() -> {
            if (!settings.current().repeat()) quietDown();
        })));
    }

    /** The bell for the title bar; the same one each time. */
    public Node bell() {
        if (bell == null) {
            bell = new NoticeBell(clock, menu(), this::fill);
            showUnread();
        }
        return bell;
    }

    /**
     * Shows the cards in this window from now on.
     *
     * @param root  the window's content; the cards lie above it
     * @param below what stands at the lower edge and must not be covered: the status bar
     */
    public void attach(Stage stage, Pane root, Region below) {
        this.stage = stage;
        // Other bars may join it there, e.g. that of a running lesson.
        cards = new NoticeCards(() -> (below.getParent() instanceof Region bars && bars != root ? bars : below).getHeight(), timing.shown(), this::openHistory);
        Runnable joined = () -> {
            if (below.getParent() instanceof Region bars && bars != root) bars.heightProperty().addListener((observable, before, height) -> cards.requestLayout());
        };
        below.parentProperty().addListener((observable, before, parent) -> joined.run());
        joined.run();
        root.getChildren().add(cards);
        root.layoutBoundsProperty().addListener((observable, before, bounds) -> cards.resize(bounds.getWidth(), bounds.getHeight()));
        cards.resize(root.getWidth(), root.getHeight());
        below.heightProperty().addListener((observable, before, height) -> cards.requestLayout());
        Runnable front = () -> cards.inFront(stage.isFocused() && !stage.isIconified());
        stage.focusedProperty().addListener((observable, before, focused) -> front.run());
        stage.iconifiedProperty().addListener((observable, before, iconified) -> front.run());
        front.run();
        List<Runnable> waited = List.copyOf(beforeAttached);
        beforeAttached.clear();
        waited.forEach(Runnable::run);
    }

    /** What "Einstellungen …" in the menu of the bell opens. */
    public void settings(Runnable open) {
        openSettings = open;
    }

    /** Shows the settings of the notices, for a window that leads there. */
    public void openSettings() {
        if (openSettings != null) openSettings.run();
    }

    /**
     * Mentions something in passing, e.g. that an alarm was set, with a way back. Only a card: no sound, nothing in
     * the history, nothing the bell would tell.
     *
     * @param stays the card waits for an answer instead of leaving by itself
     */
    public void mention(Notice notice, boolean stays) {
        onFx(() -> whenAttached(() -> cards.show(card(notice), stays)));
    }

    /** Opens the history below the bell. */
    public void openHistory() {
        onFx(() -> {
            if (bell != null) bell.open();
        });
    }

    /** Why the operating system shows no notices here, for the settings; empty when it does. */
    public String systemProblem() {
        return signals.systemProblem();
    }

    /** What was told, also in earlier runs. */
    public NoticeHistory history() {
        return history;
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
        signals.close();
        onFx(ticking::stop);
    }

    // ── Something was told ─────────────────────────────────────

    private void told(Notice notice) {
        history.add(notice, notice.kind() == Notice.Kind.INFO);
        onFx(() -> whenAttached(() -> present(notice)));
    }

    private void present(Notice notice) {
        cards.show(card(notice), STAYS.contains(notice.kind()));
        NoticeSettings.Choice wishes = settings.current();
        if (!quietNow(wishes)) {
            call(notice, wishes);
            if (wishes.speak() && !notice.spoken().isEmpty()) signals.say(wishes.advisor(), notice.spoken());
        }
        if (notice.kind() == Notice.Kind.ALARM && wishes.repeat()) {
            ringing.put(notice.id(), notice);
            repeats.add(notice.id(), Instant.now(wall));
            ticking.play();
        }
    }

    private void amended(Notice notice) {
        cards.amend(notice, time(notice));
        ringing.computeIfPresent(notice.id(), (id, before) -> notice);
    }

    /** Sound and operating system: what comes again until the alarm is seen. */
    private void call(Notice notice, NoticeSettings.Choice wishes) {
        Instant now = Instant.now(wall);
        if (HEARD.contains(notice.kind()) && java.time.Duration.between(lastSound, now).abs().compareTo(ONE_SOUND) > 0) {
            lastSound = now;
            signals.sound(wishes.sound(), notice.move());
        }
        if (wishes.system() && OUTSIDE.contains(notice.kind()) && !programInFront()) {
            signals.system(notice.title(), notice.text().replace("\n\n", "\n"), () -> onFx(() -> {
                toFront();
                Runnable open = history.open(notice);
                notifications.settle(notice.id());
                if (open != null) open.run();
            }));
        }
    }

    private void ringAgain() {
        NoticeSettings.Choice wishes = settings.current();
        // In the quiet hours nothing is due; whatever still waits rings once they are over.
        if (quietNow(wishes)) return;
        for (String id : repeats.due(Instant.now(wall))) {
            Notice notice = ringing.get(id);
            if (notice == null) continue;
            cards.nudge(id);
            call(notice, wishes);
        }
    }

    private void putAway(String id) {
        if (cards != null) cards.remove(id);
        ringing.remove(id);
        repeats.drop(id);
        if (!repeats.any()) ticking.stop();
    }

    private void quietDown() {
        for (String id : List.copyOf(ringing.keySet())) repeats.drop(id);
        ringing.clear();
        ticking.stop();
    }

    private NoticeCard card(Notice notice) {
        return new NoticeCard(notice, time(notice), history.open(notice), () -> notifications.settle(notice.id()));
    }

    private String time(Notice notice) {
        return NoticeTimes.moment(notice.time(), clock.instant(), clock.getZone());
    }

    private boolean quietNow(NoticeSettings.Choice wishes) {
        return wishes.silentAt(LocalTime.now(wall));
    }

    // ── The bell ───────────────────────────────────────────────

    private void fill(NoticeHistoryView view) {
        List<NoticeHistory.Entry> entries = history.entries();
        view.show(entries, history::open, notice -> bell.close());
        // Whoever opens the history has seen what is new in it.
        for (NoticeHistory.Entry entry : entries) if (!entry.read()) notifications.settle(entry.notice().id());
    }

    private void showUnread() {
        if (bell != null) bell.unread(history.unread());
    }

    private ContextMenu menu() {
        ContextMenu menu = new ContextMenu();
        // Filled each time: the choices may have been changed in the settings meanwhile.
        menu.getItems().add(new MenuItem(" "));
        menu.setOnShowing(event -> menu.getItems().setAll(entries()));
        menu.getItems().setAll(entries());
        return menu;
    }

    private List<MenuItem> entries() {
        NoticeSettings.Choice now = settings.current();
        List<MenuItem> items = new ArrayList<>();
        items.add(switched("Alarme ansagen", now.speak(), on -> settings.change(choice -> choice.withSpeak(on))));
        items.add(switched("Klingeln, bis ich bestätige", now.repeat(), on -> settings.change(choice -> choice.withRepeat(on))));
        String problem = signals.systemProblem();
        CheckMenuItem system = switched("Windows-Benachrichtigung" + (problem.isEmpty() ? "" : " (" + problem.replaceAll("\\.$", "") + ")"),
                now.system() && problem.isEmpty(), on -> settings.change(choice -> choice.withSystem(on)));
        system.setDisable(!problem.isEmpty());
        items.add(system);
        items.add(new SeparatorMenuItem());
        MenuItem clear = new MenuItem("Verlauf leeren");
        clear.setDisable(history.entries().isEmpty());
        clear.setOnAction(event -> {
            history.clear();
            if (bell != null) fill(bell.view());
        });
        items.add(clear);
        if (openSettings != null) {
            MenuItem more = new MenuItem("Einstellungen …");
            more.setOnAction(event -> {
                if (bell != null) bell.close();
                openSettings.run();
            });
            items.add(more);
        }
        return items;
    }

    private static CheckMenuItem switched(String label, boolean on, java.util.function.Consumer<Boolean> change) {
        CheckMenuItem item = new CheckMenuItem(label);
        item.setSelected(on);
        item.setOnAction(event -> change.accept(item.isSelected()));
        return item;
    }

    // ── The window ─────────────────────────────────────────────

    /** Whether the user works in one of the program's windows; then the operating system need not say anything. */
    private static boolean programInFront() {
        return Window.getWindows().stream().anyMatch(Window::isFocused);
    }

    private void toFront() {
        if (stage == null) return;
        stage.setIconified(false);
        stage.toFront();
        stage.requestFocus();
    }

    private void whenAttached(Runnable step) {
        if (cards == null) beforeAttached.add(step);
        else step.run();
    }

    private static void onFx(Runnable step) {
        if (Platform.isFxApplicationThread()) {
            step.run();
            return;
        }
        try {
            Platform.runLater(step);
        } catch (IllegalStateException ending) {
            // The windows are gone, nothing is left to show.
        }
    }

    /** For tests: what there are cards for, whether there is room for them or not. */
    List<Notice> shown() {
        return cards == null ? List.of() : cards.notices();
    }

    /** For tests: the cards on the screen. */
    List<Notice> up() {
        return cards == null ? List.of() : cards.up();
    }

    /** For tests: looks now whether something has to ring again. */
    void tickNow() {
        ringAgain();
    }
}
