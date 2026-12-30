package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.screener.ViewMemory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What the window "Trefferquoten" begins with, and what it keeps. */
class HitRateChoiceTest {
    private final ViewMemory memory = new ViewMemory(null, Runnable::run);

    private static TraderProfiles trader(TraderProfile kept) {
        return new TraderProfiles(new TraderProfiles.Store() {
            @Override public Optional<TraderProfile> load() {
                return Optional.ofNullable(kept);
            }

            @Override public void save(TraderProfile profile) {
            }
        }, Runnable::run);
    }

    @Test void theFirstTimeItBeginsWithHowTheUserTrades() {
        TraderProfile german = TraderProfile.standard().withMarkets(List.of(TraderProfile.Market.GERMANY)).withHorizon(TraderProfile.Horizon.MONTHS);
        HitRateChoice choice = HitRateChoice.read(memory.window("one"), trader(german));
        assertEquals(new Situation(Situation.Market.GERMANY, null, null), choice.situation());
        assertEquals(60, choice.days(), "closest to several months");
        assertEquals(3, choice.recent());

        HitRateChoice several = HitRateChoice.read(memory.window("one"), trader(german.withMarkets(List.of(TraderProfile.Market.USA, TraderProfile.Market.GERMANY))));
        assertEquals(Situation.ANY, several.situation());
        // The profile everybody starts with says nothing about this user.
        HitRateChoice unknown = HitRateChoice.read(memory.window("one"), trader(null));
        assertEquals(new HitRateChoice(false, Situation.ANY, 10, Set.of(), 3), unknown);
    }

    @Test void everyChoiceIsThereAgainAfterARestart() {
        HitRateChoice chosen = HitRateChoice.read(memory.window("one"), null).of(Situation.Market.US).of(Situation.Trend.DOWN).of(Situation.Phase.FALLING).held(20)
                .of(List.of(EvidenceFamily.STRATEGY, EvidenceFamily.PULLBACK)).within(5);
        chosen.keep(memory.window("one"));
        assertEquals(chosen, HitRateChoice.read(memory.window("one"), null));
        // Every kind again is a choice as well, and not the absence of one.
        chosen.of(Set.of()).keep(memory.window("one"));
        assertEquals(chosen.of(Set.of()), HitRateChoice.read(memory.window("one"), null));
    }

    @Test void theShareIsKeptAsAWishAndNotAsAName() {
        HitRateChoice share = HitRateChoice.read(memory.window("one"), null).of(Situation.Trend.UP).ofShare();
        share.keep(memory.window("one"));
        assertTrue(HitRateChoice.read(memory.window("one"), null).share());
        assertFalse(share.of(Situation.Market.US).share(), "a market instead of the share");
        assertTrue(share.held(60).share(), "how long one holds it does not change what is listed");
    }

    @Test void whatIsNoChoiceAnyMoreIsLeftOut() {
        ViewMemory.Window window = memory.window("one");
        window.put("hit-rates-place", "MOON");
        window.put("hit-rates-days", "7");
        window.put("hit-rates-kinds", "ORACLE;STRATEGY");
        window.put("hit-rates-recent", "many");
        assertEquals(new HitRateChoice(false, Situation.ANY, 10, Set.of(EvidenceFamily.STRATEGY), 3), HitRateChoice.read(window, null));
    }
}
