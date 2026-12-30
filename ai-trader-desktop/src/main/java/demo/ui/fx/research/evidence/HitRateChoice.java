package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.application.trader.TraderProfiles;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import demo.ui.fx.research.screener.ViewMemory;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the user wants to see in the window "Trefferquoten". The window keeps it over a restart; the first time it opens the
 * market and the holding time come from "Mein Handel".
 *
 * @param share     whether only the signals of the share that is looked at are wanted; the situation is then the one it is in
 * @param situation where and when the signals were given
 * @param days      for how many trading days one would have held the share
 * @param families  the wanted kinds of signal; none means all
 * @param recent    how many trading days back a signal still counts as shown now
 */
record HitRateChoice(boolean share, Situation situation, int days, Set<EvidenceFamily> families, int recent) {
    /** What can be chosen for {@link #recent}. */
    static final List<Integer> RECENT = List.of(1, 3, 5, 10);
    private static final int USUAL_RECENT = 3;
    private static final String PLACE = "hit-rates-place", TREND = "hit-rates-trend", PHASE = "hit-rates-phase", DAYS = "hit-rates-days", KINDS = "hit-rates-kinds",
            SHOWN = "hit-rates-recent", SHARE = "share", ALL = "all";
    private static final Map<TraderProfile.Market, Situation.Market> MARKETS = Map.of(TraderProfile.Market.USA, Situation.Market.US,
            TraderProfile.Market.GERMANY, Situation.Market.GERMANY, TraderProfile.Market.EUROPE, Situation.Market.EURO);

    HitRateChoice {
        families = families.isEmpty() ? Set.of() : Set.copyOf(families);
    }

    /** @param profiles what the user trades; may be null */
    static HitRateChoice read(ViewMemory.Window memory, TraderProfiles profiles) {
        TraderProfile trader = profiles != null && profiles.chosen() ? profiles.current() : null;
        String place = memory.get(PLACE).orElse(null);
        Situation.Market market = place == null ? home(trader) : one(Situation.Market.class, place).orElse(Situation.Market.ANY);
        Situation situation = new Situation(market, memory.get(TREND).flatMap(name -> one(Situation.Trend.class, name)).orElse(null),
                memory.get(PHASE).flatMap(name -> one(Situation.Phase.class, name)).orElse(null));
        Set<EvidenceFamily> families = memory.get(KINDS).stream().flatMap(names -> Arrays.stream(names.split(";")))
                .flatMap(name -> one(EvidenceFamily.class, name).stream()).collect(Collectors.toSet());
        return new HitRateChoice(SHARE.equals(place), situation, number(memory.get(DAYS), EvidenceReport.HOLDING_DAYS).orElseGet(() -> held(trader)), families,
                number(memory.get(SHOWN), RECENT).orElse(USUAL_RECENT));
    }

    void keep(ViewMemory.Window memory) {
        memory.put(PLACE, share ? SHARE : situation.market().name());
        memory.put(TREND, situation.trend().name());
        memory.put(PHASE, situation.phase().name());
        memory.put(DAYS, String.valueOf(days));
        memory.put(KINDS, families.isEmpty() ? ALL : families.stream().sorted().map(Enum::name).collect(Collectors.joining(";")));
        memory.put(SHOWN, String.valueOf(recent));
    }

    HitRateChoice of(Situation.Market market) {
        return new HitRateChoice(false, new Situation(market, situation.trend(), situation.phase()), days, families, recent);
    }

    HitRateChoice of(Situation.Trend trend) {
        return new HitRateChoice(false, new Situation(situation.market(), trend, situation.phase()), days, families, recent);
    }

    HitRateChoice of(Situation.Phase phase) {
        return new HitRateChoice(false, new Situation(situation.market(), situation.trend(), phase), days, families, recent);
    }

    HitRateChoice ofShare() {
        return new HitRateChoice(true, situation, days, families, recent);
    }

    HitRateChoice of(Situation situation) {
        return new HitRateChoice(false, situation, days, families, recent);
    }

    HitRateChoice held(int days) {
        return new HitRateChoice(share, situation, days, families, recent);
    }

    HitRateChoice of(Collection<EvidenceFamily> families) {
        return new HitRateChoice(share, situation, days, families.isEmpty() ? Set.of() : EnumSet.copyOf(families), recent);
    }

    HitRateChoice within(int recent) {
        return new HitRateChoice(share, situation, days, families, recent);
    }

    /** The one market the user trades in; all of them for somebody who trades in several or has not said. */
    private static Situation.Market home(TraderProfile trader) {
        return trader == null || trader.markets().size() != 1 ? Situation.Market.ANY : MARKETS.getOrDefault(trader.markets().iterator().next(), Situation.Market.ANY);
    }

    /** The measured number of days that is closest to how long the user usually holds a share. */
    private static int held(TraderProfile trader) {
        if (trader == null) return EvidenceReport.HEADLINE_DAYS;
        int usual = trader.horizon().tradingDays();
        return EvidenceReport.HOLDING_DAYS.stream().min((one, other) -> Integer.compare(Math.abs(one - usual), Math.abs(other - usual))).orElse(EvidenceReport.HEADLINE_DAYS);
    }

    private static Optional<Integer> number(Optional<String> kept, List<Integer> known) {
        return kept.flatMap(text -> known.stream().filter(one -> String.valueOf(one).equals(text)).findFirst());
    }

    private static <E extends Enum<E>> Optional<E> one(Class<E> type, String name) {
        return Arrays.stream(type.getEnumConstants()).filter(one -> one.name().equals(name)).findFirst();
    }
}
