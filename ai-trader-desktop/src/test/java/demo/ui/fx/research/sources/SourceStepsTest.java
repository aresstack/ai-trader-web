package demo.ui.fx.research.sources;

import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceNeed.Kind;
import com.aresstack.aitrader.application.sources.SourceStatus;
import demo.ui.fx.setup.access.AccessState;
import demo.ui.fx.setup.access.Accesses;
import demo.ui.fx.setup.access.FakeAccess;
import demo.ui.fx.setup.access.KeePassAccess;
import demo.ui.fx.setup.access.TestVault;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whatever keeps a source from delivering, its row offers the one step that helps, and nothing where nothing does. */
class SourceStepsTest {
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private final List<String> done = new ArrayList<>();
    private final TestVault vault = new TestVault();
    private final FakeAccess finnhub = new FakeAccess("finnhub", AccessState.Kind.WORKS).optional();
    private final FakeAccess marketaux = new FakeAccess("marketaux", AccessState.Kind.USED_UP);
    private final Accesses accesses = new Accesses(new KeePassAccess(vault.coupling()),
            List.of(new Accesses.Group("data", "Daten", List.of(finnhub, marketaux))), Runnable::run);
    private final SourceSteps steps = new SourceSteps(accesses, null, on -> done.add("gdelt " + on), new SourceSteps.Desk() {
        @Override public void ask(String id) {
            done.add("ask " + id);
        }

        @Override public boolean asks(String id) {
            return !id.equals(SourceCatalog.MORGAN_STANLEY.id());
        }

        @Override public void keePass() {
            done.add("keepass");
        }

        @Override public void access(String id) {
            done.add("access " + id);
        }

        @Override public void feeds() {
            done.add("feeds");
        }

        @Override public void subscriptions() {
            done.add("subscriptions");
        }

        @Override public void work(Runnable doing) {
            doing.run();
        }
    });

    private SourceStatus waits(DataSource source, Kind kind) {
        SourceNeed need = new SourceNeed(kind, "fehlt");
        sources.keepOutOfLog();
        sources.add(source, () -> need, null);
        sources.waiting(source.id(), need);
        return sources.of(source.id()).orElseThrow();
    }

    private SourceStatus failed(DataSource source, Kind help) {
        sources.keepOutOfLog();
        sources.add(source, null, null);
        sources.failed(source.id(), "Teil", "ging nicht", help, Duration.ZERO);
        return sources.of(source.id()).orElseThrow();
    }

    /** What the row offers and what the click then does. */
    private String step(SourceStatus status) {
        done.clear();
        return steps.of(status).map(step -> {
            step.go().run();
            return step.text() + " > " + String.join(", ", done);
        }).orElse("");
    }

    @Test void whatIsMissingLeadsToWhereItIsEntered() {
        assertEquals("Schlüssel eintragen > access finnhub", step(waits(SourceCatalog.FINNHUB, Kind.KEY)));
        // A refused key is a failed request, and the same step helps.
        assertEquals("Schlüssel eintragen > access finnhub", step(failed(SourceCatalog.FINNHUB, Kind.KEY)));
        assertEquals("Kontakt eintragen > access sec-filings", step(failed(SourceCatalog.SEC, Kind.CONTACT)));
        assertEquals("Adresse eintragen > access argos", step(waits(SourceCatalog.ARGOS, Kind.SETUP)));
        assertEquals("Feeds wählen > feeds", step(waits(SourceCatalog.FEEDS, Kind.SETUP)));
        assertEquals("Abo anlegen > subscriptions", step(waits(SourceCatalog.SUBSCRIPTIONS, Kind.SETUP)));
    }

    @Test void aClosedKeePassIsAskedAgainAndOneThatWasNeverCoupledIsCoupledFirst() {
        SourceStatus waiting = waits(SourceCatalog.FINNHUB, Kind.KEEPASS);
        assertTrue(SourceSteps.waitsForKeePass(waiting));
        assertEquals("Erneut prüfen > keepass", step(waiting));
        vault.uncoupled();
        assertEquals("KeePass koppeln > access keepass", step(waiting));
    }

    @Test void whatIsSwitchedOffIsSwitchedOnFromTheRow() {
        finnhub.answers(AccessState.Kind.OFF);
        assertEquals("Einschalten > ", step(waits(SourceCatalog.FINNHUB, Kind.SWITCHED_OFF)));
        assertEquals(AccessState.Kind.WORKS, finnhub.state().kind());
        // GDELT asks for nothing, so there is no access to it, only the choice.
        assertEquals("Einschalten > gdelt true", step(waits(SourceCatalog.GDELT, Kind.SWITCHED_OFF)));
        assertTrue(steps.optional("gdelt") && steps.optional("finnhub"));
        assertFalse(steps.optional("marketaux") || steps.optional("us-treasury"));
    }

    @Test void aFailureCanBeTriedAgainUnlessTheDaysAnswersAreSpent() {
        assertEquals("Erneut prüfen > ask us-treasury", step(failed(SourceCatalog.TREASURY, Kind.NOTHING)));
        marketaux.check();
        assertEquals("", step(failed(SourceCatalog.MARKETAUX, Kind.NOTHING)));
    }

    /** The issuer is asked about one of its products only: a click could not ask anything. */
    @Test void whatIsOnlyAskedForSomethingParticularOffersNoCheck() {
        sources.keepOutOfLog();
        sources.add(SourceCatalog.MORGAN_STANLEY, null, null);
        assertEquals("", step(sources.of("morgan-stanley").orElseThrow()));
        assertEquals("", step(failed(SourceCatalog.MORGAN_STANLEY, Kind.NOTHING)));
        assertEquals("", step(waits(SourceCatalog.MORGAN_STANLEY, Kind.SWITCHED_OFF)));
    }

    @Test void whatDeliversNeedsNothing() {
        sources.keepOutOfLog();
        sources.add(SourceCatalog.ECB, null, null);
        assertEquals("Jetzt prüfen > ask ecb", step(sources.of("ecb").orElseThrow()));
        sources.answered("ecb", "Zinsen", 10, Duration.ZERO);
        assertEquals("", step(sources.of("ecb").orElseThrow()));
    }
}
