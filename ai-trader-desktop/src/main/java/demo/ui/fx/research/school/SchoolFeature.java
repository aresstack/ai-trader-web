package demo.ui.fx.research.school;

import com.aresstack.aitrader.application.school.Schooling;
import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.school.GlossaryTerm;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.ui.Terms;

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
        SchoolStore store = new SchoolStore(setup.folder("school"));
        // About two hundred small files: read beside the start of the program, not in its way.
        CompletableFuture<Schooling> loading = CompletableFuture.supplyAsync(() -> read(setup, store), setup.environment().worker());
        School school = new School(setup.context(), store, loading);
        setup.services().provide(SchoolDesk.class, school);
        setup.views().panel(PanelKind.SCHOOL, (state, context, workspace) -> new SchoolPanel(school, workspace));
        Terms.setGlossary(term -> school.schooling().library().term(term).map(GlossaryTerm::brief));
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
