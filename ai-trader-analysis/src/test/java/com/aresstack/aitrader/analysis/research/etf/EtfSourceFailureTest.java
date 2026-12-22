package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.research.etf.EtfScreening.SourceStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** T14 for the ETF screener: a failing external source leaves the broker's universe and the other sources usable. */
class EtfSourceFailureTest {
    private final EtfNames names = new EtfNames();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final Instrument world = instrument("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)");

    @Test void aFailingExternalSourceLeavesTheBrokerResultUsable() {
        InstrumentSearchPort broker = query -> List.of(world);
        EtfSourcePort failing = source("Finviz", profile -> { throw new IllegalStateException("Seite nicht erreichbar"); });
        EtfScreener screener = new EtfScreener(List.of(failing, new BrokerEtfSource("comdirect", broker, names, clock)), broker, clock);

        EtfScreening screening = screener.run(EtfProfile.msciWorld());

        assertEquals(1, screening.rows(EtfMatch.Grade.DIRECT).size());
        EtfScreening.SourceReport finviz = screening.sources().get(0);
        assertEquals(SourceStatus.FAILED, finviz.status());
        assertEquals("Seite nicht erreichbar", finviz.note());
        assertEquals(SourceStatus.CURRENT, screening.sources().get(1).status());
        assertEquals(1, screening.sources().get(1).hits());
    }

    @Test void aSourceThatIsNotConnectedIsReportedAndSkipped() {
        InstrumentSearchPort broker = query -> List.of(world);
        EtfSourcePort offline = new EtfSourcePort() {
            @Override public String name() { return "Finviz"; }
            @Override public EtfScreening.Access access() { return EtfScreening.Access.LINK_ONLY; }
            @Override public boolean connected() { return false; }
            @Override public String note() { return "Abruf nicht angebunden"; }
            @Override public Result search(EtfProfile profile) { throw new AssertionError("must not be asked"); }
        };
        EtfScreening screening = new EtfScreener(List.of(offline, new BrokerEtfSource("comdirect", broker, names, clock)), broker, clock).run(EtfProfile.msciWorld());
        assertEquals(SourceStatus.NOT_CONNECTED, screening.sources().get(0).status());
        assertEquals(1, screening.rows().size());
    }

    @Test void theLastValidRowsStayWhenASourceFailsOrComesBackEmpty() {
        EtfProduct external = new EtfNames().read("US0000000001", "", "DWLD", "Demo MSCI World ETF", "Finviz");
        AtomicInteger calls = new AtomicInteger();
        EtfSourcePort flaky = source("Finviz", profile -> switch (calls.incrementAndGet()) {
            case 1 -> List.of(external);
            case 2 -> List.of();
            default -> throw new IllegalStateException("Zeitüberschreitung");
        });
        EtfScreener screener = new EtfScreener(List.of(flaky), null, clock);

        assertEquals(SourceStatus.CURRENT, screener.run(EtfProfile.msciWorld()).sources().get(0).status());
        EtfScreening empty = screener.run(EtfProfile.msciWorld());
        assertEquals(SourceStatus.LAST_VALID, empty.sources().get(0).status(), "a dynamically empty page keeps the last valid rows");
        assertEquals(1, empty.rows().size());
        EtfScreening failed = screener.run(EtfProfile.msciWorld());
        assertEquals(SourceStatus.LAST_VALID, failed.sources().get(0).status());
        assertTrue(failed.sources().get(0).note().contains("Zeitüberschreitung"));
        assertEquals(1, failed.rows().size());
        assertEquals(EtfScreening.Tradability.UNCHECKED, failed.rows().get(0).tradability(), "without the broker nothing is claimed about tradability");
    }

    @Test void aBrokerThatCannotBeAskedFailsOnItsOwn() {
        InstrumentSearchPort offline = query -> { throw new IllegalStateException("Nicht verbunden"); };
        EtfProduct external = new EtfNames().read("DEMO00000094", "", "", "Demo MSCI ACWI UCITS ETF USD (Acc)", "Tabelle");
        EtfScreener screener = new EtfScreener(List.of(new BrokerEtfSource("comdirect", offline, names, clock), source("Tabelle", profile -> List.of(external))), offline, clock);

        EtfScreening screening = screener.run(EtfProfile.msciWorld());

        assertEquals(SourceStatus.FAILED, screening.sources().get(0).status());
        assertEquals(1, screening.rows().size());
        assertEquals(EtfScreening.Tradability.UNCHECKED, screening.rows().get(0).tradability());
    }
}
