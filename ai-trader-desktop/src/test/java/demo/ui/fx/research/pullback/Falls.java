package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;
import com.aresstack.aitrader.domain.pullback.PriceAdjustment;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackCause;
import com.aresstack.aitrader.domain.pullback.PullbackDrop;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import com.aresstack.aitrader.domain.pullback.PullbackParts;
import com.aresstack.aitrader.domain.pullback.PullbackSpan;
import com.aresstack.aitrader.domain.pullback.PullbackStock;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;
import com.aresstack.aitrader.domain.pullback.PullbackVerdict;
import com.aresstack.aitrader.domain.pullback.SimilarCases;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/** Invented falls of a Monday in March, for tests of the rules the window follows. */
final class Falls {
    static final LocalDate FRIDAY = LocalDate.of(2026, 3, 13), MONDAY = LocalDate.of(2026, 3, 16);
    static final Instant EVENING = Instant.parse("2026-03-16T21:00:00Z");
    private static final ZoneId GERMANY = ZoneId.of("Europe/Berlin");

    private Falls() {
    }

    static Pullback fall(String name, double percent) {
        return fall(name, percent, CauseFinding.OPEN);
    }

    static Pullback fall(String name, double percent, CauseFinding finding) {
        return fall(name, percent, finding, null, null);
    }

    static Pullback fall(String name, double percent, CauseFinding finding, PriceAdjustment adjustment, SimilarCases cases) {
        PullbackDrop drop = new PullbackDrop(percent, 100 + percent, null, 100, FRIDAY, MONDAY, MONDAY, percent);
        PullbackParts parts = new PullbackParts(percent, -0.5, "Demo-US-Index", -0.3, "Halbleiter", percent + 0.8, 1.2);
        return new Pullback(stock(name), PullbackSpan.TODAY, drop, List.of(), parts, adjustment, finding, cases, null, PullbackTrend.Turn.STEADYING, null);
    }

    static Pullback judged(Pullback fall, PullbackVerdict.Stance stance) {
        return fall.with(fall.finding(), new PullbackVerdict(stance, "erfunden"));
    }

    static Pullback marked(Pullback fall, PullbackMark.Kind kind) {
        return fall.with(mark(fall.stock().name(), kind));
    }

    static PullbackMark mark(String name, PullbackMark.Kind kind) {
        return new PullbackMark(kind, isin(name), name, "ID-" + name, listing(), "us", MONDAY, PullbackSpan.TODAY, -8, 92, MONDAY, EVENING, "Ausblick gesenkt", "abwarten");
    }

    static PullbackStock stock(String name) {
        return new PullbackStock(isin(name), name, new Instrument("ID-" + name, name, "Demo NYSE", "USD", isin(name), "", BigDecimal.ONE, List.of()), listing(), "Halbleiter", "us");
    }

    static String isin(String name) {
        return "USDEMO" + "%06d".formatted(Math.floorMod(name.hashCode(), 1_000_000));
    }

    static Listing listing() {
        return new Listing(new ListingId("L"), "ID", "NYSE", "Demo NYSE", "USD", BigDecimal.ONE);
    }

    static CauseFinding because(CauseKind kind, String sentence, CauseReport... reports) {
        return CauseFinding.of(List.of(new PullbackCause(kind, sentence, List.of(reports), 0.8)), List.of(), List.of(), EVENING);
    }

    static CauseFinding nothing(String... silent) {
        return CauseFinding.of(List.of(), List.of(), List.of(silent), EVENING);
    }

    /** @param at moment in universal time, e.g. 2026-03-16T07:30:00Z */
    static CauseReport report(String headline, String at) {
        return CauseReport.at("report-" + headline.hashCode() + at, headline, "Demo Wire", Instant.parse(at), GERMANY, "https://example.org/demo", "de", true);
    }

    static SimilarCases cases(int count, SimilarCases.Recovery recovery) {
        return new SimilarCases(count, 40, LocalDate.of(2016, 3, 1), LocalDate.of(2025, 12, 1), "Rückgang um 6 bis 12 % an einem Tag, allein",
                List.of(new SimilarCases.Outcome(20, count, 0.64, 3.2, 2.8, -25, 0.8, 0.57)), recovery);
    }
}
