package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.background.Spending;
import com.aresstack.aitrader.application.daily.DailyReports;
import com.aresstack.aitrader.application.daily.DailyText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPart;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import demo.ui.fx.SelectionDefaults;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.MenuTips;
import demo.ui.fx.ui.ToggleIconButton;
import demo.ui.fx.ui.Ui;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * One report to read and to listen to. At the top the big key that starts the reading, and which report this is; below it
 * the parts, each with its advisor and with what it stands on.
 */
final class ReportPage extends BorderPane implements Presentable {
    /** What the page asks of the window around it. JavaFX thread. */
    interface Host {
        /** Another version of the report was chosen. */
        void choose(DailyReport version);

        /** A new report was asked for; the page shows it as soon as it is there. */
        void write(DailyReports.Words words);
    }

    /**
     * What there is to show.
     *
     * @param versions every report of the same kind and day, the newest first; this one among them
     * @param became   what later reports say became of the points this one named
     */
    record Shown(DailyReport report, List<DailyReport> versions, List<WatchOutcome> became) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN);
    private static final DateTimeFormatter DAY_AND_YEAR = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'Uhr'", Locale.GERMAN);
    /** Whoever scrolls while listening is looking for something and is left alone for so long. */
    private static final long LEFT_ALONE = TimeUnit.SECONDS.toNanos(6);
    private static final double READING_WIDTH = 980;

    private final Newsroom room;
    private final DesktopContext context;
    private final Host host;
    private final ReportReader reader;
    private final ReportPlaces places;

    private final Button play = AdvisorMay.press(new Button());
    private final Label title = new Label();
    private final Label day = new Label();
    private final MenuButton versions = AdvisorMay.press(new MenuButton());
    private final Label author = new Label();
    private final HBox about = new HBox(day, versions, author);
    private final Label status = new Label();
    private final HBox leading = new HBox();
    private final IconButton back = AdvisorMay.press(new IconButton(DailyIcons.SKIP_START, "Einen Satz zurück"));
    private final IconButton forward = AdvisorMay.press(new IconButton(Icons.SKIP_END, "Weiter zum nächsten Abschnitt"));
    private final ToggleIconButton windows = new ToggleIconButton(DailyIcons.WINDOWS, "Beim Vorlesen die passenden Fenster zeigen");
    private final Label gaps = new Label();
    private final MenuButton write = new MenuButton();
    private final MenuItem fromData = new MenuItem("Aus Daten, kostenlos");
    private final MenuItem byAdvisors = new MenuItem("Von den Beratern");
    private final ProgressBar progress = new ProgressBar(ProgressIndicator.INDETERMINATE_PROGRESS);
    private final Heard heard = new Heard();
    private final Label trouble = new Label();
    private final VBox top = new VBox();
    private final VBox parts = new VBox(10);
    private final ScrollPane scroll = new ScrollPane();
    private final EmptyState empty = new EmptyState(Icons.NEWS, "");
    private final Map<DailySection, PartCard> cards = new EnumMap<>(DailySection.class);
    private final List<Subscription> subscriptions = new ArrayList<>();
    private Shown shown;
    private long scrolledAt = System.nanoTime() - LEFT_ALONE;
    private Timeline moving;

    /** @param open ids of the windows around this one; asked on the JavaFX thread */
    ReportPage(Newsroom room, DesktopContext context, Supplier<Set<String>> open, Host host) {
        this.room = room;
        this.context = context;
        this.host = host;
        places = new ReportPlaces(open);
        reader = new ReportReader(room::voice, new ReportReader.Listener() {
            @Override public void at(int line) {
                mark(line);
            }

            @Override public void state(ReportReader.State state) {
                reading(state);
            }

            @Override public void failed(String reason) {
                trouble(reason);
            }
        });
        getStyleClass().add("report-page");
        setMinSize(0, 0);
        setTop(top);
        top.getChildren().addAll(head(), new StackPane(heard, progress), trouble);
        parts.getStyleClass().add("parts");
        parts.setMaxWidth(READING_WIDTH);
        parts.setMinWidth(0);
        StackPane middle = new StackPane(parts);
        middle.setAlignment(Pos.TOP_CENTER);
        middle.getStyleClass().add("report-middle");
        scroll.setContent(middle);
        scroll.setId("daily-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.addEventFilter(ScrollEvent.SCROLL, event -> scrolledAt = System.nanoTime());
        scroll.addEventFilter(MouseEvent.MOUSE_DRAGGED, event -> scrolledAt = System.nanoTime());
        empty.setId("daily-empty");
        setCenter(empty);
        title.setText(room.reports().fitting().title());
        there(about, false);
        there(gaps, false);
        play.setDisable(true);
        room.workProperty().addListener(weak(this::working));
        room.troubleProperty().addListener(weak(() -> trouble(room.troubleProperty().get())));
        working();
    }

    /** The newsroom outlives the window, so it holds on to nothing of it. */
    private InvalidationListener weak(Runnable work) {
        InvalidationListener listener = observable -> work.run();
        subscriptions.add(() -> {
            room.workProperty().removeListener(listener);
            room.troubleProperty().removeListener(listener);
        });
        return listener;
    }

    // ── The head ────────────────────────────────────────────────

    private HBox head() {
        play.setId("daily-play");
        play.getStyleClass().setAll("button", "advisor-auto-aloud", "report-play");
        play.setOnAction(event -> playOrPause());
        reading(ReportReader.State.SILENT);
        title.getStyleClass().add("report-title");
        title.setId("daily-title");
        title.setMinWidth(0);
        for (Label label : List.of(day, author, status)) {
            label.getStyleClass().add("report-meta");
            label.setMinWidth(0);
        }
        status.setId("daily-status");
        versions.setId("daily-versions");
        versions.getStyleClass().add("report-versions");
        versions.setTooltip(new Tooltip("Frühere Fassungen dieses Tages"));
        versions.setMinWidth(Region.USE_PREF_SIZE);
        // In a narrow window the length and the author give way, never the day and the time.
        day.setMinWidth(Region.USE_PREF_SIZE);
        about.setAlignment(Pos.CENTER_LEFT);
        about.setMinWidth(0);
        VBox names = new VBox(1, title, new StackPane(about, status));
        StackPane.setAlignment(status, Pos.CENTER_LEFT);
        StackPane.setAlignment(about, Pos.CENTER_LEFT);
        names.setMinWidth(0);
        names.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(names, Priority.ALWAYS);
        back.setId("daily-back");
        back.setOnAction(event -> reader.back());
        forward.setId("daily-forward");
        forward.setOnAction(event -> reader.forward());
        windows.setId("daily-windows");
        windows.setSelected(room.preferences().current().windows());
        windows.setOnAction(event -> room.preferences().change(settings -> settings.withWindows(windows.isSelected())));
        gaps.setId("daily-gaps");
        gaps.setGraphic(Icons.of(Icons.ALERT, 16));
        gaps.getStyleClass().add("report-gaps");
        write.setId("daily-write");
        write.getStyleClass().add("icon-menu");
        write.setGraphic(Icons.of(Icons.REFRESH, Ui.ICON_SIZE));
        write.setFocusTraversable(false);
        fromData.setId("daily-write-data");
        fromData.setOnAction(event -> host.write(DailyReports.Words.PROGRAM));
        byAdvisors.setId("daily-write-advisors");
        byAdvisors.setOnAction(event -> host.write(DailyReports.Words.ADVISORS));
        write.getItems().addAll(fromData, byAdvisors);
        write.setOnShowing(event -> price());
        HBox tools = new HBox(2, gaps, back, forward, windows, write);
        tools.setAlignment(Pos.CENTER_RIGHT);
        tools.setMinWidth(Region.USE_PREF_SIZE);
        progress.getStyleClass().add("report-progress");
        progress.setMaxWidth(Double.MAX_VALUE);
        trouble.getStyleClass().add("report-trouble");
        trouble.setId("daily-trouble");
        trouble.setGraphic(Icons.of(Icons.ALERT, 14));
        trouble.setWrapText(true);
        trouble.setMinHeight(Region.USE_PREF_SIZE);
        trouble.setMaxWidth(Double.MAX_VALUE);
        trouble("");
        leading.setAlignment(Pos.CENTER);
        HBox head = new HBox(12, leading, play, names, tools);
        head.getStyleClass().add("report-head");
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinWidth(0);
        return head;
    }

    /** Whether the reading brings the windows along, after it was changed somewhere else. */
    void windows(boolean along) {
        windows.setSelected(along);
    }

    /** Something of the window around it that stands before everything else, e.g. the way to the archive when it is hidden. */
    void leading(Node node) {
        leading.getChildren().setAll(node);
        leading.visibleProperty().bind(node.visibleProperty());
        leading.managedProperty().bind(node.visibleProperty());
    }

    /** One line below the head that says what is missing for a new report; it hides itself when nothing is. */
    void hint(Node line) {
        line.getStyleClass().add("report-hint");
        top.getChildren().add(line);
    }

    private static void there(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void trouble(String text) {
        trouble.setText(text);
        there(trouble, !text.isEmpty());
    }

    /** What the advisors would cost is asked when somebody opens the menu; until the answer is here the last one stands. */
    private void price() {
        DailyKind kind = room.reports().fitting();
        context.worker().execute(() -> {
            BackgroundModel.Quote quote = room.reports().quote(kind);
            Platform.runLater(() -> {
                byAdvisors.setText("Von den Beratern" + (quote.possible() ? ", " + quote.words() : ""));
                byAdvisors.setDisable(!quote.possible());
                MenuTips.tip(byAdvisors, quote.possible() ? "Jeder Berater schreibt seinen Teil. Das Sprachmodell bekommt die Namen deiner Werte und ihre Kurse, aber keine Stückzahlen und keine Beträge."
                        : quote.obstacle());
            });
        });
    }

    private void working() {
        Newsroom.Work work = room.workProperty().get();
        // Without a report on the page its middle says how far the first one is.
        there(status, work != null && shown != null);
        about.setVisible(work == null);
        write.setDisable(work != null);
        if (work != null) {
            status.setText(work.kind().title() + " entsteht: " + work.step());
            if (shown == null) empty.loading(work.kind().title() + " entsteht: " + work.step()).action(null, null);
        }
        progress();
        write.setTooltip(new Tooltip(room.reports().fitting().title() + " neu schreiben, mit den Daten von jetzt"));
    }

    /** The line below the head: it runs while a report is written, and grows with the reading. */
    private void progress() {
        boolean working = room.workProperty().get() != null;
        boolean reading = reader != null && reader.state() != ReportReader.State.SILENT;
        progress.setVisible(working);
        heard.setVisible(reading);
        if (reading) heard.share(1 - reader.script().seconds(reader.line()) / Math.max(1, reader.script().seconds(0)));
    }

    /** How much of the report has been read. No progress bar: that would tell an advisor to wait for the window. */
    private static final class Heard extends Region {
        private final Region part = new Region();
        private double share;

        Heard() {
            getStyleClass().add("report-heard");
            part.getStyleClass().add("part");
            part.setManaged(false);
            getChildren().add(part);
        }

        void share(double now) {
            share = now;
            requestLayout();
        }

        @Override protected void layoutChildren() {
            part.resizeRelocate(0, 0, Math.round(getWidth() * share), getHeight());
        }
    }

    // ── A report ────────────────────────────────────────────────

    Shown shown() {
        return shown;
    }

    ReportReader reader() {
        return reader;
    }

    /** Nothing to read yet, and why. */
    void nothing(String sentence, String action, Runnable run) {
        if (shown != null) return;
        title.setText(room.reports().fitting().title());
        empty.show(Icons.NEWS, sentence).action(action, run);
        setCenter(empty);
    }

    void show(Shown next) {
        boolean same = shown != null && shown.report().id().equals(next.report().id());
        if (same && shown.equals(next)) return;
        shown = next;
        DailyReport report = next.report();
        if (!same) reader.load(ReportScript.of(report));
        play.setDisable(false);
        title.setText(report.kind().title());
        there(about, true);
        about.setVisible(room.workProperty().get() == null);
        head(next);
        if (same) {
            versions(next);
            return;
        }
        trouble("");
        cards.clear();
        ZoneId zone = DailyDesks.ZONE;
        for (DailyPart part : report.parts()) {
            DailySection section = part.section();
            ReportText text = new ReportText(report.paragraphs(part), report::fact, this::open, sentence -> readFrom(section, sentence));
            EvidenceRows evidence = section == DailySection.WATCH ? EvidenceRows.became(next.became()) : EvidenceRows.of(report, section, zone, new EvidenceRows.Clicks() {
                @Override public void open(DailyFact fact) {
                    ReportPage.this.open(fact);
                }

                @Override public void menu(DailyFact fact, Node at, double screenX, double screenY) {
                    ReportPage.this.menu(fact, at, screenX, screenY);
                }
            });
            PartCard card = new PartCard(report.kind(), section, text, evidence);
            text.setOnContextMenuRequested(event -> {
                menu(section, text.sentenceAt(event.getSceneX(), event.getSceneY())).show(text, event.getScreenX(), event.getScreenY());
                event.consume();
            });
            cards.put(section, card);
        }
        parts.getChildren().setAll(cards.values());
        setCenter(scroll);
        scroll.setVvalue(0);
        progress();
    }

    private void head(Shown next) {
        DailyReport report = next.report();
        ZonedDateTime at = report.createdAt().atZone(DailyDesks.ZONE);
        boolean several = next.versions().size() > 1;
        String date = (report.day().getYear() == room.reports().today().getYear() ? DAY : DAY_AND_YEAR).format(report.day());
        day.setText(date + " · " + (several ? "" : TIME.format(at)));
        int minutes = reader.script().minutes();
        author.setText(" · " + (minutes == 1 ? "1 Minute" : minutes + " Minuten") + " · " + (report.worded() ? "von den Beratern geschrieben" : "aus Daten"));
        author.setTooltip(tip(written(report)));
        versions(next);
        List<String> missing = new ArrayList<>(report.gaps());
        if (!report.author().note().isEmpty()) missing.add("Die Berater haben nicht geschrieben: " + report.author().note());
        there(gaps, !missing.isEmpty());
        gaps.setTooltip(tip(String.join("\n", missing)));
    }

    private void versions(Shown next) {
        there(versions, next.versions().size() > 1);
        versions.setText(TIME.format(next.report().createdAt().atZone(DailyDesks.ZONE)));
        versions.getItems().setAll(next.versions().stream().map(version -> {
            MenuItem item = new MenuItem(TIME.format(version.createdAt().atZone(DailyDesks.ZONE)) + (version.worded() ? ", von den Beratern" : ", aus Daten"));
            item.setDisable(version.id().equals(next.report().id()));
            item.setOnAction(event -> host.choose(version));
            return item;
        }).toList());
    }

    private static String written(DailyReport report) {
        if (!report.author().asked()) return "Das Programm hat diesen Bericht aus seinen Daten geschrieben, ohne Sprachmodell.";
        int dropped = report.author().dropped().size();
        return "Geschrieben mit " + report.author().model() + ", " + (report.author().cents() <= 0 ? "kostenlos" : (report.author().exact() ? "" : "etwa ") + Spending.words(report.author().cents()))
                + ".\nJede Zahl, jeder Tag und jeder Name darin steht in den Daten des Programms."
                + (dropped == 0 ? "" : dropped == 1 ? "\nEin Satz wurde verworfen, weil etwas darin nicht belegt war." : "\n" + dropped + " Sätze wurden verworfen, weil etwas darin nicht belegt war.");
    }

    private static Tooltip tip(String text) {
        Tooltip tip = new Tooltip(text);
        tip.setWrapText(true);
        tip.setMaxWidth(430);
        return tip;
    }

    // ── Reading aloud ───────────────────────────────────────────

    void playOrPause() {
        if (shown == null) return;
        trouble("");
        if (reader.state() == ReportReader.State.READING) reader.pause();
        else reader.play();
    }

    private void readFrom(DailySection section, int sentence) {
        reader.to(reader.script().line(section, sentence));
        if (reader.state() != ReportReader.State.READING) reader.play();
    }

    private void reading(ReportReader.State state) {
        boolean reading = state == ReportReader.State.READING;
        play.setGraphic(Icons.of(reading ? Icons.PAUSE : Icons.PLAY, 18));
        play.setTooltip(new Tooltip(Ui.tooltip(reading ? "Pause" : state == ReportReader.State.PAUSED ? "Weiter vorlesen" : "Vorlesen", "Leertaste")));
        play.setAccessibleText(reading ? "Pause" : "Vorlesen");
        there(back, state != ReportReader.State.SILENT);
        there(forward, state != ReportReader.State.SILENT);
        if (state == ReportReader.State.SILENT) cards.values().forEach(card -> card.reading(-2));
        progress();
    }

    private void mark(int line) {
        ReportScript.Line now = reader.script().lines().get(line);
        cards.values().forEach(card -> card.reading(card.section() == now.section() ? now.sentence() : -2));
        progress();
        if (now.section() == null) {
            if (reader.state() == ReportReader.State.READING) move(0);
            return;
        }
        PartCard card = cards.get(now.section());
        if (card == null) return;
        if (System.nanoTime() - scrolledAt > LEFT_ALONE) Platform.runLater(() -> bring(card, now.sentence()));
        // Whoever listens while working in another perspective does not want windows opened there.
        if (reader.state() == ReportReader.State.READING && windows.isSelected() && !now.shown().isEmpty() && inSight()) places.follow(now.shown().getFirst());
    }

    private boolean inSight() {
        for (Node step = this; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing();
    }

    /** Scrolls so that a sentence stands in the upper half; one that can be read comfortably already stays where it is. */
    private void bring(PartCard card, int sentence) {
        double view = scroll.getViewportBounds().getHeight(), whole = scroll.getContent().getLayoutBounds().getHeight();
        if (view <= 0 || whole <= view) return;
        Bounds place = scroll.getContent().sceneToLocal(card.place(sentence));
        double top = scroll.getVvalue() * (whole - view);
        if (place.getMinY() >= top + 16 && place.getMaxY() <= top + view * 0.75) return;
        move(Math.max(0, Math.min(1, (place.getMinY() - view * 0.22) / (whole - view))));
    }

    private void move(double value) {
        if (moving != null) moving.stop();
        moving = new Timeline(new KeyFrame(Duration.millis(360), new KeyValue(scroll.vvalueProperty(), value, Interpolator.EASE_BOTH)));
        moving.play();
    }

    // ── What a click does ───────────────────────────────────────

    private void open(DailyFact fact) {
        trouble("");
        if (fact.place() != null) places.open(fact, this::trouble);
    }

    /** The common entries for the security of a line; a topic or a date has none. */
    private void menu(DailyFact fact, Node at, double screenX, double screenY) {
        DailyPlace place = fact.place();
        if (place == null || place.what().isEmpty() || place.window() != DailyPlace.Window.CHART && place.window() != DailyPlace.Window.WARRANT && place.window() != DailyPlace.Window.NEWS) return;
        context.worker().execute(() -> {
            Instrument security = SelectionDefaults.instrument(context.overview().findInstruments(place.what()).instruments(), place.what()).orElse(null);
            if (security != null) Platform.runLater(() -> InstrumentActions.show(context.research(), new InstrumentActions.Target(security, null, null, PanelKind.INSIGHT, at), screenX, screenY));
        });
    }

    private ContextMenu menu(DailySection section, int sentence) {
        DailyReport report = shown.report();
        ContextMenu menu = new ContextMenu();
        report.part(section).filter(part -> sentence >= 0 && sentence < part.sentences().size()).map(part -> part.sentences().get(sentence)).ifPresent(clicked -> {
            MenuItem from = new MenuItem("Ab hier vorlesen");
            from.setOnAction(event -> readFrom(section, sentence));
            MenuItem ask = new MenuItem("Berater fragen");
            ask.setOnAction(event -> AdvisorComposer.get().attach(attachment(report, section, clicked)));
            menu.getItems().addAll(from, ask, new SeparatorMenuItem());
        });
        menu.getItems().add(copying());
        return menu;
    }

    MenuItem copying() {
        MenuItem copy = new MenuItem("Bericht kopieren");
        copy.setDisable(shown == null);
        copy.setOnAction(event -> {
            DailyReport report = shown.report();
            ClipboardContent content = new ClipboardContent();
            content.putString(report.kind().title() + ", " + DAY_AND_YEAR.format(report.day()) + "\n\n" + DailyText.plain(report.text()));
            Clipboard.getSystemClipboard().setContent(content);
        });
        return copy;
    }

    private static AdvisorAttachment attachment(DailyReport report, DailySection section, DailySentence sentence) {
        String text = DailyText.plain(sentence.text());
        String facts = sentence.facts().stream().flatMap(id -> report.fact(id).stream()).map(fact -> "- " + DailyText.plain(fact.statement()) + " (" + EvidenceRows.source(fact, DailyDesks.ZONE) + ")")
                .collect(Collectors.joining("\n"));
        return new AdvisorAttachment(Suggestions.REPORT, text.length() <= 40 ? text : text.substring(0, 38).strip() + "…", "Satz aus dem Bericht „" + report.kind().title() + "“ vom " + report.day()
                + ", Abschnitt „" + section.title(report.kind()) + "“: " + text + (facts.isEmpty() ? "" : "\nBelege:\n" + facts) + "\nDer ganze Bericht: report_read mit day=" + report.day() + ".");
    }

    // ── What an advisor can point at ────────────────────────────

    @Override public String heading() {
        return "Sätze des Berichts";
    }

    @Override public List<Item> items() {
        if (shown == null) return List.of();
        List<Item> items = new ArrayList<>();
        for (DailyPart part : shown.report().parts()) {
            for (int at = 0; at < part.sentences().size(); at++) items.add(new Item(part.section().name() + "-" + at, DailyText.plain(part.sentences().get(at).text())));
        }
        return items;
    }

    @Override public Optional<Spot> show(String id) {
        int split = id.lastIndexOf('-');
        PartCard card = split < 0 ? null : cards.entrySet().stream().filter(entry -> entry.getKey().name().equals(id.substring(0, split))).map(Map.Entry::getValue).findFirst().orElse(null);
        if (card == null) return Optional.empty();
        int sentence = Integer.parseInt(id.substring(split + 1));
        bring(card, sentence);
        return Optional.of(new Spot(card.text(), () -> card.text().place(sentence)));
    }

    /** Pointing changes nothing on the page, so there is nothing to take back. */
    @Override public void release() {
    }

    /** Scrolls to a sentence and marks it, e.g. one a search has found. */
    void find(DailySection section, int sentence) {
        PartCard card = cards.get(section);
        if (card == null || sentence < 0) return;
        if (reader.state() != ReportReader.State.READING) reader.to(reader.script().line(section, sentence));
        Platform.runLater(() -> bring(card, sentence));
    }

    void close() {
        reader.close();
        places.close();
        subscriptions.forEach(Subscription::close);
        if (moving != null) moving.stop();
    }
}
