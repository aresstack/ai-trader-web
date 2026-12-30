package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static com.aresstack.aitrader.application.product.ProductWorld.*;
import static org.junit.jupiter.api.Assertions.*;

/** What somebody who reads the log of a run with real products can tell from it. */
class ProductLogTest {
    private final ProductWorld world = new ProductWorld();
    private final List<String> lines = new CopyOnWriteArrayList<>();
    private final Logger log = Logger.getLogger(ProductLog.class.getName());
    private final Handler ear = new Handler() {
        @Override public void publish(LogRecord line) {
            lines.add(line.getMessage().replaceAll("nach \\d+,\\d s", "nach x s"));
        }

        @Override public void flush() {
        }

        @Override public void close() {
        }
    };

    @BeforeEach void listen() {
        log.addHandler(ear);
    }

    @AfterEach void leave() {
        log.removeHandler(ear);
    }

    private static final class Kept implements ProductDirectory.Store {
        @Override public List<ProductLink> load() {
            return List.of();
        }

        @Override public void save(List<ProductLink> links) {
        }
    }

    @Test void aLookupSaysWhatWasFoundHowLongItTookAndWhatIsMissing() {
        Instrument turbo = product("DEMO-T", "Demo Turbo", "DEMOT1");
        Instrument several = product("DEMO-M", "Demo Korb", "DEMOM1");
        Instrument fund = new Instrument("DEMO-F", "Demo Fonds", "", "EUR", "", "DEMOF1", null, List.of(), "", "");
        Instrument index = new Instrument("DEMO-X", "Demo-Index", "", "", "", "DEMOX1", null, List.of(), "", "Index");
        Map<String, ProductLink> answers = Map.of(
                "DEMO-W", world.links.get("DEMO-W"),
                "DEMO-T", ProductLink.searching(turbo).withTerms(terms(turbo, ProductType.TURBO_LONG, "80", "82.5", null), Optional.empty(), NOW).to(index, Optional.empty()),
                "DEMO-M", ProductLink.searching(several).between(List.of(SHARE, index)),
                "DEMO-F", ProductLink.itself(fund));
        ProductDirectory links = new ProductDirectory(asked -> Optional.ofNullable(answers.get(asked.instrument().id())).orElseThrow(() -> new IllegalStateException("no page")),
                new Kept(), Runnable::run, Clock.fixed(NOW, ZoneOffset.UTC), () -> true);
        for (Instrument one : List.of(WARRANT, turbo, several, fund, product("DEMO-N", "", "DEMON1"))) links.find(one);
        assertEquals(List.of(
                "Demo Call (DEMOW1): Basiswert Demo Corp (DEMOA1), Call, Basispreis 110 USD, bis 19.06.2026, Kurs von NAS, es fehlt: ISIN (nach x s)",
                "Demo Turbo (DEMOT1): Basiswert Demo-Index (DEMOX1), Turbo Long, Basispreis 80 USD, Schwelle 82.5 USD, ohne Ende, es fehlt: Börsenplatz (nach x s)",
                "Demo Korb (DEMOM1): Basiswert nicht eindeutig, möglich sind Demo Corp (DEMOA1), Demo-Index (DEMOX1) (nach x s), nächster Versuch in 2 min",
                "Demo Fonds (DEMOF1): kein Schein (nach x s)",
                "DEMON1: Basiswert nicht gefunden (nach x s), abgebrochen: java.lang.IllegalStateException: no page, nächster Versuch in 2 min"), lines);
    }

    @Test void howAProductStandsIsSaidOnceAndNotWithEveryPrice() throws InterruptedException {
        world.tradedNow();
        world.curves.put("DEMOW1", straight(world.links.get("DEMO-W").terms().orElseThrow()));
        world.holds("DEMO-W", "347", "1.10");
        BlockingQueue<ProductSituation> heard = new LinkedBlockingQueue<>();
        var following = world.situations().follow(WARRANT, heard::add);
        assertEquals("", next(heard).gap());
        bid("1.30");
        assertEquals("", next(heard).gap());
        bid(null);
        assertEquals("Für das Papier gibt es gerade keinen Kurs.", next(heard).gap());
        bid("1.31");
        assertEquals("", next(heard).gap());
        // The line of an answer is written before the next answer is worked out.
        bid("1.32");
        assertEquals("", next(heard).gap());
        following.close();
        assertEquals(List.of("Demo Call (DEMOW1): Lage berechnet (nach x s)", "Demo Call (DEMOW1): Für das Papier gibt es gerade keinen Kurs."), lines,
                "neither every price nor what the user holds");
    }

    private void bid(String price) {
        world.streams.get("STU").accept(quote(WARRANT_VENUE, price, price, null, DataQuality.LIVE, NOW));
    }

    private static ProductSituation next(BlockingQueue<ProductSituation> heard) throws InterruptedException {
        ProductSituation situation = heard.poll(5, TimeUnit.SECONDS);
        assertNotNull(situation);
        return situation;
    }

    @Test void whichVenueStepsInForAShareWhoseOwnVenueSleeps() {
        world.tradedNow();
        world.quotes.put("NAS", quote(HOME, null, null, "100", DataQuality.LIVE, NOW.minus(Duration.ofHours(11))));
        world.quotes.put("GAT", quote(GERMANY, "95.9", "96.1", "96", DataQuality.LIVE, NOW.minusSeconds(5)));
        assertEquals(105.6, world.situations().now(WARRANT).prices().underlying().doubleValue(), 0.01);
        assertEquals(List.of("Demo Corp (DEMOA1): Kurs von " + GERMANY + ", am eigenen Börsenplatz gibt es keinen aktuellen (nach x s)"), lines);
        world.quotes.clear();
        world.quotes.put("STU", quote(WARRANT_VENUE, "1.20", "1.22", null, DataQuality.LIVE, NOW));
        world.situations().now(WARRANT);
        assertEquals("Demo Corp (DEMOA1): nirgends ein aktueller Kurs (nach x s)", lines.getLast());
    }

    @Test void whatTheSearchForASuccessorCameTo() {
        world.tradedNow();
        CostPlanning nobodyPays = (CostPlanning) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {CostPlanning.class}, (proxy, method, arguments) -> {
            throw new AssertionError(method.getName());
        });
        new ProductSuccessors(Optional::empty, world.situations(), world.analysis, nobodyPays, world.environment(Clock.fixed(NOW, ZoneOffset.UTC)))
                .find(world.situations().now(WARRANT), answer -> { });
        assertEquals(List.of("Demo Call (DEMOW1): kein Nachfolger, Die Suche nach Produkten ist hier nicht verfügbar. (nach x s)"), lines);
    }
}
