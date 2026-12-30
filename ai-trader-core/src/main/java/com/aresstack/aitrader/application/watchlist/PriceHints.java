package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackTrend;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What the price itself says: a new low or high of the year, a move or a turnover far beyond the usual, a fall over weeks, a
 * pattern the chart completed. A move comes with its reason when figures or a heavy headline fall into the same session.
 */
public final class PriceHints implements WatchHints.Source {
    /** How many times the usual move of a day makes a move remarkable. */
    private static final double STRONG = 3;
    /** Below this many percent nothing is remarkable, however quiet the security usually is. */
    private static final double WORTH_PERCENT = 2;
    private static final double MUCH_VOLUME = 2;
    /** This close to the low of the year, in percent, it is worth knowing. */
    private static final double NEAR_LOW = 1.5;
    /** Over four weeks a price falls by this many percent, or by so many usual days, only when something is the matter. */
    private static final double FALLEN_PERCENT = 9, FALLEN_DAYS = 10;

    private final WatchDates dates;
    private final WatchNews news;
    private final WatchFalls falls;
    private final Evidence evidence;

    /**
     * @param dates    knows the reports a move may answer; may be null
     * @param news     knows the headlines behind a move; may be null
     * @param falls    knows why a stock has fallen for days; may be null
     * @param evidence knows what came of a pattern in the past; may be null
     */
    public PriceHints(WatchDates dates, WatchNews news, WatchFalls falls, Evidence evidence) {
        this.dates = dates;
        this.news = news;
        this.falls = falls;
        this.evidence = evidence;
    }

    @Override public Subscription onChange(Runnable changed) {
        return falls == null ? WatchHints.Source.super.onChange(changed) : falls.onChange(changed);
    }

    @Override public List<WatchHint> hints(Watched value) {
        WatchFigures figures = value.figures();
        if (figures == null) return List.of();
        List<WatchHint> hints = new ArrayList<>();
        pattern(value, figures).ifPresent(hints::add);
        MarketDataSnapshot price = value.price();
        if (price == null || value.last().isEmpty()) return hints;
        // What happened in an earlier session is still worth knowing, but it is not today's business any more.
        int late = value.today() ? 0 : -15;
        move(value, figures, late).ifPresent(hints::add);
        range(value, figures, late).ifPresent(hints::add);
        volume(value, figures, late).ifPresent(hints::add);
        fall(value, figures).ifPresent(hints::add);
        return hints;
    }

    /** A price that has come down over days, with the reason as far as the radar knows it. */
    private Optional<WatchHint> fall(Watched value, WatchFigures figures) {
        Pullback known = falls == null ? null : falls.of(value.entry()).orElse(null);
        if (known != null) {
            String size = BriefingText.signed(known.drop().percent());
            String span = size + " " + known.span().phrase();
            boolean turned = known.turn() == PullbackTrend.Turn.TURNED;
            String detail = span + (known.turn() == null ? "" : ", " + known.turn().label()) + ".";
            CauseFinding finding = known.finding();
            if (finding.state() == CauseFinding.State.FOUND) detail += " Grund: " + sentence(finding.brief());
            else if (finding.state() == CauseFinding.State.NONE) detail += " Ein Grund war nicht zu finden.";
            if (known.verdict() != null) detail += " Einschätzung: " + sentence(known.verdict().text());
            return Optional.of(new WatchHint(WatchHint.LOOK + 4, WatchHint.Symbol.PULLBACK, turned ? "dreht nach " + size : span, detail, open(PanelKind.PULLBACKS, value)));
        }
        List<BigDecimal> weeks = figures.weeksWith(value.session(), value.last().orElseThrow());
        if (weeks.size() < WatchFigures.WEEKS || weeks.getFirst().signum() <= 0) return Optional.empty();
        double change = (weeks.getLast().doubleValue() / weeks.getFirst().doubleValue() - 1) * 100;
        if (-change < Math.max(FALLEN_PERCENT, figures.move() == null ? 0 : FALLEN_DAYS * figures.move())) return Optional.empty();
        String text = BriefingText.signed(change) + " in vier Wochen";
        return Optional.of(new WatchHint(WatchHint.LOOK + 3, WatchHint.Symbol.PULLBACK, text, text + ", viel mehr als sonst in dieser Zeit.", open(PanelKind.PULLBACKS, value)));
    }

    private static String sentence(String text) {
        return text.isEmpty() || ".!?“".indexOf(text.charAt(text.length() - 1)) >= 0 ? text : text + ".";
    }

    private Optional<WatchHint> move(Watched value, WatchFigures figures, int late) {
        Double change = value.change().map(BigDecimal::doubleValue).orElse(null);
        if (change == null || figures.move() == null || Math.abs(change) < WORTH_PERCENT || Math.abs(change) < STRONG * figures.move()) return Optional.empty();
        String verb = value.today() ? change < 0 ? "fällt" : "steigt" : change < 0 ? "fiel" : "stieg";
        String text = verb + " ungewöhnlich stark";
        String reason = "";
        if (dates != null && dates.answered(value).isPresent()) {
            text = verb + " stark nach Zahlen";
            reason = " Am selben Tag wurden Quartalszahlen veröffentlicht.";
        } else {
            NewsRanking.Ranked headline = headline(value).orElse(null);
            if (headline != null) {
                text = verb + " stark" + (headline.topic() == null || headline.topic() == NewsRanking.Topic.MOVE ? " nach Meldung" : ": " + headline.topic().label());
                reason = " Dazu passt die Meldung: „" + news.words(headline) + "“";
            }
        }
        String when = value.today() ? "heute" : BriefingText.session(value.session(), value.now().toLocalDate());
        String detail = BriefingText.signed(change) + " " + when + ", üblich sind an einem ruhigen Tag " + BriefingText.percent(figures.move()) + "." + reason;
        return Optional.of(new WatchHint(WatchHint.TODAY + 4 + late, WatchHint.Symbol.MOVE, text, detail, open(PanelKind.STOCK_BRIEFING, value)));
    }

    /** A headline of the session heavy enough to move a price. */
    private Optional<NewsRanking.Ranked> headline(Watched value) {
        if (news == null) return Optional.empty();
        return news.about(value.entry()).stream().filter(item -> item.weight() >= 6)
                .filter(item -> !item.time().atZone(value.now().getZone()).toLocalDate().isBefore(value.session())).findFirst();
    }

    private static Optional<WatchHint> range(Watched value, WatchFigures figures, int late) {
        LocalDate session = value.session();
        PriceRange before = figures.rangeBefore(session).orElse(null);
        if (before == null || !before.wholeYear(session)) return Optional.empty();
        BigDecimal last = value.last().orElseThrow();
        BigDecimal low = value.price().low().orElse(last).min(last);
        BigDecimal high = value.price().high().orElse(last).max(last);
        String currency = value.entry().listing().currency();
        String when = value.today() ? "Heute" : capital(BriefingText.session(session, value.now().toLocalDate()));
        if (low.compareTo(before.low()) < 0) {
            return Optional.of(new WatchHint(WatchHint.LOOK + 9 + late, WatchHint.Symbol.LOW, "neues Jahrestief",
                    when + " so billig wie nie in den letzten 52 Wochen: " + BriefingText.price(low, currency) + ". Das Tief davor waren "
                            + BriefingText.price(before.low(), currency) + " am " + BriefingText.day(before.lowOn(), session) + ".", open(PanelKind.CHART, value)));
        }
        if (high.compareTo(before.high()) > 0) {
            return Optional.of(new WatchHint(WatchHint.LOOK + 5 + late, WatchHint.Symbol.HIGH, "neues Jahreshoch",
                    when + " so teuer wie nie in den letzten 52 Wochen: " + BriefingText.price(high, currency) + ". Das Hoch davor waren "
                            + BriefingText.price(before.high(), currency) + " am " + BriefingText.day(before.highOn(), session) + ".", open(PanelKind.CHART, value)));
        }
        double above = before.aboveLow(last);
        if (above > NEAR_LOW) return Optional.empty();
        return Optional.of(new WatchHint(WatchHint.LOOK - 6 + late, WatchHint.Symbol.LOW, "nahe am Jahrestief",
                "Nur " + BriefingText.percent(above) + " über dem Tief der letzten 52 Wochen: " + BriefingText.price(before.low(), currency) + " am "
                        + BriefingText.day(before.lowOn(), session) + ".", open(PanelKind.CHART, value)));
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static Optional<WatchHint> volume(Watched value, WatchFigures figures, int late) {
        BigDecimal traded = value.price().dayVolume().orElse(null);
        var ratio = figures.volumeRatio(traded);
        if (ratio.isEmpty() || ratio.getAsDouble() < MUCH_VOLUME) return Optional.empty();
        String text = ratio.getAsDouble() >= 2.75 ? Math.round(ratio.getAsDouble()) + "× so viel Handel" : "doppelt so viel Handel";
        String detail = "Schon " + pieces(traded) + " gehandelt" + (value.today() ? " heute" : "") + ", an einem üblichen ganzen Tag sind es " + pieces(figures.volume()) + ".";
        return Optional.of(new WatchHint(WatchHint.LOOK - 2 + late, WatchHint.Symbol.VOLUME, text, detail, open(PanelKind.CHART, value)));
    }

    private static String pieces(BigDecimal volume) {
        double value = volume.doubleValue();
        if (value >= 1_000_000) return BriefingText.number(value / 1_000_000, 1) + " Mio. Stück";
        return BriefingText.number(value, 0) + " Stück";
    }

    private Optional<WatchHint> pattern(Watched value, WatchFigures figures) {
        if (figures.patterns().isEmpty()) return Optional.empty();
        WatchFigures.Pattern pattern = figures.patterns().getLast();
        LocalDate today = value.now().toLocalDate();
        if (pattern.day().isBefore(today.minusDays(5))) return Optional.empty();
        String text = pattern.name().length() <= 17 ? pattern.name() + " erkannt" : pattern.name();
        String detail = pattern.name() + " im Tageschart, vollendet " + BriefingText.session(pattern.day(), today) + ". " + worth(value, pattern);
        return Optional.of(new WatchHint(WatchHint.LOOK - 4, WatchHint.Symbol.PATTERN, text, detail.strip(), open(PanelKind.CHART, value)));
    }

    /** What came of the pattern in the past; only while that is not measured what it is said to mean. */
    private String worth(Watched value, WatchFigures.Pattern pattern) {
        if (evidence == null || pattern.signal().isEmpty()) return pattern.detail();
        return evidence.closest(pattern.signal(), evidence.situation(value.entry().isin())).filter(report -> report.headline().enough())
                .map(report -> EvidenceText.brief(report) + ".").orElse(pattern.detail());
    }

    private static WorkspaceCommand open(PanelKind kind, Watched value) {
        return WorkspaceCommand.OpenInstrumentPanel.of(kind, value.instrument(), value.entry().listing());
    }
}
