package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.school.SchoolTools;
import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.shortcut.DeskShortcuts;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.school.replay.ReplayFeature;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shortcut.FxShortcuts;
import demo.ui.fx.ui.Terms;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Entry point of the trading school: its window with the lessons, the glossary and the instructions, the words behind
 * every technical term in the program, and the help for each window. See {@code docs/architecture/trading-schule.md}.
 */
public final class SchoolFeature {
    private static final System.Logger LOG = System.getLogger(SchoolFeature.class.getName());

    private SchoolFeature() {
    }

    public static void install(ResearchSetup setup) {
        ReplayFeature.install(setup);
        SchoolStore store = new SchoolStore(setup.folder("school"));
        // About two hundred small files: read beside the start of the program, not in its way.
        CompletableFuture<Schooling> loading = CompletableFuture.supplyAsync(() -> read(setup, store), setup.environment().worker());
        School school = new School(setup.context(), store, loading);
        setup.services().provide(SchoolDesk.class, school);
        SchoolTools.register(setup.tools(), school::schooling, () -> setup.services().findOr(Evidence.class, Evidence.none()),
                () -> Optional.ofNullable(school.player().get()).map(School.Player::forAdvisors).orElse(null));
        setup.views().panel(PanelKind.SCHOOL, (state, context, workspace) -> new SchoolPanel(school, workspace));
        // Before the first window is built: its menu ends with "Hilfe".
        SchoolHelp.install(school);
        Terms.setGlossary(term -> school.schooling().library().term(term).map(GlossaryTerm::brief));
        setup.services().find(ProgramSearch.class).ifPresent(search ->
                loading.thenAccept(schooling -> SchoolEntries.register(search, school, schooling.library())));
    }

    /**
     * Connects the school with the main window once it is up: the help key, the menus of the windows, and the way to the
     * school's own window.
     *
     * @param open brings the school's window on screen, wherever the user keeps it
     */
    public static void attach(DesktopContext context, Stage stage, FxPerspectives perspectives, PerspectiveHost host,
                              FxShortcuts shortcuts, Runnable open) {
        if (!(context.research().find(SchoolDesk.class).orElse(null) instanceof School school)) return;
        school.attach(open);
        Terms.setMore(school::showTerm);
        LessonStage.tidy(school.store(), perspectives);
        LessonDepot.tidy(school.store(), context);
        LessonPlayer player = new LessonPlayer(school, perspectives, host);
        // While a lesson runs, its bar lies above the status bar.
        if (stage.getScene().getRoot() instanceof BorderPane window) {
            Node status = window.getBottom();
            window.setBottom(null);
            window.setBottom(status == null ? player.bar() : new VBox(player.bar(), status));
        }
        school.player().set(player);
        SchoolOffers offers = new SchoolOffers(school, player);
        school.whenRead(schooling -> new SchoolHabits(player, perspectives, new LessonGoals(context, perspectives, Stagehand.get()), schooling, offers::searchOpened)
                .follow(stage.getScene()));
        shortcuts.on(DeskShortcuts.HELP, () ->
                SchoolHelp.window(stage.getScene(), perspectives, host).ifPresentOrElse(school::showHelp, school::open));
    }

    private static Schooling read(ResearchSetup setup, SchoolStore store) {
        SchoolFiles.Loaded loaded = SchoolFiles.bundled();
        loaded.problems().forEach(problem -> LOG.log(System.Logger.Level.WARNING, "Trading-Schule: " + problem));
        TraderProfiles profiles = setup.services().find(TraderProfiles.class).orElseGet(() -> new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() {
                return Optional.empty();
            }

            @Override public void save(TraderProfile profile) {
            }
        }, Runnable::run));
        return new Schooling(loaded.content(), store, profiles, setup.environment().clock());
    }
}
