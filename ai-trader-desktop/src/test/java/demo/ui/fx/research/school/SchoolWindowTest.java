package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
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
    private TraderProfiles profiles;
    private School school;
    private SchoolPanel panel;
    private Instant now = Instant.parse("2026-03-02T11:30:00Z");

    @BeforeEach void open() throws Exception {
        desk = FxHarness.create(home, TradingDesk.unavailable(), Map.of());
        profiles = new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() {
                return Optional.empty();
            }

            @Override public void save(TraderProfile profile) {
            }
        }, Runnable::run);
        desk.context.research().provide(TraderProfiles.class, profiles);
        SchoolStore store = new SchoolStore(home.resolve("school"));
        school = new School(desk.context, store, CompletableFuture.completedFuture(
                new Schooling(SchoolFiles.bundled().content(), store, profiles, new Clock() {
                    @Override public ZoneId getZone() {
                        return ZoneId.of("Europe/Berlin");
                    }

                    @Override public Clock withZone(ZoneId zone) {
                        return this;
                    }

                    @Override public Instant instant() {
                        return now;
                    }
                })));
        panel = onFx(() -> new SchoolPanel(school, desk.workspace));
        desk.show(onFx(() -> new StackPane(panel.node())), Theme.METAL, 1240, 760);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            panel.close();
            return null;
        });
        desk.close();
    }

    @Test void theFirstQuestionsPutTheCoursesInOrder() throws Exception {
        List<String> usual = school.schooling().courses().stream().map(Course::id).toList();
        onFx(() -> {
            press("Ich handle regelmäßig");
            press("Nur mit Optionsscheinen, Knock-outs und Zertifikaten");
            press("Den passenden Optionsschein auswählen");
            return null;
        });
        List<String> own = school.schooling().courses().stream().map(Course::id).toList();
        assertEquals("derivate", own.getFirst());
        assertNotEquals(usual, own);
        assertTrue(school.schooling().firstQuestions().isEmpty(), "asked only once");
        assertNotNull(onFx(() -> panel.node().lookup("#school-start")), "then the head offers the next lesson");
        // What was said belongs to "Mein Handel" as well, so nobody is asked twice.
        assertEquals(TraderProfile.Experience.EXPERT, profiles.current().experience());
    }

    @Test void searchingShowsTheBestEntryAtOnceAndBackLeadsToTheOneBefore() throws Exception {
        onFx(() -> {
            school.showTerm("Kerze");
            panel.node().applyCss();
            field("school-search", School.Area.LOOK_UP).setText("omeg");
            return null;
        });
        assertEquals("begriff:Omega", onFx(() -> school.entry().get()));
        assertTrue(onFx(() -> texts().contains("Omega")));
        onFx(() -> {
            press("Kerze");
            return null;
        });
        assertEquals("begriff:Kerze", onFx(() -> school.entry().get()));
    }

    @Test void aLessonCanBeReadAndItsQuestionsComeBackDaysLater() throws Exception {
        String id = "derivate/optionsschein-auswaehlen";
        Lesson lesson = school.schooling().library().lesson(id).orElseThrow();
        LessonStep.Question question = lesson.steps().stream().filter(LessonStep.Question.class::isInstance).map(LessonStep.Question.class::cast).findFirst().orElseThrow();
        onFx(() -> {
            school.showLesson(id);
            press(question.choices().get(question.right()));
            return null;
        });
        assertTrue(onFx(() -> texts().contains(question.because(question.right()))), "the reason stands below the answer");
        school.schooling().finished(lesson);
        now = now.plus(Duration.ofDays(8));
        assertFalse(school.schooling().refresher().isEmpty());
    }

    @Test void theCalculatorsWorkWhileOneTypes() throws Exception {
        onFx(() -> {
            school.entry().set(LookUpPage.key(Calculators.Kind.LOSS));
            school.area().set(School.Area.LOOK_UP);
            named("Verlust").setText("50");
            return null;
        });
        assertTrue(onFx(() -> texts().contains("+100 %")), () -> texts().toString());
        onFx(() -> {
            school.entry().set(LookUpPage.key(Calculators.Kind.LEVERAGE));
            named("Bezugsverhältnis").setText("10:1");
            return null;
        });
        assertTrue(onFx(() -> texts().contains("Omega 7,5")), () -> texts().toString());
        onFx(() -> {
            school.entry().set(LookUpPage.key(Calculators.Kind.SIZE));
            named("Stopp").setText("60");
            return null;
        });
        assertTrue(onFx(() -> texts().contains("Der Stopp liegt unter dem Einstieg.")), () -> texts().toString());
    }

    @Test void nothingStartsALessonBeforeTheProgramCanPlayIt() throws Exception {
        onFx(() -> {
            while (button("Überspringen") != null) press("Überspringen");
            return null;
        });
        assertTrue(onFx(() -> panel.node().lookup("#school-start").isDisabled()));
        List<String> played = new java.util.concurrent.CopyOnWriteArrayList<>();
        onFx(() -> {
            school.player().set(new School.Player() {
                @Override public void lesson(Lesson lesson) {
                    played.add(lesson.id());
                }

                @Override public void howTo(com.aresstack.aitrader.domain.school.HowTo howTo) {
                    played.add(howTo.id());
                }

                @Override public void term(com.aresstack.aitrader.domain.school.GlossaryTerm term) {
                    played.add(term.term());
                }

                @Override public com.aresstack.aitrader.application.school.SchoolStage forAdvisors() {
                    throw new IllegalStateException("No advisor asked.");
                }
            });
            ((Button) panel.node().lookup("#school-start")).fire();
            school.showHowTo("optionsschein-finden");
            press("Zeig es mir");
            return null;
        });
        assertEquals(List.of(school.schooling().next().orElseThrow().id(), "optionsschein-finden"), played);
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

    /** The page on screen; the ones of the other tabs are there as well but nobody sees them. */
    private Node page() {
        for (Node node : panel.node().lookupAll(".school-tabs > .tab-content-area")) if (node.isVisible()) return node;
        return panel.node();
    }

    private Button button(String text) {
        for (Node node : page().lookupAll(".button")) {
            if (node instanceof Button button && (text.equals(button.getText()) || text.equals(button.getAccessibleText()))) return button;
        }
        return null;
    }

    private void press(String text) {
        lay();
        Button button = button(text);
        assertNotNull(button, () -> "no button " + text + " in " + texts());
        button.fire();
        lay();
    }

    private void lay() {
        panel.node().getScene().getRoot().applyCss();
        panel.node().getScene().getRoot().layout();
    }

    private TextField field(String id, School.Area area) {
        school.area().set(area);
        lay();
        return ((demo.ui.fx.ui.SearchField) page().lookup("#" + id)).textField();
    }

    private TextField named(String name) {
        lay();
        for (Node node : page().lookupAll(".text-field")) if (node instanceof TextField field && name.equals(field.getAccessibleText())) return field;
        throw new AssertionError("no field " + name + " in " + texts());
    }

    private List<String> texts() {
        lay();
        return page().lookupAll(".label").stream().map(node -> ((Label) node).getText()).toList();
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
