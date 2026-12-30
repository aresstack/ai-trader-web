package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaRun;
import com.aresstack.aitrader.application.ideas.IdeaSource;
import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.MarketDays;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which branches money moves into: how the shares of a branch did in the last four weeks against all shares of the
 * same market, and whether that is a turn against the months before. A branch chooses no share, so this source only
 * speaks for or against ideas other sources found.
 */
final class SectorSource implements IdeaSource {
    static final String ID = "sector";
    private static final int MONTH = 21;
    private static final int QUARTER = 63;
    /** With fewer shares a single one would decide about its branch. */
    private static final int LEAST_MEMBERS = 4;
    private static final double CLEAR = 1.5;

    private record Move(IdeaSecurity security, double month, double before, LocalDate day) {
    }

    /** Median changes of a group in percent: the last four weeks, and the two months before them. */
    private record Course(double month, double before, int members) {
        static Course of(List<Move> moves) {
            return new Course(median(moves.stream().mapToDouble(Move::month).toArray()), median(moves.stream().mapToDouble(Move::before).toArray()), moves.size());
        }
    }

    @Override public String id() {
        return ID;
    }

    @Override public String name() {
        return "Branche";
    }

    @Override public String description() {
        return "Vergleicht, wie die Aktien einer Branche in den letzten vier Wochen gegenüber dem ganzen Markt gelaufen sind.";
    }

    @Override public Search begin(IdeaRun run) {
        return new Search() {
            private final List<Move> moves = new ArrayList<>();

            @Override public void look(IdeaStock stock) {
                int last = stock.size() - 1;
                if (last < QUARTER) return;
                double now = close(stock, last), month = close(stock, last - MONTH), quarter = close(stock, last - QUARTER);
                moves.add(new Move(stock.security(), (now / month - 1) * 100, (month / quarter - 1) * 100, stock.bars().get(last).session()));
            }

            @Override public List<Candidate> finish() {
                Map<String, List<Move>> markets = new HashMap<>(), sectors = new HashMap<>();
                for (Move move : moves) {
                    markets.computeIfAbsent(move.security().market(), key -> new ArrayList<>()).add(move);
                    if (!move.security().sector().isEmpty()) sectors.computeIfAbsent(key(move.security()), key -> new ArrayList<>()).add(move);
                }
                List<Candidate> all = new ArrayList<>();
                for (List<Move> members : sectors.values()) {
                    if (members.size() < LEAST_MEMBERS) continue;
                    Course sector = Course.of(members), market = Course.of(markets.get(members.getFirst().security().market()));
                    // A market that is one branch cannot be compared with itself.
                    if (market.members() < members.size() * 2) continue;
                    for (Move member : members) {
                        Candidate candidate = candidate(member, sector, market, run);
                        if (candidate != null) all.add(candidate);
                    }
                }
                return all;
            }
        };
    }

    private static String key(IdeaSecurity security) {
        return security.market() + "|" + security.sector();
    }

    private static double close(IdeaStock stock, int index) {
        return stock.bars().get(index).close().doubleValue();
    }

    private static Candidate candidate(Move member, Course sector, Course market, IdeaRun run) {
        double lead = sector.month() - market.month(), before = sector.before() - market.before();
        if (Math.abs(lead) < CLEAR) return null;
        String name = member.security().sector();
        LocalDate today = MarketDays.today(member.security().market(), run.now());
        String basis = "Mittlerer Verlauf von " + sector.members() + " Werten der Branche und " + market.members() + " Werten des Marktes, Tageskurse bis "
                + IdeaText.day(member.day(), today);
        String figures = IdeaText.percent(sector.month()) + " in vier Wochen, der Markt " + IdeaText.percent(market.month());
        Candidate.Builder candidate = Candidate.support(ID, member.security(), IdeaDirection.RISING);
        if (lead > 0) {
            boolean turned = before < -CLEAR;
            int points = (int) Math.round(Math.min(14, 7 + lead * 1.2)) + (turned ? 3 : 0);
            return candidate.because(new IdeaReason(ID, ReasonOrigin.SECTOR, (turned ? "Die Branche " + name + " dreht nach einer schwachen Phase nach oben: "
                    : "Die Branche " + name + " läuft besser als der Markt: ") + figures + ".", basis, points)).build();
        }
        int points = (int) Math.round(Math.min(10, 4 - lead));
        return candidate.but(new IdeaReason(ID, ReasonOrigin.SECTOR, "Die Branche " + name + " läuft schlechter als der Markt: " + figures + ".",
                basis, points)).build();
    }

    static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length == 0 ? Double.NaN : sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }
}
