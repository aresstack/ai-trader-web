package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.school.Course;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.trading.FxHarness;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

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
    private final MeasuredHammer evidence = new MeasuredHammer();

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
        desk.context.research().provide(Evidence.class, evidence);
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

    @Test void inANarrowWindowNoQuestionIsCutOffAndTheEntryOpenedFromOutsideIsInSight() throws Exception {
        StackPane root = onFx(() -> {
            ((StackPane) panel.node().getParent()).getChildren().clear();
            return new StackPane(panel.node());
        });
        desk.show(root, Theme.METAL, 560, 420);
        for (PanelKind kind : List.of(PanelKind.WARRANTS, PanelKind.CHART, PanelKind.WATCHLIST)) {
            onFx(() -> {
                school.showHelp(kind);
                lay();
                return null;
            });
            // The list knows how high its lines are once it has been laid out.
            Thread.sleep(200);
            shot("school-narrow-" + kind.id());
            assertEquals(List.of(), onFx(() -> page().lookupAll(".article .school-link").stream().map(Button.class::cast)
                    .filter(link -> !((Text) link.lookup(".text")).getText().equals(link.getText())).map(Button::getText).toList()), "cut off");
            assertEquals(kind.label(), onFx(this::chosenInSight));
        }
    }

    /** The entry chosen in the list beside the page, or what is wrong with it. */
    private String chosenInSight() {
        ListView<?> list = (ListView<?>) page().lookup(".entries .list-view");
        for (Node node : list.lookupAll(".list-cell")) {
            if (!(node instanceof ListCell<?> cell) || !cell.isSelected() || cell.isEmpty()) continue;
            Bounds line = cell.localToScene(cell.getLayoutBounds()), sight = list.localToScene(list.getLayoutBounds());
            return sight.contains(line) ? cell.getText() : cell.getText() + " is out of sight";
        }
        return "none is chosen";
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

    @Test void howOftenAPatternWasRightStandsOnItsPage() throws Exception {
        onFx(() -> {
            school.showTerm("Omega");
            return null;
        });
        assertFalse(onFx(() -> texts().contains("Gemessen")), "only where there is something to measure");
        onFx(() -> {
            school.showTerm("Hammer");
            return null;
        });
        assertEquals("Noch nicht gemessen.", onFx(() -> figures().getText()));
        evidence.measure();
        String said = onFx(() -> figures().getText().replace('\u00a0', ' '));
        assertEquals("Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle. Kein messbarer Vorteil.", said);
        assertTrue(onFx(() -> figures().getTooltip().getText().replace('\u00a0', ' ').contains("im Mittel +1,1 % (sonst +0,6 %)")));

        onFx(() -> {
            figures().fire();
            return null;
        });
        assertEquals("Hammer", onFx(() -> Window.getWindows().stream().filter(PopupWindow.class::isInstance)
                .map(window -> window.getScene().getRoot().lookup("#evidence-title")).filter(java.util.Objects::nonNull).map(title -> ((Label) title).getText()).findFirst().orElse("")));
        assertEquals(1, evidence.followed(), "the page before this one has let go");
        onFx(() -> {
            Window.getWindows().stream().filter(PopupWindow.class::isInstance).toList().forEach(Window::hide);
            school.showTerm("Omega");
            return null;
        });
        assertEquals(0, evidence.followed(), "a page that is gone follows nothing");
    }

    private Hyperlink figures() {
        lay();
        return (Hyperlink) page().lookup(".measured .hyperlink");
    }

    /** One signal that is measured while the page is open; invented figures. */
    private static final class MeasuredHammer implements Evidence {
        private static final EvidenceSubject HAMMER = new EvidenceSubject("pattern/hammer", EvidenceFamily.CANDLE_PATTERN, "Hammer", Expectation.HIGHER, "Langer Docht nach unten.");
        private static final EvidenceReport REPORT = new EvidenceReport(HAMMER, Situation.ANY, 40, LocalDate.of(2017, 3, 1), LocalDate.of(2023, 11, 1),
                LocalDate.of(2026, 2, 27), 0.7, List.of(new Outcome(10, 214, 180, 1.1, 0.8, 54, 0.6, 52, -0.1, 1.1, 0.5, 70, 0.4, Verdict.NO_DIFFERENCE)));
        private final List<Runnable> followers = new CopyOnWriteArrayList<>();
        private volatile boolean measured;

        void measure() {
            measured = true;
            followers.forEach(Runnable::run);
        }

        /** Pages that wait for news; the card has followers of its own. */
        int followed() {
            return followers.size() - (int) Window.getWindows().stream().filter(window -> window instanceof PopupWindow && window.getScene().getRoot().lookup("#evidence-title") != null).count();
        }

        @Override public List<EvidenceSubject> subjects() {
            return List.of(HAMMER);
        }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            return measured && subjectId.equals(HAMMER.id()) && situation.equals(Situation.ANY) ? Optional.of(REPORT) : Optional.empty();
        }

        @Override public Situation situation(String isin) {
            return Situation.ANY;
        }

        @Override public List<SignalDay> signals(String isin, int tradingDays) {
            return List.of();
        }

        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
            return List.of();
        }

        @Override public EvidenceStatus status() {
            return measured ? new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 40, LocalDate.of(2026, 2, 27), Instant.EPOCH, "") : EvidenceStatus.NOTHING;
        }

        @Override public Subscription observe(Runnable changed) {
            followers.add(changed);
            return () -> followers.remove(changed);
        }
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
            evidence.measure();
            onFx(() -> {
                school.showTerm("Hammer");
                return null;
            });
            shot(name + "4-term-measured");
            for (Calculators.Kind kind : Calculators.Kind.values()) {
                onFx(() -> {
                    school.entry().set(LookUpPage.key(kind));
                    return null;
                });
                shot(name + "5-" + kind.id);
            }
            onFx(() -> {
                school.showHelp(PanelKind.WARRANTS);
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
