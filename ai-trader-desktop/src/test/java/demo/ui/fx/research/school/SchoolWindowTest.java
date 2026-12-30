package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.trading.FxHarness;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static demo.ui.fx.trading.FxHarness.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** The school's window as a user operates it: first questions, courses, glossary, calculators and instructions. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SchoolWindowTest {
    @TempDir Path home;
    private FxHarness desk;
    private School school;
    private SchoolPanel panel;

    @BeforeEach void open() throws Exception {
        desk = FxHarness.create(home, TradingDesk.unavailable(), Map.of());
        TraderProfiles profiles = new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() {
                return Optional.empty();
            }

            @Override public void save(TraderProfile profile) {
            }
        }, Runnable::run);
        desk.context.research().provide(TraderProfiles.class, profiles);
        SchoolStore store = new SchoolStore(home.resolve("school"));
        school = new School(desk.context, store, CompletableFuture.completedFuture(
                new Schooling(SchoolFiles.bundled().content(), store, profiles, Clock.systemUTC())));
        panel = onFx(() -> new SchoolPanel(school, desk.workspace));
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            panel.close();
            return null;
        });
        desk.close();
    }

    @Test void pictures() throws Exception {
        for (Theme theme : Theme.values()) {
            String name = "school-" + theme.name().toLowerCase(java.util.Locale.ROOT) + "-";
            StackPane root = onFx(() -> {
                if (panel.node().getParent() instanceof StackPane before) before.getChildren().clear();
                return new StackPane(panel.node());
            });
            desk.show(root, theme, 1240, 760);
            shot(name + "1-first");
            onFx(() -> {
                Button skip;
                while ((skip = button("Überspringen")) != null) skip.fire();
                school.area().set(School.Area.LEARN);
                school.lesson().set("");
                return null;
            });
            shot(name + "2-courses");
            onFx(() -> {
                school.showLesson("derivate/optionsschein-auswaehlen");
                return null;
            });
            shot(name + "3-lesson");
            onFx(() -> {
                school.showTerm("Omega");
                return null;
            });
            shot(name + "4-term");
            for (Calculators.Kind kind : Calculators.Kind.values()) {
                onFx(() -> {
                    school.entry().set(LookUpPage.key(kind));
                    return null;
                });
                shot(name + "5-" + kind.id);
            }
            onFx(() -> {
                school.showHelp(com.aresstack.aitrader.application.workspace.PanelKind.WARRANTS);
                return null;
            });
            shot(name + "6-window");
            onFx(() -> {
                school.showHowTo("optionsschein-finden");
                return null;
            });
            shot(name + "7-howto");
        }
    }

    private Button button(String text) {
        for (Node node : panel.node().lookupAll(".button")) if (node instanceof Button button && text.equals(button.getText())) return button;
        return null;
    }

    private void shot(String name) throws Exception {
        onFx(() -> {
            Parent root = panel.node().getScene().getRoot();
            root.applyCss();
            root.layout();
            UiPreview.write(root, name + ".png");
            return null;
        });
    }
}
