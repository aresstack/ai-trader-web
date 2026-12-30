package com.aresstack.aitrader.adapter.local.trader;

import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Experience;
import com.aresstack.aitrader.domain.trader.TraderProfile.Horizon;
import com.aresstack.aitrader.domain.trader.TraderProfile.Market;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JsonTraderProfileStoreTest {
    @TempDir Path folder;

    @Test void nothingKeptYet() {
        assertEquals(Optional.empty(), store().load());
    }

    @Test void whatIsSavedComesBackUnchanged() {
        TraderProfile profile = new TraderProfile(Set.of(Market.USA), Horizon.DAY, Money.eur("12.50"), Money.eur("750"),
                Set.of(Product.WARRANT, Product.SHARE), Product.SHARE, false, Experience.BEGINNER);
        store().save(profile);
        assertEquals(Optional.of(profile), store().load());
    }

    @Test void anUnknownOrMissingValueFallsBackAlone() throws Exception {
        Files.writeString(file(), """
                {"schema": 1, "data": {"markets": ["MARS", "USA"], "horizon": "DECADES", "lossPerTrade": "-5",
                 "stakePerTrade": "300", "products": ["BANANAS"], "experience": "EXPERT"}}""");
        TraderProfile profile = store().load().orElseThrow();
        TraderProfile standard = TraderProfile.standard();
        assertEquals(Set.of(Market.USA), profile.markets());
        assertEquals(standard.horizon(), profile.horizon());
        assertEquals(standard.lossPerTrade(), profile.lossPerTrade());
        assertEquals("300", profile.stakePerTrade().amount().toPlainString());
        assertEquals(standard.products(), profile.products());
        assertEquals(standard.preferred(), profile.preferred());
        assertTrue(profile.risingOnly());
        assertEquals(Experience.EXPERT, profile.experience());
    }

    @Test void aFileFromBeforeThePreferredProductStillReads() throws Exception {
        Files.writeString(file(), """
                {"schema": 1, "data": {"markets": ["USA"], "horizon": "WEEKS", "lossPerTrade": "50", "stakePerTrade": "300",
                 "products": ["SHARE", "ETF"], "risingOnly": true, "experience": "SOME"}}""");
        TraderProfile profile = store().load().orElseThrow();
        assertEquals(Set.of(Product.SHARE, Product.ETF), profile.products());
        assertEquals(Product.SHARE, profile.preferred(), "one of the products the user buys");
    }

    @Test void aDamagedFileCountsAsNothingKept() throws Exception {
        Files.writeString(file(), "{ not json");
        assertEquals(Optional.empty(), store().load());
    }

    private Path file() {
        return folder.resolve("profile.json");
    }

    private JsonTraderProfileStore store() {
        return new JsonTraderProfileStore(file());
    }
}
