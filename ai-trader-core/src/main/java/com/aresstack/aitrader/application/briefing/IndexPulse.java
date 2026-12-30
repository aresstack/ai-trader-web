package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * An index seen through its members: what it is made of, and who rose and fell in the last session.
 *
 * @param session  the trading day the moves belong to; null when no member's prices are known
 * @param members  number of members
 * @param moves    members whose move in that session is known, strongest rise first
 * @param sections the industries the index consists of, the largest first
 */
public record IndexPulse(String isin, String name, LocalDate session, int members, List<MemberMove> moves, List<Section> sections) {
    /** With fewer known moves nothing is said about the index as a whole. */
    private static final double KNOWN_SHARE = 0.6;
    /** One share alone is no industry. */
    private static final int LEADER_MEMBERS = 2;
    private static final int LEADERS = 2;
    private static final String OTHERS = "Andere";

    public record MemberMove(String isin, String name, double percent, BigDecimal price, String currency) {
    }

    /**
     * One industry in the index.
     *
     * @param percent average move of its members with a known one; null without any
     */
    public record Section(String industry, int members, Double percent) {
    }

    public IndexPulse {
        moves = moves == null ? List.of() : List.copyOf(moves);
        sections = sections == null ? List.of() : List.copyOf(sections);
    }

    /** @param series stored daily prices of a member; empty when there are none yet */
    public static IndexPulse of(IndexComposition composition, Function<IndexMember, Optional<DailySeries>> series, CompanyDirectory directory) {
        Map<IndexMember, DailySeries> known = new LinkedHashMap<>();
        LocalDate newest = null;
        for (IndexMember member : composition.members()) {
            DailySeries prices = series.apply(member).orElse(null);
            if (prices == null || prices.bars().size() < 2) continue;
            known.put(member, prices);
            LocalDate last = prices.last().get().session();
            if (newest == null || last.isAfter(newest)) newest = last;
        }
        LocalDate session = usualSession(known.values().stream().map(prices -> prices.last().get().session()).toList(), newest);
        List<MemberMove> moves = new ArrayList<>();
        for (Map.Entry<IndexMember, DailySeries> entry : known.entrySet()) {
            SessionMove.on(entry.getValue().bars(), session).filter(move -> move.session().equals(session)).ifPresent(move -> {
                BigDecimal close = entry.getValue().bars().stream().filter(bar -> bar.session().equals(session)).findFirst().get().close();
                moves.add(new MemberMove(entry.getKey().isin(), entry.getKey().name(), move.percent(), close, entry.getValue().listing().currency()));
            });
        }
        moves.sort(Comparator.comparingDouble(MemberMove::percent).reversed());
        return new IndexPulse(composition.indexIsin(), composition.indexName(), session, composition.members().size(), moves,
                sections(composition, moves, directory));
    }

    /**
     * The newest day most members have a price of. Early in a session only a few prices have been read
     * again; their moves alone would say nothing about the index.
     */
    private static LocalDate usualSession(List<LocalDate> lastSessions, LocalDate newest) {
        if (newest == null) return null;
        long today = lastSessions.stream().filter(newest::equals).count();
        if (today >= lastSessions.size() * KNOWN_SHARE) return newest;
        return lastSessions.stream().filter(day -> !day.equals(newest)).max(Comparator.naturalOrder()).orElse(newest);
    }

    private static List<Section> sections(IndexComposition composition, List<MemberMove> moves, CompanyDirectory directory) {
        Map<String, List<String>> byIndustry = new LinkedHashMap<>();
        for (IndexMember member : composition.members()) {
            String industry = directory.industryOf(member.isin());
            byIndustry.computeIfAbsent(industry.isBlank() ? OTHERS : industry, key -> new ArrayList<>()).add(member.isin());
        }
        if (byIndustry.size() == 1 && byIndustry.containsKey(OTHERS)) return List.of();
        List<Section> sections = new ArrayList<>();
        byIndustry.forEach((industry, isins) -> {
            var known = moves.stream().filter(move -> isins.contains(move.isin())).mapToDouble(MemberMove::percent).average();
            sections.add(new Section(industry, isins.size(), known.isPresent() ? known.getAsDouble() : null));
        });
        sections.sort(Comparator.comparingInt((Section section) -> section.industry().equals(OTHERS) ? 0 : section.members()).reversed()
                .thenComparing(Section::industry));
        return sections;
    }

    public List<MemberMove> winners(int most) {
        return moves.stream().filter(move -> move.percent() > 0).limit(most).toList();
    }

    /** The deepest fall first. */
    public List<MemberMove> losers(int most) {
        List<MemberMove> falling = new ArrayList<>(moves.stream().filter(move -> move.percent() < 0).toList());
        java.util.Collections.reverse(falling);
        return falling.stream().limit(most).toList();
    }

    public long rising() {
        return moves.stream().filter(move -> move.percent() > 0).count();
    }

    public long falling() {
        return moves.stream().filter(move -> move.percent() < 0).count();
    }

    /** Whether enough moves are known to speak about the index as a whole. */
    public boolean telling() {
        return !moves.isEmpty() && moves.size() >= members * KNOWN_SHARE;
    }

    /** How broad the move is, e.g. "32 von 40 im Plus"; empty while too little is known. */
    public String breadth() {
        return telling() ? rising() + " von " + moves.size() + " im Plus" : "";
    }

    /**
     * The industries that went furthest the way of the index, e.g. "Banken (−0,8 %) und Software (−0,4 %) fallen am
     * stärksten"; empty while too little is known or when no industry went that way.
     */
    public String leaders(double own) {
        if (!telling() || own == 0) return "";
        List<Section> leading = sections.stream().filter(section -> section.members() >= LEADER_MEMBERS && !section.industry().equals(OTHERS)
                        && section.percent() != null && Math.signum(section.percent()) == Math.signum(own))
                .sorted(Comparator.comparingDouble((Section section) -> Math.abs(section.percent())).reversed()).limit(LEADERS).toList();
        if (leading.isEmpty()) return "";
        String names = String.join(" und ", leading.stream().map(section -> section.industry() + " (" + BriefingText.signed(section.percent()) + ")").toList());
        return names + (own > 0 ? " steigen am stärksten" : " fallen am stärksten");
    }

    /** The answer to "Bewegen sich alle oder nur einige?"; empty while too little is known. */
    public String text() {
        if (!telling()) return "";
        double share = (double) rising() / moves.size();
        if (share >= 0.8) return "Fast alle steigen";
        if (share >= 0.6) return "Die meisten steigen";
        if (share > 0.4) return "Etwa gleich viele steigen und fallen";
        if (share > 0.2) return "Die meisten fallen";
        return "Fast alle fallen";
    }
}
