package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.context.ContextHttp;
import com.aresstack.aitrader.adapter.context.DailyBudget;
import com.aresstack.aitrader.adapter.context.MarketauxNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.Watched;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.Access.Entry;
import demo.ui.fx.setup.access.Access.Offer;
import demo.ui.fx.setup.access.AccessState.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceAccessTest {
    private final DataSources sources = new DataSources(Clock.systemUTC());
    private final AtomicBoolean coupled = new AtomicBoolean(true);
    private final KeePassAccess keePass = new KeePassAccess(new KeePassAccess.Coupling(coupled::get, List::of, List::of, () -> coupled.set(false)));

    private SourceAccess access(DataSource source, Entry entry) {
        return new SourceAccess(new Offer(source.id(), source.name(), "", "", "", List.of()), sources, keePass, entry, null);
    }

    private SourceAccess finnhub() {
        return access(SourceCatalog.FINNHUB, Entry.key(key -> { }));
    }

    @Test void theRegisterSaysHowAProviderDoes() {
        SourceAccess access = finnhub();
        String id = access.id();
        sources.add(SourceCatalog.FINNHUB, null, null);
        assertEquals("noch nicht geprüft", access.state().text());

        sources.answered(id, Watched.NEWS, 12, Duration.ofMillis(300));
        assertEquals("funktioniert", access.state().text());

        sources.failed(id, Watched.FACTS, "dieser Abruf gehört nicht zum gebuchten Tarif", null, Duration.ZERO);
        assertEquals("funktioniert teilweise", access.state().text());
        assertTrue(access.state().reason().contains("Tarif"));

        sources.forget(id);
        sources.failed(id, Watched.NEWS, "Finnhub lehnt den Schlüssel ab", SourceNeed.Kind.KEY, Duration.ZERO);
        assertEquals(Kind.REFUSED, access.state().kind());

        sources.failed(id, Watched.NEWS, "Finnhub antwortet nicht", null, Duration.ZERO);
        assertEquals(AccessState.of(Kind.SILENT, "Finnhub antwortet nicht"), access.state());
    }

    @Test void whatIsMissingIsToldApart() {
        SourceAccess access = finnhub();
        AtomicReference<SourceNeed> need = new AtomicReference<>(new SourceNeed(SourceNeed.Kind.KEY, "der Schlüssel fehlt"));
        sources.add(SourceCatalog.FINNHUB, need::get, () -> sources.answered(access.id(), Watched.NEWS, 3, Duration.ZERO));
        assertEquals("fehlt", access.check().text());

        need.set(new SourceNeed(SourceNeed.Kind.KEEPASS, "KeePass antwortet nicht"));
        assertEquals("KeePass ist zu", access.check().text());
        coupled.set(false);
        assertEquals("fehlt", access.check().text(), "without a coupling there is nothing to open");
        coupled.set(true);

        need.set(new SourceNeed(SourceNeed.Kind.SWITCHED_OFF, "ausgeschaltet"));
        assertEquals("ausgeschaltet", access.check().text());
        assertEquals("", access.state().reason(), "a choice needs no reason");

        need.set(SourceNeed.NOTHING);
        assertTrue(access.check().works());
    }

    /** Marketaux words it itself, in two ways: before a request, and when the provider says so. */
    @Test void aSpentDayIsNoFault(@TempDir Path folder) {
        DailyBudget budget = new DailyBudget(folder.resolve("budget.properties"), 1, Clock.systemUTC());
        ExternalNewsPort marketaux = Watched.news(sources, SourceCatalog.MARKETAUX.id(), Watched.NEWS, new MarketauxNews(
                request -> new ContextHttp.Response(402, "{}"), () -> Optional.of("DEMO-SCHLUESSEL"), budget));
        sources.add(SourceCatalog.MARKETAUX, null, () -> marketaux.marketNews(Instant.now()));
        SourceAccess access = access(SourceCatalog.MARKETAUX, Entry.key(key -> { }));

        assertEquals("Tageslimit erreicht", access.check().text(), access.state().reason());
        assertEquals("Tageslimit erreicht", access.check().text(), access.state().reason());
        assertTrue(access.state().reason().contains("1 Abfragen"), access.state().reason());
    }

    @Test void theContactIsMissingAlthoughTheProviderAnswers() {
        AtomicReference<String> contact = new AtomicReference<>("");
        SourceAccess access = access(SourceCatalog.SEC, Entry.text("Name", contact::get, contact::set));
        sources.add(SourceCatalog.SEC, null, null);
        sources.answered(access.id(), Watched.FIGURES, 40, Duration.ZERO);
        assertEquals("fehlt", access.state().text());

        access.enter("  Erika Beispiel, erika@example.org ", () -> { });
        assertEquals("Erika Beispiel, erika@example.org", contact.get());
        assertTrue(access.state().works());
    }

    @Test void whoeverLooksAtItIsToldOfEveryChange() {
        SourceAccess access = finnhub();
        List<String> seen = new ArrayList<>();
        sources.add(SourceCatalog.FINNHUB, null, () -> sources.answered(access.id(), Watched.NEWS, 5, Duration.ZERO));
        sources.add(SourceCatalog.MARKETAUX, null, null);
        var subscription = access.observe(() -> seen.add(access.state().text()));
        access.check();
        assertEquals("wird geprüft …", seen.getFirst());
        assertEquals("funktioniert", seen.getLast());

        seen.clear();
        sources.answered(SourceCatalog.MARKETAUX.id(), Watched.NEWS, 5, Duration.ZERO);
        assertEquals(List.of(), seen, "another provider");
        subscription.close();
        sources.failed(access.id(), Watched.NEWS, "weg", null, Duration.ZERO);
        assertEquals(List.of(), seen);
    }
}
