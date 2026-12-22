package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.research.sectors.IndexSectorSource;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stored company data as capitalisation and industry, and its slow completion; all data invented. */
class MasterDataTopUpTest {
    private static final Instant NOW = Instant.parse("2026-12-22T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final Map<String, SecurityFundamentals> stored = new HashMap<>();
    private final List<String> collected = Collections.synchronizedList(new ArrayList<>());
    private boolean reachable = true;
    private volatile Duration maxAge = Duration.ofDays(1);
    private final SecurityInformation information = new SecurityInformation(new SecurityInfoPort() {
        @Override public SecurityFundamentals collectFundamentals(String isin) {
            collected.add(isin);
            if (!reachable) {
                return new SecurityFundamentals(isin, "", "", NOW, "Test", "", DataAvailability.ERROR, false, CompanyProfile.empty(),
                        List.of(), List.of(), "nicht erreichbar");
            }
            return snapshot(isin, NOW, "12,5", "Mrd. EUR", "Testmaschinenbau");
        }

        @Override public AnalystOpinions collectAnalysts(String isin) {
            throw new UnsupportedOperationException();
        }
    }, new SecurityInfoStore() {
        @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) {
            return Optional.ofNullable(stored.get(isin));
        }

        @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) {
            return latestFundamentals(isin).stream().toList();
        }

        @Override public void appendFundamentals(SecurityFundamentals snapshot) {
            stored.put(snapshot.isin(), snapshot);
        }

        @Override public Optional<AnalystOpinions> latestAnalysts(String isin) {
            return Optional.empty();
        }

        @Override public List<AnalystOpinions> analystHistory(String isin) {
            return List.of();
        }

        @Override public void appendAnalysts(AnalystOpinions snapshot) {
        }
    }, () -> maxAge);

    private static SecurityFundamentals snapshot(String isin, Instant at, String cap, String unit, String branch) {
        List<FundamentalFigure> figures = cap == null ? List.of() : List.of(new FundamentalFigure(StoredMasterData.CAP_LABEL, "",
                new BigDecimal(cap.replace(',', '.')), unit, FundamentalFigure.Kind.CURRENT, cap + " " + unit));
        return new SecurityFundamentals(isin, "", "DEMO " + isin, at, "Test", "", DataAvailability.AVAILABLE, false,
                new CompanyProfile("DEMO " + isin, "", "", branch, "", Map.of()), figures, List.of(), null);
    }

    @Test void capitalisationIsReadInFullUnitsWithItsCurrency() {
        IndexSectorSource.Profile profile = StoredMasterData.profile(snapshot("XX0000000011", NOW, "12,5", "Mrd. EUR", "Testmaschinenbau")).orElseThrow();
        assertEquals(0, new BigDecimal("12500000000").compareTo(profile.marketCap()));
        assertEquals("EUR", profile.currency());
        assertEquals("Testmaschinenbau", profile.industry());
        IndexSectorSource.Profile bare = StoredMasterData.profile(snapshot("XX0000000012", NOW, null, null, "Testbanken")).orElseThrow();
        assertNull(bare.marketCap(), "no capitalisation is not zero");
        assertTrue(StoredMasterData.profile(snapshot("XX0000000013", NOW, null, null, "")).isEmpty());
    }

    @Test void aNewSnapshotReplacesTheRememberedProfile() {
        StoredMasterData data = new StoredMasterData(information);
        assertTrue(data.of("XX0000000011").isEmpty());
        information.refreshFundamentals("XX0000000011");
        assertEquals("Testmaschinenbau", data.of("XX0000000011").orElseThrow().industry());
    }

    @Test void onlyCompaniesWithoutARecentSnapshotAreCollectedOnce() throws Exception {
        stored.put("XX0000000011", snapshot("XX0000000011", NOW.minus(Duration.ofDays(2)), "1", "Mrd. EUR", "Alt"));
        stored.put("XX0000000012", snapshot("XX0000000012", NOW.minus(Duration.ofDays(40)), "1", "Mrd. EUR", "Alt"));
        AtomicInteger reports = new AtomicInteger();
        MasterDataTopUp topUp = new MasterDataTopUp(information, CLOCK, 1, reports::incrementAndGet);
        topUp.want(List.of("XX0000000011", "XX0000000012", "XX0000000013"));
        await(() -> collected.size() == 2 && reports.get() == 1);
        assertEquals(List.of("XX0000000012", "XX0000000013"), List.copyOf(collected), "the two days old one is left alone");
        topUp.want(List.of("XX0000000012", "XX0000000013"));
        Thread.sleep(50);
        assertEquals(2, collected.size(), "nothing is collected twice in a session");
        assertFalse(topUp.stopped());
    }

    @Test void itGivesUpAfterARowOfFailures() throws Exception {
        reachable = false;
        MasterDataTopUp topUp = new MasterDataTopUp(information, CLOCK, 1, () -> { });
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) many.add("XX00000001" + String.format("%02d", i));
        topUp.want(many);
        await(topUp::stopped);
        assertEquals(MasterDataTopUp.GIVE_UP_AFTER, collected.size());
        assertEquals(0, topUp.waiting());
        topUp.want(many);
        Thread.sleep(50);
        assertEquals(MasterDataTopUp.GIVE_UP_AFTER, collected.size());
    }

    @Test void failuresCountEvenWhenAnOldSnapshotIsKept() throws Exception {
        reachable = false;
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String isin = "XX00000002" + String.format("%02d", i);
            many.add(isin);
            stored.put(isin, snapshot(isin, NOW.minus(Duration.ofDays(60)), "1", "Mrd. EUR", "Alt"));
        }
        MasterDataTopUp topUp = new MasterDataTopUp(information, CLOCK, 1, () -> { });
        topUp.want(many);
        await(topUp::stopped);
        assertEquals(MasterDataTopUp.GIVE_UP_AFTER, collected.size());
    }

    @Test void withManualOnlyCompanyDataNothingIsCollected() throws Exception {
        maxAge = null;
        MasterDataTopUp topUp = new MasterDataTopUp(information, CLOCK, 1, () -> { });
        topUp.want(List.of("XX0000000011", "XX0000000012"));
        Thread.sleep(50);
        assertTrue(collected.isEmpty());
        assertEquals(0, topUp.waiting());
    }

    @Test void switchingToManualOnlyStopsWhatIsAlreadyQueued() throws Exception {
        MasterDataTopUp topUp = new MasterDataTopUp(information, CLOCK, 150, () -> { });
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) many.add("XX00000003" + String.format("%02d", i));
        topUp.want(many);
        await(() -> collected.size() == 1);
        maxAge = null;
        await(() -> topUp.waiting() == 0);
        Thread.sleep(200);
        assertTrue(collected.size() <= 2, "at most the one that was already running: " + collected.size());
        assertFalse(topUp.stopped(), "it resumes when the setting allows it again");
    }

    private static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("Timeout");
            Thread.sleep(10);
        }
    }
}
