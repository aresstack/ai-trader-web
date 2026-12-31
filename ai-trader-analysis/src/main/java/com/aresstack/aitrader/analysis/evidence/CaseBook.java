package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.EvidenceStore;
import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;
import com.aresstack.aitrader.domain.evidence.PastCase;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.TypicalWarrant;

import java.lang.ref.SoftReference;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The single cases behind the figures of one measurement: when which share gave a signal, and what became of it.
 *
 * <p>For a question about all shares every one of them is read from the store. For ten years of seven hundred shares that takes some
 * three seconds, so they are held for the next question, which takes a tenth of one: about seventy megabytes, until somebody
 * else needs the memory.
 */
final class CaseBook {
    /** So many cases of all shares together are told, the newest ones; hardly anybody looks through more. */
    static final int MOST = 300;
    /** Trading days before a signal that show what led to it. */
    private static final int BEFORE = 20;

    /** One day a share gave the signal. */
    private record Given(ShareSignals share, int index) {
        int day() {
            return share.days()[index];
        }
    }

    /** Counts how purchases ended. */
    private static final class Count {
        int all, higher, lower;

        void add(double move) {
            all++;
            if (move > 0) higher++;
            else if (move < 0) lower++;
        }
    }

    private final EvidenceStore store;
    private final String rules;
    private SoftReference<List<ShareSignals>> shares = new SoftReference<>(null);
    private MarketPhases phases;

    /** @param rules those the shares were worked through by */
    CaseBook(EvidenceStore store, String rules) {
        this.store = store;
        this.rules = rules;
    }

    private synchronized List<ShareSignals> shares() {
        List<ShareSignals> known = shares.get();
        if (known != null) return known;
        List<ShareSignals> read = new ArrayList<>();
        store.read(rules, share -> {
            if (share.size() > 0) read.add(share);
        });
        if (phases == null) phases = new MarketPhases(read);
        shares = new SoftReference<>(read);
        return read;
    }

    /** How the markets were doing, for a situation that depends on it; else null. */
    private synchronized MarketPhases phases(Situation wanted) {
        if (wanted.phase() == Situation.Phase.ANY) return null;
        if (phases == null) shares();
        return phases;
    }

    private static boolean fits(ShareSignals share, int index, Situation wanted, MarketPhases phases) {
        if (wanted.trend() != Situation.Trend.ANY && share.trend()[index] != wanted.trend().ordinal()) return false;
        return phases == null || phases.on(Situation.Market.of(share.market()).ordinal(), share.days()[index]) == wanted.phase().ordinal();
    }

    /** The newest cases of all shares, of those that have lasted long enough. */
    PastCases all(String subject, Situation wanted, int days) {
        MarketPhases phases = phases(wanted);
        List<Given> found = new ArrayList<>();
        Count count = new Count();
        for (ShareSignals share : shares()) {
            if (wanted.market() != Situation.Market.ANY && wanted.market() != Situation.Market.of(share.market())) continue;
            int[] indices = share.signals().get(subject);
            if (indices == null) continue;
            int own = 0;
            for (int k = indices.length - 1; k >= 0; k--) {
                if (indices[k] + days >= share.size() || !fits(share, indices[k], wanted, phases)) continue;
                count.add(Measurement.move(share, indices[k], days));
                if (own++ < MOST) found.add(new Given(share, indices[k]));
            }
        }
        found.sort(Comparator.comparingInt(Given::day).reversed().thenComparing(given -> given.share().name()));
        Map<ShareSignals, float[]> fluctuation = new IdentityHashMap<>();
        TypicalWarrant warrant = new TypicalWarrant(days);
        List<PastCase> newest = found.stream().limit(MOST).map(given -> of(given.share(), given.index(), days, warrant,
                fluctuation.computeIfAbsent(given.share(), share -> ExpectedFluctuation.of(share.close())))).toList();
        return new PastCases(days, count.all, count.higher, count.lower, Double.NaN, Double.NaN, newest);
    }

    /** Every case of a measured share; empty when it is not in the store. */
    Optional<PastCases> one(String key, String subject, Situation wanted, int days) {
        return store.share(rules, key).map(share -> of(share, subject, wanted, days));
    }

    /** Every case of a share, whether it belongs to the measured ones or not; its market does not matter. */
    PastCases of(ShareSignals share, String subject, Situation wanted, int days) {
        MarketPhases phases = phases(wanted);
        float[] fluctuation = ExpectedFluctuation.of(share.close());
        TypicalWarrant warrant = new TypicalWarrant(days);
        Count count = new Count();
        List<PastCase> cases = new ArrayList<>();
        int[] indices = share.signals().getOrDefault(subject, new int[0]);
        for (int k = indices.length - 1; k >= 0; k--) {
            if (!fits(share, indices[k], wanted, phases)) continue;
            cases.add(of(share, indices[k], days, warrant, fluctuation));
            if (indices[k] + days < share.size()) count.add(Measurement.move(share, indices[k], days));
        }
        Count usual = new Count();
        for (int i = 0; i + days < share.size(); i++) if (fits(share, i, wanted, phases)) usual.add(Measurement.move(share, i, days));
        return new PastCases(days, count.all, count.higher, count.lower, percent(usual.higher, usual.all), percent(usual.lower, usual.all), cases);
    }

    private static double percent(int part, int all) {
        return all == 0 ? Double.NaN : 100.0 * part / all;
    }

    private static PastCase of(ShareSignals share, int index, int days, TypicalWarrant warrant, float[] fluctuation) {
        int end = Math.min(share.size() - 1, index + days);
        int passed = end - index;
        Double move = passed == 0 ? null : Measurement.move(share, index, passed);
        Double instead = passed < days || Float.isNaN(fluctuation[index] + fluctuation[end]) ? null : warrant.result(move, fluctuation[index], fluctuation[end]);
        int first = Math.max(0, index - BEFORE);
        List<Double> closes = new ArrayList<>(end - first + 1);
        for (int i = first; i <= end; i++) closes.add((double) share.close()[i]);
        return new PastCase(share.isin(), share.name(), Situation.Market.of(share.market()), LocalDate.ofEpochDay(share.days()[index]), passed, move, instead,
                closes, index - first);
    }
}
