package demo.ui.fx.research.etf;

import com.aresstack.aitrader.application.research.screener.InMemoryScreenerStore;
import com.aresstack.aitrader.domain.research.etf.EtfFilter;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.trading.Money;
import demo.ui.fx.research.screener.JsonScreenerStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import static demo.ui.fx.research.etf.EtfFixtures.NOW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ETF profiles in the stock screener's profile management: nothing of a profile is lost on the way. */
class EtfProfileShelfTest {
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static EtfProfile demanding() {
        return new EtfProfile("world-ex-usa-eur", "World ex USA, EUR-gesichert", "MSCI_WORLD", List.of("ex USA"),
                List.of("MSCI World ex USA", "World ex USA"), "geo=global", EtfFilter.any().withUcits(EtfProduct.Ucits.YES)
                .withDistribution(EtfProduct.Distribution.ACCUMULATING).withHedging(EtfProduct.Hedging.HEDGED, "EUR")
                .withReplication(EtfProduct.Replication.PHYSICAL).withMaxOngoingCharges(new BigDecimal("0.25"))
                .withMinFundVolume(Money.of("500000000", "USD")).withMinAverageVolume(new BigDecimal("10000")));
    }

    @Test void everyDemandOfAProfileSurvivesTheSharedProfileFormat() {
        EtfProfile profile = demanding();

        ScreenerProfile stored = EtfProfileShelf.encode(profile);

        assertEquals("etf", stored.provider());
        assertEquals(profile, EtfProfileShelf.decode(stored));
        assertEquals(EtfProfile.msciWorld(), EtfProfileShelf.decode(EtfProfileShelf.encode(EtfProfile.msciWorld())));
    }

    @Test void profilesAreKeptByTheScreenersProfileManagementAndSurviveARestart(@TempDir Path folder) throws Exception {
        EtfProfileShelf shelf = new EtfProfileShelf(new JsonScreenerStore(folder), List::of, "https://example.invalid/etf", CLOCK);
        assertEquals(List.of(EtfProfile.msciWorld()), shelf.profiles(), "a fresh installation starts with the first profile");

        shelf.save(demanding());
        shelf.save(demanding().withFilter(demanding().filter().withMaxOngoingCharges(new BigDecimal("0.20"))));

        assertTrue(Files.readString(folder.resolve("profiles.json")).contains("\"provider\" : \"etf\""));
        EtfProfileShelf restarted = new EtfProfileShelf(new JsonScreenerStore(folder), List::of, "https://example.invalid/etf", CLOCK);
        assertEquals(List.of("MSCI World", "World ex USA, EUR-gesichert"), restarted.profiles().stream().map(EtfProfile::name).toList());
        assertEquals(new BigDecimal("0.20"), restarted.profiles().get(1).filter().maxOngoingCharges(), "saving again replaces the profile");
        assertEquals(List.of("Index MSCI_WORLD", "Zusatz ex USA"), restarted.screeners().port()
                .describe(restarted.screeners().profiles().get(1)).filters().subList(0, 2));

        restarted.delete("world-ex-usa-eur");
        restarted.delete("msci-world");
        assertEquals(List.of(EtfProfile.msciWorld()), restarted.profiles(), "the window never stands without a profile");
    }

    @Test void profilesOfTheFormerOwnStoreAreTakenOverOnceAndForeignProfilesAreNotOffered() {
        InMemoryScreenerStore store = new InMemoryScreenerStore();
        EtfProfileShelf shelf = new EtfProfileShelf(store, () -> List.of(EtfProfile.msciWorld(), demanding()), "", CLOCK);
        assertEquals(2, shelf.profiles().size());
        assertEquals(2, store.profiles().orElseThrow().size(), "taken over into the shared store");

        shelf.screeners().save(new ScreenerProfile("stocks", "Aktien-Screener", "finviz", List.of("cap_large"), "", ""));
        assertEquals(2, shelf.profiles().size(), "a stock screener profile is no ETF profile");
    }
}
