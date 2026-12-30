package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.replay.PatternCases;
import com.aresstack.aitrader.application.replay.CaseFinder;
import com.aresstack.aitrader.application.replay.InventedCourses;
import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.application.replay.ReplayLibrary;
import com.aresstack.aitrader.application.replay.RoundMaker;
import com.aresstack.aitrader.domain.replay.ReplayCosts;
import com.aresstack.aitrader.domain.replay.ReplayCourse;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplaySession;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.UiPreview;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;

/** Pictures of the exercises for looking at them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReplayPreviewTest {
    @TempDir Path folder;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ReplayDesk desk;
    private ReplayView view;
    private Stage stage;

    private void open(ReplayExercise exercise, double width, double height, Theme theme, long seed) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // started before
        }
        ReplayLibrary none = new ReplayLibrary() {
            @Override public List<Entry> entries() {
                return List.of();
            }

            @Override public Optional<ReplayCourse> course(Entry entry) {
                return Optional.empty();
            }
        };
        List<CaseFinder> finders = new ArrayList<>(CaseFinder.basic());
        finders.add(new PatternCases());
        ReplayFiles files = new ReplayFiles(folder);
        onFx(() -> {
            ThemeManager.get().preview(theme);
            desk = new ReplayDesk(new RoundMaker(none, new InventedCourses(ReplayCast.bundled()), finders, new Random(seed)), files,
                    () -> ReplayCosts.USUAL.withAmount(2000), Clock.systemUTC(), worker, Platform::runLater);
            view = (ReplayView) new ReplayExercises(desk, files, worker, () -> { }).open(exercise == null ? null : exercise.id(), 0, null, null, () -> { });
            stage = new Stage();
            Scene scene = new Scene(new StackPane(view.node()), width, height);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
        await("the results are read", () -> onFx(desk::loaded));
        if (exercise != null) await("a case", () -> onFx(() -> desk.table().snapshot() != null));
        Thread.sleep(250);
    }

    private void shot(String name) throws Exception {
        Thread.sleep(250);
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), "replay-" + name + ".png");
            return null;
        });
    }

    private void close() throws Exception {
        onFx(() -> {
            view.close();
            stage.close();
            return null;
        });
    }

    private void fx(Runnable action) throws Exception {
        onFx(() -> {
            action.run();
            return null;
        });
    }

    @Test void pictures() throws Exception {
        String which = System.getenv().getOrDefault("REPLAY_SHOTS", "");
        Theme theme = which.contains("metal") ? Theme.METAL : Theme.DARK;
        double width = which.contains("small") ? 700 : 1080, height = which.contains("small") ? 520 : 700;
        if (which.contains("narrow")) {
            width = 520;
            height = 560;
        }
        String mark = (theme.dark() ? "dark" : "metal") + "-" + (int) width + "-";
        open(null, width, height, theme, 5);
        shot(mark + "start-new");
        for (ReplayExercise exercise : ReplayExercise.values()) {
            fx(() -> desk.open(exercise));
            await("a case", () -> onFx(() -> desk.table().snapshot() != null));
            shot(mark + exercise.id() + "-1");
            fx(() -> {
                switch (exercise.play()) {
                    case TRADE -> desk.buy();
                    case STOP -> desk.stop(94);
                    default -> { }
                }
            });
            if (exercise.play() != ReplayExercise.Play.NAME) {
                fx(() -> {
                    if (exercise.play() != ReplayExercise.Play.STOP) for (int i = 0; i < 7; i++) desk.day();
                });
                shot(mark + exercise.id() + "-2");
            }
            fx(() -> {
                switch (exercise.play()) {
                    case STOP -> desk.buy();
                    case NAME -> desk.answer(desk.table().snapshot().choices().get(0).id());
                    default -> desk.sell();
                }
            });
            if (exercise.play() == ReplayExercise.Play.STOP) {
                Thread.sleep(400);
                shot(mark + exercise.id() + "-2b");
            }
            Thread.sleep(3400);
            shot(mark + exercise.id() + "-3");
        }
        fx(() -> desk.open(null));
        shot(mark + "start-played");
        // Two whole rounds, then what came of them.
        Random random = new Random(3);
        for (ReplayExercise exercise : List.of(ReplayExercise.SELLING, ReplayExercise.FALLING_KNIFE)) {
            fx(() -> desk.open(exercise));
            while (!onFx(() -> desk.table().roundOver())) {
                await("a case", () -> onFx(() -> desk.table().snapshot() != null || desk.table().roundOver()));
                fx(() -> {
                    if (desk.table().roundOver()) return;
                    if (desk.table().snapshot().over()) {
                        desk.next();
                        return;
                    }
                    if (exercise == ReplayExercise.FALLING_KNIFE && random.nextInt(4) == 0) {
                        desk.skip();
                        return;
                    }
                    desk.buy();
                    for (int days = 3 + random.nextInt(20); days > 0 && !desk.table().snapshot().over(); days--) desk.day();
                    if (!desk.table().snapshot().over()) desk.sell();
                });
            }
            Thread.sleep(2500);
            fx(() -> view.side().mainButton().fire());
            shot(mark + "round-" + exercise.id());
        }
        fx(() -> desk.open(null));
        shot(mark + "start-balance");
        close();
    }
}
