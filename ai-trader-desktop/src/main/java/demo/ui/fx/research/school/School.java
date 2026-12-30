package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.SchoolStage;
import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The school as one thing for the whole program: what it teaches, the user's way through it, and the page its window
 * shows. The page is the same in every perspective and comes back after a restart. Its properties belong to the UI
 * thread; the methods of {@link SchoolDesk} may be called from anywhere.
 */
final class School implements SchoolDesk {
    enum Area {
        LEARN("Lernen"), LOOK_UP("Nachschlagen"), HOW_TO("Wie mache ich …?");

        final String label;

        Area(String label) {
            this.label = label;
        }
    }

    /** What plays a lesson in the program's real windows. */
    interface Player {
        void lesson(Lesson lesson);

        /** Shows how something is done. */
        void howTo(HowTo howTo);

        /** Shows where the program shows a term. */
        void term(GlossaryTerm term);

        /** The same for an advisor who was asked for it. */
        SchoolStage forAdvisors();
    }

    private final DesktopContext context;
    private final SchoolStore store;
    private final CompletableFuture<Schooling> loading;
    private final ObjectProperty<Area> area;
    private final StringProperty course;
    private final StringProperty lesson = new SimpleStringProperty("");
    private final StringProperty entry;
    private final StringProperty howTo;
    private final ObjectProperty<Player> player = new SimpleObjectProperty<>();
    private volatile Runnable opener = () -> { };

    /** @param loading the way through the lessons, once the files are read */
    School(DesktopContext context, SchoolStore store, CompletableFuture<Schooling> loading) {
        this.context = context;
        this.store = store;
        this.loading = loading;
        area = new SimpleObjectProperty<>(area(store.noted("area", "")));
        course = remembered("course");
        entry = remembered("entry");
        howTo = remembered("howTo");
        area.addListener((observable, before, now) -> store.note("area", now.name()));
    }

    private StringProperty remembered(String name) {
        StringProperty property = new SimpleStringProperty(store.noted(name, ""));
        property.addListener((observable, before, now) -> store.note(name, now));
        return property;
    }

    private static Area area(String name) {
        for (Area area : Area.values()) if (area.name().equals(name)) return area;
        return Area.LEARN;
    }

    DesktopContext context() {
        return context;
    }

    SchoolStore store() {
        return store;
    }

    /** The user's way through the lessons; waits for the files when they are still being read. */
    Schooling schooling() {
        return loading.join();
    }

    /** Calls back on the UI thread once the lessons are read, at once when they are. */
    void whenRead(Consumer<Schooling> use) {
        if (loading.isDone() && Platform.isFxApplicationThread()) use.accept(loading.join());
        else loading.thenAccept(read -> Platform.runLater(() -> use.accept(read)));
    }

    /** The exercises on old prices, once their package is part of the program. */
    Optional<SchoolReplay> replay() {
        return context.research().find(SchoolReplay.class);
    }

    // ── What the window shows ──────────────────────────────────

    ObjectProperty<Area> area() {
        return area;
    }

    /** Id of the course that lies open. */
    StringProperty course() {
        return course;
    }

    /** Id of the lesson that lies open for reading; empty while the course does. */
    StringProperty lesson() {
        return lesson;
    }

    /** The entry looked up last, see {@link LookUpPage}. */
    StringProperty entry() {
        return entry;
    }

    /** Id of the instruction read last. */
    StringProperty howTo() {
        return howTo;
    }

    // ── Playing ────────────────────────────────────────────────

    /** Empty until the main window is up. */
    ObjectProperty<Player> player() {
        return player;
    }

    void attach(Runnable opener) {
        this.opener = opener;
    }

    // ── From the rest of the program ───────────────────────────

    @Override public void open() {
        onFx(opener);
    }

    @Override public void start(String lessonId) {
        whenRead(schooling -> {
            Lesson lesson = schooling.library().lesson(lessonId).orElse(null);
            if (lesson != null && player.get() != null) player.get().lesson(lesson);
            else {
                area.set(Area.LEARN);
                opener.run();
            }
        });
    }

    /** Opens a lesson to read it. */
    void showLesson(String id) {
        whenRead(schooling -> schooling.library().lesson(id).ifPresent(found -> {
            course.set(found.course());
            lesson.set(found.id());
            show(Area.LEARN);
        }));
    }

    @Override public void showTerm(String term) {
        whenRead(schooling -> {
            schooling.library().term(term).ifPresent(found -> entry.set(LookUpPage.key(found)));
            show(Area.LOOK_UP);
        });
    }

    @Override public void showHowTo(String howToId) {
        whenRead(schooling -> {
            schooling.library().howTo(howToId).ifPresent(found -> howTo.set(found.id()));
            show(Area.HOW_TO);
        });
    }

    @Override public void showHelp(PanelKind kind) {
        onFx(() -> {
            entry.set(LookUpPage.key(kind));
            show(Area.LOOK_UP);
        });
    }

    @Override public void showReplay(String exerciseId) {
        onFx(() -> {
            replay().ifPresent(exercises -> exercises.choose(exerciseId));
            course.set(LearnPage.REPLAY);
            lesson.set("");
            show(Area.LEARN);
        });
    }

    private void show(Area wanted) {
        area.set(wanted);
        opener.run();
    }

    private static void onFx(Runnable run) {
        if (Platform.isFxApplicationThread()) run.run();
        else Platform.runLater(run);
    }
}
