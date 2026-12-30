package com.aresstack.aitrader.application.trader;

import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trader.TraderProfile.Experience;
import com.aresstack.aitrader.domain.trader.TraderProfile.Horizon;
import com.aresstack.aitrader.domain.trader.TraderProfile.Market;
import com.aresstack.aitrader.domain.trader.TraderProfile.Product;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TraderProfilesTest {
    private static final class Kept implements TraderProfiles.Store {
        private TraderProfile profile;
        private int saved;
        private boolean broken;

        @Override public Optional<TraderProfile> load() {
            return Optional.ofNullable(profile);
        }

        @Override public void save(TraderProfile latest) {
            if (broken) throw new IllegalStateException("disk full");
            profile = latest;
            saved++;
        }
    }

    private final Kept kept = new Kept();

    @Test void startsWithTheDefaultsAndSaysSo() {
        TraderProfiles profiles = new TraderProfiles(kept, Runnable::run);
        assertEquals(TraderProfile.standard(), profiles.current());
        assertFalse(profiles.chosen());
        assertEquals(0, kept.saved, "reading alone keeps nothing");
    }

    @Test void aChangeAppliesAtOnceIsToldAndSurvivesTheNextStart() {
        TraderProfiles profiles = new TraderProfiles(kept, Runnable::run);
        List<TraderProfile> told = new ArrayList<>();
        var following = profiles.onChange(told::add);
        profiles.change(profile -> profile.withHorizon(Horizon.DAYS).withLossPerTrade(Money.eur("50")));
        assertEquals(Horizon.DAYS, profiles.current().horizon());
        assertEquals(List.of(profiles.current()), told);
        assertTrue(profiles.chosen());

        profiles.change(profile -> profile.withHorizon(Horizon.DAYS));
        assertEquals(1, told.size(), "a change that alters nothing is not told");
        following.close();
        profiles.change(profile -> profile.withRisingOnly(false));
        assertEquals(1, told.size(), "closed listeners hear nothing");

        TraderProfiles next = new TraderProfiles(kept, Runnable::run);
        assertTrue(next.chosen());
        assertEquals(profiles.current(), next.current());
    }

    @Test void confirmingTheDefaultsCountsAsChosen() {
        TraderProfiles profiles = new TraderProfiles(kept, Runnable::run);
        List<TraderProfile> told = new ArrayList<>();
        profiles.onChange(told::add);
        profiles.change(profile -> profile);
        assertTrue(profiles.chosen());
        assertEquals(1, kept.saved);
        assertTrue(told.isEmpty());
    }

    @Test void savingWaitsForNobodyAndAlwaysWritesTheLatest() {
        Queue<Runnable> later = new ArrayDeque<>();
        TraderProfiles profiles = new TraderProfiles(kept, later::add);
        profiles.change(profile -> profile.withLossPerTrade(Money.eur("10")));
        profiles.change(profile -> profile.withLossPerTrade(Money.eur("20")));
        assertEquals(0, kept.saved);
        later.remove().run();
        assertEquals("20", kept.profile.lossPerTrade().amount().toPlainString());
    }

    @Test void neitherAFullDiskNorABrokenListenerStopsTheOthers() {
        TraderProfiles profiles = new TraderProfiles(kept, Runnable::run);
        kept.broken = true;
        List<TraderProfile> told = new ArrayList<>();
        profiles.onChange(profile -> {
            throw new IllegalStateException("window closed");
        });
        profiles.onChange(told::add);
        profiles.change(profile -> profile.withExperience(Experience.EXPERT));
        assertEquals(1, told.size());
        assertEquals(Experience.EXPERT, profiles.current().experience());
    }

    @Test void nothingChosenOrNoRiskIsRefused() {
        TraderProfile profile = TraderProfile.standard();
        assertThrows(IllegalArgumentException.class, () -> profile.withMarkets(Set.of()));
        assertThrows(IllegalArgumentException.class, () -> profile.withProducts(Set.of()));
        assertThrows(IllegalArgumentException.class, () -> profile.withLossPerTrade(Money.eur("0")));
        assertThrows(IllegalArgumentException.class, () -> profile.withStakePerTrade(Money.of("100", "USD")));
        assertFalse(profile.withProducts(Set.of(Product.SHARE, Product.ETF)).derivatives());
        assertTrue(profile.withProducts(Set.of(Product.KNOCK_OUT)).derivatives());
    }

    @Test void thePreferredProductIsAlwaysOneTheUserBuys() {
        TraderProfile profile = TraderProfile.standard();
        assertEquals(Product.WARRANT, profile.preferred());
        assertEquals(Product.WARRANT, profile.withProducts(Set.of(Product.ETF, Product.WARRANT)).preferred());
        assertEquals(Product.SHARE, profile.withProducts(Set.of(Product.ETF, Product.SHARE)).preferred());
        TraderProfile added = profile.withProducts(Set.of(Product.SHARE)).withPreferred(Product.KNOCK_OUT);
        assertEquals(Product.KNOCK_OUT, added.preferred());
        assertEquals(Set.of(Product.SHARE, Product.KNOCK_OUT), added.products());
    }

    @Test void advisorsReadItAndSetOnlyWhatIsNamed() throws Exception {
        TraderProfiles profiles = new TraderProfiles(kept, Runnable::run);
        DeskToolbox toolbox = new DeskToolbox();
        TraderTools.register(toolbox, profiles);
        assertTrue(TraderTools.text(profiles).contains("noch nichts eingestellt"));

        toolbox.find("trader_profile_set").orElseThrow().handler().call(Map.of(
                "markets", "usa, germany", "loss_per_trade", 75.5, "products", "share, knock-out", "preferred", "Knock-out",
                "rising_only", false));
        assertEquals(Set.of(Market.USA, Market.GERMANY), profiles.current().markets());
        assertEquals("75.5", profiles.current().lossPerTrade().amount().toPlainString());
        assertEquals(Set.of(Product.SHARE, Product.KNOCK_OUT), profiles.current().products());
        assertFalse(profiles.current().risingOnly());
        assertEquals(Horizon.WEEKS, profiles.current().horizon(), "what is not named stays");
        assertEquals("""
                Märkte: USA, Deutschland
                Haltedauer: Einige Wochen (etwa 20 Handelstage)
                Höchster Verlust je Handel: 75,5 €
                Höchster Einsatz je Handel: 2000 €
                Produkte: Aktien, Knock-outs
                Bevorzugtes Produkt: Knock-outs
                Nur auf steigende Kurse: nein
                Erfahrung: Etwas Erfahrung""", TraderTools.text(profiles));

        var set = toolbox.find("trader_profile_set").orElseThrow().handler();
        assertThrows(IllegalArgumentException.class, () -> set.call(Map.of("horizon", "forever")));
        assertThrows(IllegalArgumentException.class, () -> set.call(Map.of("stake_per_trade", "viel")));
        assertEquals(Horizon.WEEKS, profiles.current().horizon(), "a wrong word changes nothing");
    }
}
