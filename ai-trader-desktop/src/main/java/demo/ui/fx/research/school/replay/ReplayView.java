package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplayExercise.Play;
import com.aresstack.aitrader.domain.replay.ReplayRecord;
import com.aresstack.aitrader.domain.replay.ReplaySession.Phase;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import demo.ui.fx.chart.IndicatorPopup;
import demo.ui.fx.present.AdvisorMay;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.school.SchoolDesk;
import demo.ui.fx.research.school.SchoolReplay;
import demo.ui.fx.research.trader.TraderProfilePane;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.ui.Dialogs;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.FitRow;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.workspace.DesktopContext;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The exercises in the school's window: the start page with all series, the case being played, and what came of ten of
 * them. What happens is up to the {@link ReplayDesk}; this view shows it and lets the days pass. A finished case is
 * known at once, but the picture still runs on to its end day by day, and nothing is told before it has got there.
 */
final class ReplayView implements SchoolReplay.View {
    /** Whatever was pressed twice by mistake does not skip the result. */
    private static final long GUARD_NANOS = 450_000_000L;
    private static final Duration UNROLL = Duration.millis(60);
    /** The race of the warrants is worth watching: about so long from its first day to the last, however many there are. */
    private static final double RACE_MILLIS = 3_200;
    /** So many days at once once it is only about what came later. */
    private static final int AFTERWARDS = 3;
    private static final String BACK = "M19 12 H5 M11 6 L5 12 L11 18";
    /** Narrower than this, question and buttons lie below the picture. */
    private static final double NARROW = 640;

    private enum Page { START, PLAY, ROUND }

    private final ReplayDesk desk;
    private final ReplayExercises exercises;
    private final int cases;
    private final Runnable finished;
    private final DesktopContext context;

    private final BorderPane root = new BorderPane();
    private final Label title = new Label();
    private final ReplayDots dots = new ReplayDots(10);
    private final Label count = new Label();
    private final IconButton indicators = new IconButton(Icons.INDICATORS, "Indikatoren");
    private final IconButton more = new IconButton(Icons.MORE, "Mehr");
    private final IndicatorPopup popup = new IndicatorPopup();

    private final ReplayStart start;
    private final ReplayRound round;
    private final ReplayChart chart = new ReplayChart();
    private final Hands hands = new Hands();
    private final ReplaySide side = new ReplaySide(hands);
    private final EmptyState empty = new EmptyState(null, "");
    private final PlayPane play = new PlayPane();
    private final Presentable presentation = new ReplayPresentation(chart, this::pictured, this::searching);

    private final Playback playback;
    private final Playback unroll;
    private final Subscription listening;
    private final Subscription theme;
    private final Subscription trading;
    private final Runnable looking;

    private Page page;
    private ReplaySnapshot current;
    /** The last day in the picture; behind {@code current.today()} while a finished case is played to its end. */
    private int reached;
    private long overSince;
    /** A finished case the user looks at again; null otherwise. */
    private ReplaySnapshot again;
    private boolean roundPage;
    /** The cases finished since the view was opened. */
    private final List<ReplayRecord> here = new ArrayList<>();
    private final Map<String, ReplaySnapshot> album;
    private boolean closed;

    /** @param exercise null for whatever lies on the table, which is the start page while nothing does */
    ReplayView(ReplayDesk desk, ReplayExercises exercises, ReplayExercise exercise, int cases, DesktopContext context, Runnable finished) {
        this.desk = desk;
        this.exercises = exercises;
        this.cases = Math.max(0, cases);
        this.context = context;
        this.finished = finished == null ? () -> { } : finished;
        album = exercises.album();

        playback = new Playback(new Playback.Track() {
            @Override public boolean step() {
                return desk.day() && current != null && !current.over();
            }

            @Override public boolean eventful() {
                return current != null && !current.event().isEmpty();
            }
        });
        unroll = new Playback(this::unrollDay).pace(UNROLL, UNROLL);
        playback.modeProperty().addListener((observable, before, now) -> showSide());

        ReplayFigures.Remedies remedies = new ReplayFigures.Remedies() {
            @Override public void practise(ReplayExercise exercise) {
                begin(exercise);
            }

            @Override public Runnable lesson(ReplayExercise exercise) {
                return ReplayView.this.lesson(exercise);
            }
        };
        start = new ReplayStart(this::begin, remedies);
        round = new ReplayRound(record -> album.containsKey(record.key()), record -> lookAt(album.get(record.key())), this::nextRound, () -> desk.open(null), remedies);
        chart.setOnMoved(desk::stop, desk::target);
        chart.setOnMoving((stop, target) -> {
            if (again == null && current != null) side.moving(current, stop, target);
        });
        dots.setOnChosen(record -> album.containsKey(record.key()), record -> lookAt(album.get(record.key())));

        root.getStyleClass().add("replay");
        root.getStylesheets().add(ReplayView.class.getResource("/school/replay/replay.css").toExternalForm());
        root.setTop(header());
        root.setFocusTraversable(true);
        root.setMinSize(0, 0);
        root.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> root.requestFocus());
        root.addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
        root.addEventFilter(KeyEvent.KEY_TYPED, this::typed);
        // Nobody watches: time stands still until the user is back.
        root.sceneProperty().addListener((observable, before, now) -> {
            if (now == null) playback.stop();
        });

        popup.setAvailable(type -> !type.fundamental() && !type.needsDailyCandles());
        popup.setProfiles(context == null ? null : context.indicatorProfiles());
        popup.setOnChange(chosen -> exercises.look(exercises.look().withIndicators(chosen)));
        looking = exercises.watch(this::look);
        look(exercises.look());

        theme = ThemeManager.get().onChange(now -> chart.setDark(now.dark()))::close;
        TraderProfiles profiles = context == null ? null : context.research().find(TraderProfiles.class).orElse(null);
        if (profiles != null) side.setWarrants(profiles.current().derivatives());
        trading = profiles == null ? () -> { } : profiles.onChange(now -> javafx.application.Platform.runLater(() -> {
            side.setWarrants(now.derivatives());
            showSide();
        }));
        listening = desk.listen(this::refresh);
        desk.load();
        if (exercise != null) desk.open(exercise);
        refresh();
    }

    @Override public Node node() {
        return root;
    }

    @Override public Presentable presentable() {
        return presentation;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        listening.close();
        theme.close();
        trading.close();
        looking.run();
        playback.close();
        unroll.close();
        popup.close();
        // What a lesson asked for is not where the user left off.
        if (cases > 0) desk.open(null);
    }

    // ---- the row at the top

    private Node header() {
        IconButton back = new IconButton(BACK, "Zurück");
        back.setOnAction(event -> back());
        title.getStyleClass().add("heading");
        title.setMinWidth(0);
        count.getStyleClass().add("caption");
        count.setMinWidth(Region.USE_PREF_SIZE);
        indicators.setOnAction(event -> popup.show(indicators, exercises.look().indicators()));
        ContextMenu menu = new ContextMenu();
        AdvisorMay.open(more, this::entries).setOnAction(event -> {
            menu.getItems().setAll(entries());
            menu.show(more, Side.BOTTOM, 0, 0);
        });
        Region between = new Region();
        HBox.setHgrow(between, Priority.ALWAYS);
        FitRow row = new FitRow(8);
        row.getStyleClass().add("replay-header");
        row.setAlignment(Pos.CENTER_LEFT);
        row.getChildren().addAll(back, title, between, row.givesWay(count, 8), row.givesWay(dots, 8), indicators, more);
        row.shrinksLast(title);
        return row;
    }

    private List<MenuItem> entries() {
        List<MenuItem> entries = new ArrayList<>();
        ReplayExercise played = desk.table().exercise();
        // Within a lesson there is no other one to go to.
        Runnable teach = played == null || cases > 0 ? null : lesson(played);
        if (teach != null) {
            MenuItem lesson = new MenuItem("Passende Lektion");
            lesson.setOnAction(event -> teach.run());
            entries.add(lesson);
        }
        if (context != null) entries.add(TraderProfilePane.menuItem(context.research(), more));
        MenuItem forget = new MenuItem("Ergebnisse löschen …");
        forget.setDisable(desk.records().isEmpty());
        forget.setOnAction(event -> forget());
        entries.add(forget);
        return entries;
    }

    /** Begins the lesson on what this exercise is about; null while there is no school to give it. */
    private Runnable lesson(ReplayExercise exercise) {
        SchoolDesk school = context == null ? null : context.research().find(SchoolDesk.class).orElse(null);
        return school == null ? null : () -> {
            playback.stop();
            school.start(exercise.lesson());
        };
    }

    private void forget() {
        ButtonType delete = new ButtonType("Löschen", ButtonBar.ButtonData.OK_DONE), keep = new ButtonType("Abbrechen", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Alle Ergebnisse der Übungen löschen? Das lässt sich nicht zurücknehmen.", delete, keep);
        ask.setTitle("Zeitreise");
        ask.setHeaderText(null);
        if (root.getScene() != null) ask.initOwner(root.getScene().getWindow());
        Dialogs.decorate(ask);
        if (ask.showAndWait().orElse(keep) == delete) desk.forget();
    }

    // ---- what the user does

    private void begin(ReplayExercise exercise) {
        roundPage = false;
        desk.open(exercise);
        root.requestFocus();
    }

    private void back() {
        if (again != null) {
            again = null;
            refresh();
            return;
        }
        playback.stop();
        if (page == Page.START || cases > 0) finished.run();
        else desk.open(null);
    }

    private void lookAt(ReplaySnapshot finishedCase) {
        if (finishedCase == null || finishedCase == again) return;
        playback.stop();
        finishUnrolling();
        // The case on the table is no other one.
        again = finishedCase == current && !roundPage ? null : finishedCase;
        refresh();
    }

    private void nextRound() {
        roundPage = false;
        desk.next();
        root.requestFocus();
    }

    private void goOn() {
        if (again != null) {
            again = null;
            refresh();
            return;
        }
        if (current == null || !current.over() || System.nanoTime() - overSince < GUARD_NANOS) return;
        if (reached < current.today()) {
            // Whoever does not want to wait for the end sees it at once.
            arrive(current.today());
            return;
        }
        unroll.stop();
        if (cases > 0 && here.size() >= cases) {
            finished.run();
        } else if (cases == 0 && desk.table().roundOver()) {
            roundPage = true;
            refresh();
        } else {
            desk.next();
        }
    }

    private final class Hands implements ReplaySide.Hands {
        @Override public void buy() {
            playback.stop();
            desk.buy();
        }

        @Override public void skip() {
            playback.stop();
            desk.skip();
        }

        @Override public void sell() {
            playback.stop();
            desk.sell();
        }

        @Override public void answer(String choice) {
            desk.answer(choice);
        }

        @Override public void day() {
            if (timeRuns()) playback.step();
        }

        @Override public void run() {
            if (!timeRuns()) return;
            if (playback.mode() == Playback.Mode.RUNNING) playback.stop();
            else playback.run();
        }

        @Override public void seek() {
            if (timeRuns()) playback.seek();
        }

        @Override public void next() {
            goOn();
        }
    }

    /** Whether the user is the one who lets the days pass right now. */
    private boolean timeRuns() {
        return page == Page.PLAY && again == null && current != null && !current.over()
                && (current.phase() == Phase.HOLDING || current.exercise().play() == Play.TRADE);
    }

    private void pressed(KeyEvent event) {
        if (event.isControlDown() || event.isAltDown() || event.isMetaDown()) return;
        if (event.getCode() == KeyCode.SPACE && page == Page.PLAY) {
            hands.day();
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER && page != Page.START) {
            if (page == Page.ROUND && again == null) nextRound();
            else goOn();
            event.consume();
        }
    }

    private void typed(KeyEvent event) {
        if (event.isControlDown() || event.isAltDown() || event.isMetaDown() || page != Page.PLAY || again != null || current == null || current.over()) return;
        boolean asking = current.phase() == Phase.ASKING;
        Play playing = current.exercise().play();
        String key = event.getCharacter().toLowerCase(java.util.Locale.GERMANY);
        switch (key) {
            case "k" -> {
                if (asking && current.exercise().trades()) hands.buy();
            }
            case "ü" -> {
                if (asking && playing == Play.TRADE) hands.skip();
            }
            case "v" -> hands.sell();
            case "l" -> hands.run();
            case "e" -> hands.seek();
            default -> {
                int number = key.length() != 1 ? -1 : Character.isDigit(key.charAt(0)) ? key.charAt(0) - '1' : playing == Play.PICK ? key.charAt(0) - 'a' : -1;
                if (asking && number >= 0 && number < current.choices().size()) hands.answer(current.choices().get(number).id());
            }
        }
    }

    // ---- what there is to see

    /** The case in the picture: the one on the table or one looked at again. */
    private ReplaySnapshot drawn() {
        return again != null ? again : current;
    }

    private boolean pictured() {
        return page == Page.PLAY && drawn() != null;
    }

    private boolean searching() {
        return page == Page.PLAY && drawn() == null && desk.table().problem().isEmpty();
    }

    /** The desk changed, or what is shown of it. */
    private void refresh() {
        if (closed) return;
        ReplayDesk.Table table = desk.table();
        if (table.exercise() == null) {
            leaveCase();
            again = null;
            roundPage = false;
            show(Page.START);
            start.show(desk, !exercises.look().welcomed() && desk.records().isEmpty());
        } else {
            follow(table);
            if (roundPage && again == null) {
                show(Page.ROUND);
                round.show(table);
            } else {
                show(Page.PLAY);
                showCase(table);
            }
        }
        headline(table);
    }

    /** Takes over the case on the table as it is now. */
    private void follow(ReplayDesk.Table table) {
        ReplaySnapshot next = table.snapshot();
        if (next == null) {
            leaveCase();
            return;
        }
        boolean another = current == null || current.exercise() != next.exercise() || current.over() && !next.over();
        boolean ended = !another && !current.over() && next.over();
        if (another) {
            unroll.stop();
            playback.stop();
            // Also when somebody else started it, while the user was looking at a round or at an earlier case.
            roundPage = false;
            again = null;
            reached = next.over() ? next.days() : next.today();
        } else if (!next.over()) {
            reached = next.today();
        }
        current = next;
        if (ended) {
            ReplayRecord record = desk.records().get(desk.records().size() - 1);
            here.add(record);
            album.put(record.key(), next);
            // The day of the end is there at once, unless the user has yet to see how it came to it.
            reached = Math.min(next.today(), reached + 1);
            overSince = System.nanoTime();
            Duration day = next.offers().isEmpty() ? UNROLL : Duration.millis(Math.max(UNROLL.toMillis(), RACE_MILLIS / next.days()));
            unroll.pace(day, day);
            if (!exercises.look().welcomed()) exercises.look(exercises.look().welcomedNow());
            javafx.application.Platform.runLater(() -> {
                if (!closed && current == next && reached < next.days()) unroll.run();
            });
        }
    }

    private void leaveCase() {
        playback.stop();
        unroll.stop();
        current = null;
    }

    /** One day of a finished case, or several of those after its end. */
    private boolean unrollDay() {
        if (closed || current == null || !current.over() || reached >= current.days()) return false;
        boolean before = reached < current.today();
        arrive(Math.min(before ? current.today() : current.days(), reached + (before ? 1 : AFTERWARDS)));
        return reached < current.days();
    }

    /** The picture of a finished case comes to this day; on the day the case ended for the user everything is told. */
    private void arrive(int day) {
        boolean before = reached < current.today();
        reached = day;
        if (before && reached >= current.today()) overSince = System.nanoTime();
        if (again != null) return;
        chart.show(current, reached);
        if (before && reached >= current.today()) {
            showSide();
            headline(desk.table());
        } else if (before) {
            side.day(reached, current.days());
        }
    }

    private void finishUnrolling() {
        unroll.stop();
        if (current != null && current.over()) reached = current.days();
    }

    private void showCase(ReplayDesk.Table table) {
        ReplaySnapshot seen = drawn();
        if (seen == null) {
            if (table.problem().isEmpty()) empty.loading("Ein passender Verlauf wird gesucht …").action(null, null);
            else empty.show(Icons.SEARCH, table.problem()).action("Nochmal", desk::next);
            chart.clear();
            play.wait(true);
            return;
        }
        play.wait(false);
        play.requestLayout();
        int until = again != null ? again.days() : reached;
        if (chart.seen() == null || !same(chart.seen(), seen)) chart.begin(seen, until);
        else chart.show(seen, until);
        boolean fresh = !exercises.look().welcomed() && again == null && seen.phase() == Phase.ASKING && seen.exercise().trades();
        chart.hint(fresh ? seen.exercise().play() == Play.STOP ? "Zieh die Linie mit der Maus." : "Stopp und Ziel lassen sich mit der Maus ziehen." : null);
        showSide();
    }

    /** Whether two pictures belong to the same case; a snapshot carries no name, but no two cases have the same prices. */
    private static boolean same(ReplaySnapshot one, ReplaySnapshot other) {
        return one.exercise() == other.exercise() && one.bars().get(0).equals(other.bars().get(0));
    }

    private void showSide() {
        ReplaySnapshot seen = drawn();
        if (page != Page.PLAY || seen == null) return;
        boolean last = again == null && (cases > 0 ? here.size() >= cases : desk.table().roundOver());
        side.show(seen, again != null ? seen.days() : reached, playback.mode(), last && cases == 0 ? "Auswertung" : "Weiter");
    }

    private void headline(ReplayDesk.Table table) {
        boolean playing = page != Page.START;
        title.setText(playing ? table.exercise().title() : "Zeitreise");
        visible(dots, playing);
        visible(count, playing);
        visible(indicators, page == Page.PLAY);
        if (!playing) return;
        boolean open = page == Page.PLAY && again == null;
        List<ReplayRecord> played = new ArrayList<>(cases > 0 ? here : table.played());
        // A dot must not tell what the picture has not shown yet.
        boolean hidden = open && current != null && current.over() && reached < current.today();
        if (hidden && !played.isEmpty()) played.remove(played.size() - 1);
        int total = cases > 0 ? cases : ReplayDesk.ROUND;
        int at = Math.min(total - 1, played.size() - (!hidden && current != null && current.over() ? 1 : 0));
        dots.show(played, total, open ? at : again == null ? -1 : indexOf(played, again));
        count.setText("Fall " + ((open || again == null ? at : indexOf(played, again)) + 1) + " von " + total);
        visible(count, page == Page.PLAY);
    }

    private int indexOf(List<ReplayRecord> played, ReplaySnapshot looked) {
        for (int i = 0; i < played.size(); i++) if (album.get(played.get(i).key()) == looked) return i;
        return -1;
    }

    private void show(Page wanted) {
        if (page == wanted) return;
        page = wanted;
        root.setCenter(switch (wanted) {
            case START -> start;
            case PLAY -> play;
            case ROUND -> round;
        });
    }

    private void look(ReplayFiles.Look look) {
        IndicatorSpec volume = IndicatorSpec.of(IndicatorType.VOLUME);
        chart.setVolume(look.indicators().contains(volume));
        chart.setIndicators(look.indicators().stream().filter(spec -> !spec.equals(volume)).toList());
        if (page == Page.START) start.show(desk, !look.welcomed() && desk.records().isEmpty());
        else if (look.welcomed()) chart.hint(null);
    }

    private static void visible(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // ---- the picture with what stands beside or below it

    private final class PlayPane extends Region {
        PlayPane() {
            getStyleClass().add("replay-play");
            getChildren().addAll(chart, side(), empty);
            empty.setVisible(false);
            setMinSize(0, 0);
        }

        private ReplaySide side() {
            return ReplayView.this.side;
        }

        void wait(boolean waiting) {
            empty.setVisible(waiting);
            chart.setVisible(!waiting);
            side().setVisible(!waiting);
        }

        @Override protected void layoutChildren() {
            double width = getWidth(), height = getHeight();
            empty.resizeRelocate(0, 0, width, height);
            boolean narrow = width < NARROW;
            side().setFlat(narrow);
            if (narrow) {
                // Three warrants side by side need more room than a question.
                boolean listed = drawn() != null && !drawn().offers().isEmpty();
                double below = listed ? Math.max(200, Math.min(330, height * 0.56)) : Math.max(150, Math.min(230, height * 0.42));
                // The picture is what it is all about, and lower than this it would not be painted.
                below = Math.round(Math.min(below, Math.max(height / 3, height - ReplayChart.LOWEST)));
                chart.resizeRelocate(0, 0, width, Math.max(0, height - below));
                side().resizeRelocate(0, height - below, width, below);
            } else {
                double beside = Math.round(Math.max(ReplaySide.WIDTH, Math.min(320, width * 0.27)));
                chart.resizeRelocate(0, 0, width - beside, height);
                side().resizeRelocate(width - beside, 0, beside, height);
            }
        }
    }

    // ---- for tests

    ReplaySide side() {
        return side;
    }

    ReplayChart picture() {
        return chart;
    }

    ReplayStart startPage() {
        return start;
    }

    Playback playback() {
        return playback;
    }

    /** Whether the picture has come to the last day of the case. */
    boolean still() {
        return !unroll.moving() && !playback.moving();
    }
}
