package demo.ui.fx.setup.access;

import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.Watched;
import demo.ui.fx.research.sources.ProviderKeys;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.Access.Entry;
import demo.ui.fx.setup.access.AccessState.Kind;
import demo.ui.fx.setup.access.Accesses.Group;
import demo.ui.fx.setup.access.DataAccesses.ExportLink;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessesTest {
    private final TestVault vault = new TestVault();
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private int asked;

    private final KeePassAccess keePass = new KeePassAccess(vault.coupling());

    private Accesses accesses() {
        ProviderKeys keys = new ProviderKeys(() -> vault);
        String finnhub = SourceCatalog.FINNHUB.id();
        sources.add(SourceCatalog.FINNHUB, () -> keys.need("Finnhub"), () -> {
            asked++;
            sources.answered(finnhub, Watched.NEWS, 7, Duration.ZERO);
        });
        Access provider = new SourceAccess(new Access.Offer(finnhub, "Finnhub", "", "", "", List.of()), sources, keePass,
                Entry.key(key -> vault.store("Finnhub", "", key)), null);
        return new Accesses(keePass, List.of(new Group(Accesses.LOGIN, "Anmeldung", List.of(keePass)),
                new Group(Accesses.DATA, "Daten", List.of(provider))), Runnable::run);
    }

    @Test void onceKeePassIsOpenEverythingIsLookedAtAgain() {
        vault.keys.put("Finnhub", "DEMO-SCHLUESSEL");
        vault.closed();
        Accesses accesses = accesses();
        Access finnhub = accesses.find("finnhub").orElseThrow();
        int[] opened = new int[1];
        accesses.onOpen(() -> opened[0]++);

        accesses.look();
        assertEquals("geschlossen", keePass.state().text());
        assertEquals("KeePass ist zu", finnhub.state().text());
        assertEquals(0, asked, "nobody is asked without a key");

        // The user opens the database and presses "Prüfen" beside KeePass.
        vault.open();
        assertTrue(keePass.check().works());
        assertTrue(finnhub.state().works(), "without another click");
        assertEquals(1, asked);
        assertEquals(1, opened[0]);

        accesses.look();
        assertEquals(1, asked, "what works is not asked again only because the page is looked at");
    }

    @Test void couplingIsOneStepAndCanBeEnded() {
        vault.uncoupled();
        Accesses accesses = accesses();
        accesses.look();
        assertEquals("nicht gekoppelt", keePass.state().text());
        assertEquals("Koppeln", keePass.step().orElseThrow().name());

        assertTrue(keePass.take(keePass.step().orElseThrow()).works());
        assertTrue(keePass.step().isEmpty());
        assertEquals("Entkoppeln", keePass.more().getFirst().name());
        assertEquals(Kind.MISSING, keePass.take(keePass.more().getFirst()).kind());
    }

    @Test void theExportLinkOfFinvizHoldsTheToken() {
        assertEquals(new ExportLink("", "DEMO-TOKEN"), ExportLink.of("DEMO-TOKEN"));
        assertEquals(new ExportLink("https://elite.finviz.com/export.ashx", "DEMO-TOKEN"),
                ExportLink.of("https://elite.finviz.com/export.ashx?v=111&f=cap_large&auth=DEMO-TOKEN"));
        assertThrows(IllegalStateException.class, () -> ExportLink.of("https://elite.finviz.com/screener.ashx?v=111"));
        assertThrows(IllegalStateException.class, () -> ExportLink.of("https://elite.finviz.com/export ashx?auth=DEMO"));
    }

    @Test void aWaitingProviderIsNoFault() {
        sources.add(SourceCatalog.COMDIRECT, () -> new SourceNeed(SourceNeed.Kind.LOGIN, "nicht angemeldet"), null);
        sources.look();
        assertEquals(Kind.SIGNED_OUT, SourceAccess.state(sources.of("comdirect").orElseThrow()).kind());
    }
}
