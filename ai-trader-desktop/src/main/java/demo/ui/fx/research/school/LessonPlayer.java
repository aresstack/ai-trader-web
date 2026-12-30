package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Staff;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.application.Platform;

import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gives the lessons, one at a time: whoever starts another one ends the one before, and it begins once everything is put
 * back.
 */
final class LessonPlayer implements School.Player {
    private static final String ALOUD = "aloud";

    private final School school;
    private final FxPerspectives perspectives;
    private final PerspectiveHost host;
    private final LessonBar bar;
    private final AtomicInteger latest = new AtomicInteger();
    private final ExecutorService thread = Executors.newSingleThreadExecutor(work -> {
        Thread lessons = new Thread(work, "school");
        lessons.setDaemon(true);
        return lessons;
    });
    private volatile LessonRun running;
    private volatile Narrator reading = Narrator.silent();

    /** On the JavaFX thread. */
    LessonPlayer(School school, FxPerspectives perspectives, PerspectiveHost host) {
        this.school = school;
        this.perspectives = perspectives;
        this.host = host;
        bar = new LessonBar(this);
    }

    LessonBar bar() {
        return bar;
    }

    /** What is being shown right now. */
    Optional<LessonRun> running() {
        return Optional.ofNullable(running);
    }

    @Override public void lesson(Lesson lesson) {
        play(LessonScript.of(lesson));
    }

    @Override public void howTo(HowTo howTo) {
        play(LessonScript.of(howTo));
    }

    @Override public void term(GlossaryTerm term) {
        play(LessonScript.of(term));
    }

    private void play(LessonScript script) {
        int mine = latest.incrementAndGet();
        LessonRun before = running;
        if (before != null) before.end();
        thread.execute(() -> {
            // Clicked twice, only the last one is given.
            if (mine != latest.get()) return;
            Advisor advisor = LearnPage.advisor(script.advisor());
            LessonVoice voice = new LessonVoice(reading, Staff::voice, advisor.voice(), aloud());
            LessonRun[] run = new LessonRun[1];
            run[0] = new LessonRun(school, perspectives, host, script, voice, status -> Platform.runLater(() -> told(run[0], status)));
            running = run[0];
            if (mine != latest.get()) run[0].end();
            try {
                run[0].run();
            } finally {
                running = null;
            }
        });
    }

    private void told(LessonRun run, LessonRun.Status status) {
        bar.show(run, status);
    }

    // ── The voice ──────────────────────────────────────────────

    /** Another time to read, for tests. */
    void reading(Narrator pace) {
        reading = pace;
    }

    boolean aloud() {
        return !"aus".equals(school.store().noted(ALOUD, ""));
    }

    void setAloud(boolean on) {
        school.store().note(ALOUD, on ? "an" : "aus");
        LessonRun run = running;
        if (run != null) run.aloud(on);
    }

    // ── A question in between ──────────────────────────────────

    /** The lesson stands still, and the advisors' window opens with what is being shown at its input field. */
    void ask() {
        LessonRun run = running;
        if (run == null) return;
        run.pause();
        AdvisorComposer composer = AdvisorComposer.get();
        composer.attached().removeIf(attachment -> attachment.kind().equals(Suggestions.LESSON));
        composer.attach(new AdvisorAttachment(Suggestions.LESSON, run.script().title(), run.describe()));
    }
}
