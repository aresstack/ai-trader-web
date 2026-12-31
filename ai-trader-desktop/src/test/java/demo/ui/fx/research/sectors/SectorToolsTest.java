package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree;
import com.aresstack.aitrader.application.research.sectors.SectorFunds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.ViewMemory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the advisors read about sectors without a window, and the state behind it. */
class SectorToolsTest {
    private final AtomicInteger asked = new AtomicInteger();
    private DemoMarkets demo;
    private SectorDesk desk;
    private ViewMemory memory;

    @BeforeEach void open() throws InterruptedException {
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        demo.full(DemoMarkets.US);
        memory = demo.services.find(ViewMemory.class).orElseThrow();
        desk = new SectorDesk(demo.desk(), DemoEtfs.sectorFunds(), demo.worker, (PanelKind kind) -> null, isin -> {
            asked.incrementAndGet();
            return demo.overview.findInstruments(isin).instruments().stream().filter(found -> isin.equals(found.isin())).findFirst();
        });
    }

    @AfterEach void close() {
        demo.close();
    }

    @Test void aWholeMarketNamesEverySectorTheStrongestFirst() {
        List<String> lines = SectorTools.answer(desk, memory, "demo us index", "").lines().toList();
        assertTrue(lines.getFirst().startsWith("Demo-US-Index, Schluss "), lines.getFirst());
        assertTrue(lines.get(1).startsWith("Ganzer Markt Demo-US-Index: 1 Tag "), lines.get(1));
        assertEquals(2 + 11, lines.size());
        assertTrue(lines.stream().skip(2).allMatch(line -> line.contains(" Aktien am letzten Tag gestiegen")), lines.toString());
    }

    @Test void aSectorComesWithItsIndustriesItsFundAndItsShares() {
        String text = SectorTools.answer(desk, memory, "Demo-US-Index", "Technologie");
        assertTrue(text.contains("\nTeilbranchen:\n"), text);
        assertTrue(text.contains("\nHalbleiter: 1 Tag "), text);
        assertTrue(text.contains("ETF auf die Branche Technologie (USA): Demo US Technologie"), text);
        assertTrue(text.contains("Aktien, die stärkste des letzten Monats zuerst:"), text);
        assertTrue(SectorTools.answer(desk, memory, "Demo-US-Index", "halbleiter").contains("Gehört zu Technologie: "));
    }

    @Test void aShareFindsItsMarketAndStandsBesideEverythingItIsPartOf() {
        SectorTree tree = desk.await(DemoMarkets.US, Duration.ofSeconds(20)).orElseThrow();
        var share = tree.facts().stocks().stream().filter(stock -> stock.sector().isPresent() && !stock.symbol().isBlank() && !stock.industry().isBlank()).findFirst().orElseThrow();
        List<String> lines = SectorTools.answer(desk, memory, "", share.isin()).lines().toList();
        assertTrue(lines.get(1).startsWith(share.name() + " (" + share.symbol() + "): "), lines.toString());
        assertTrue(lines.get(2).startsWith(share.industry() + ": "), lines.toString());
        assertTrue(lines.get(3).startsWith(share.sector().orElseThrow().label() + ": "), lines.toString());
        assertTrue(lines.get(4).startsWith("Ganzer Markt "), lines.toString());
    }

    @Test void questionsAboutSectorsOpenTheTool() {
        for (String question : List.of("Welche Branche läuft gerade am besten?", "Fällt SAP allein oder mit dem ganzen Markt?", "Wie stehen die Sektoren im DAX?")) {
            assertTrue(SectorTools.TOPIC.meant(question) > 0, question);
        }
        assertEquals("sector", SectorTools.TOPIC.id());
        assertEquals(0, SectorTools.TOPIC.meant("Zeig mir den Chart von SAP"));
    }

    @Test void whatDoesNotExistIsSaidWithWhatDoes() {
        String market = SectorTools.answer(desk, memory, "Mondbörse", "");
        assertTrue(market.startsWith("Den Markt „Mondbörse“ gibt es hier nicht. Es gibt: ") && market.contains("Demo-US-Index"), market);
        String sector = SectorTools.answer(desk, memory, "Demo-US-Index", "Raumfahrtbergbau");
        assertTrue(sector.contains("ist in Demo-US-Index keine Branche und keine Aktie") && sector.contains("Technologie"), sector);
    }

    @Test void aStateIsTakenApartOnceForEverybody() throws Exception {
        SectorTree tree = desk.await(DemoMarkets.US, Duration.ofSeconds(20)).orElseThrow();
        assertSame(tree, desk.tree(tree.facts()).get(60, TimeUnit.SECONDS));
    }

    @Test void theFundFollowsTheMarketAndIsAskedForOnce() throws Exception {
        SectorTree tree = desk.await(DemoMarkets.US, Duration.ofSeconds(20)).orElseThrow();
        SectorFunds.Fund fund = desk.fund(tree.find(Sector.TECHNOLOGY.name()).orElseThrow()).orElseThrow();
        assertEquals(SectorFunds.Region.USA, fund.region());
        assertEquals(Sector.TECHNOLOGY, fund.sector());
        assertEquals(Optional.empty(), desk.fund(tree.market()), "the whole market is no sector");
        Instrument first = desk.instrument(fund).get(60, TimeUnit.SECONDS).orElseThrow();
        assertSame(first, desk.instrument(fund).get(60, TimeUnit.SECONDS).orElseThrow());
        assertEquals(1, asked.get());
    }
}
