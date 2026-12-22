package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.MarketPhase;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceGrade;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.PriceUse;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;
import com.aresstack.aitrader.domain.trading.marketdata.ThresholdCheck;
import com.aresstack.aitrader.domain.trading.marketdata.UsePolicy;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Rates candidates against each other and chooses per use. Pure calculation: the same candidates,
 * rates, policies and moment always give the same picture.
 */
public final class PriceRater {
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** From this deviation on a delayed source is reported as lagging behind the current ones. */
    private static final BigDecimal LAG_PERCENT = new BigDecimal("0.25");
    /** A price of real-time quality older than this is graded as stale. */
    private static final Duration LIVE_STALE_AFTER = Duration.ofMinutes(15);
    private static final Duration DELAYED_STALE_AFTER = Duration.ofMinutes(60);

    private PriceRater() {
    }

    /**
     * @param fx        units of the second currency per unit of the first, e.g. ("EUR", "USD") gives USD per EUR
     * @param reference exchange id whose venue is preferred among venues; may be empty
     */
    public static ConsolidatedPrice rate(UnderlyingRequest request, List<PriceCandidate> candidates,
                                         BiFunction<String, String, Sourced<BigDecimal>> fx, Map<PriceUse, UsePolicy> policies,
                                         Instant now, MarketPhase phase) {
        String target = targetCurrency(request, candidates);
        List<Draft> drafts = new ArrayList<>();
        for (PriceCandidate candidate : candidates) drafts.add(normalize(candidate, target, fx, now));

        Duration currentWithin = policies.get(PriceUse.ALERT).maxAge();
        for (Draft draft : drafts) {
            if (draft.normalized == null) continue;
            List<BigDecimal> current = new ArrayList<>();
            List<BigDecimal> all = new ArrayList<>();
            int strongerOrEqual = 0;
            for (Draft other : drafts) {
                if (other == draft || other.normalized == null || other.candidate.kind() == PriceKind.DERIVED_APPROXIMATE) continue;
                if (other.quality == DataQuality.STALE) continue;
                all.add(other.normalized);
                if (other.current(currentWithin)) {
                    current.add(other.normalized);
                    if (other.candidate.kind().rank() >= draft.candidate.kind().rank()) strongerOrEqual++;
                }
            }
            List<BigDecimal> basis = current.isEmpty() ? all : current;
            if (basis.isEmpty()) continue;
            // From three current prices on, the middle of all of them (the judged one included) is
            // robust against one outlier; with fewer, a price is compared with the others only.
            if (draft.current(currentWithin) && draft.candidate.kind() != PriceKind.DERIVED_APPROXIMATE && current.size() >= 2) {
                basis = new ArrayList<>(current);
                basis.add(draft.normalized);
            }
            BigDecimal middle = median(basis);
            draft.deviation = draft.normalized.subtract(middle).multiply(HUNDRED).divide(middle, 4, RoundingMode.HALF_UP);
            BigDecimal tolerance = tolerance(draft.candidate.kind());
            boolean beyond = draft.deviation.abs().compareTo(tolerance) > 0;
            // Only a current price can be wrong against current ones; a delayed one is merely behind.
            // One lone weaker witness does not discredit a stronger source.
            draft.implausible = beyond && draft.current(currentWithin) && !current.isEmpty()
                    && (current.size() >= 2 || strongerOrEqual >= 1);
            draft.lagging = !draft.current(currentWithin) && !current.isEmpty() && draft.deviation.abs().compareTo(LAG_PERCENT) > 0;
        }

        List<SourceRating> ratings = new ArrayList<>();
        for (Draft draft : drafts) ratings.add(finish(draft, request, policies));
        ratings.sort(Comparator.comparing((SourceRating rating) -> rating.normalized().isEmpty())
                .thenComparing(Comparator.comparingInt(SourceRating::score).reversed())
                .thenComparing(rating -> rating.candidate().sourceId()));

        Map<PriceUse, SourceRating> selection = new EnumMap<>(PriceUse.class);
        List<Finding> findings = new ArrayList<>();
        for (PriceUse use : PriceUse.values()) {
            Optional<SourceRating> best = ratings.stream().filter(rating -> rating.usableFor(use)).findFirst();
            if (best.isPresent()) {
                selection.put(use, best.get());
            } else {
                String why = ratings.stream().filter(rating -> rating.normalized().isPresent()).findFirst()
                        .map(rating -> " Beste Quelle " + rating.candidate().sourceLabel() + ": " + rating.refusal(use)).orElse("");
                Finding.Severity severity = use == PriceUse.ANALYSIS ? Finding.Severity.WARNING : Finding.Severity.INFO;
                findings.add(new Finding(severity, ConsolidatedPrice.NO_SOURCE,
                        "Keine Quelle erfüllt die Anforderungen für " + use.label() + "." + why));
            }
        }
        SourceRating alert = selection.get(PriceUse.ALERT);
        if (alert != null && alert.candidate().kind() != PriceKind.VENUE_QUOTE) {
            findings.add(Finding.info(SourceRating.NOT_TRADABLE, "Kurswarnungen beruhen auf " + alert.candidate().sourceLabel() + " ("
                    + alert.candidate().kind().label() + "); Bestätigung durch einen Handelsplatzkurs steht aus."));
        }
        for (Draft draft : drafts) {
            if (draft.lagging) {
                findings.add(Finding.info(ConsolidatedPrice.SOURCE_LAGGING, draft.candidate.sourceLabel() + " ("
                        + draft.quality.label() + ") liegt " + percent(draft.deviation.abs()) + (draft.deviation.signum() > 0 ? " über" : " unter")
                        + " den aktuellen Quellen."));
            }
        }
        return new ConsolidatedPrice(request.underlying(), request.name(), target, now, phase, ratings, selection, findings);
    }

    /** Whether a move against the previous close (in the picture's currency) has reached a signed threshold. */
    public static ThresholdCheck threshold(ConsolidatedPrice price, BigDecimal previousClose, BigDecimal thresholdPercent) {
        if (previousClose == null || previousClose.signum() <= 0) {
            return new ThresholdCheck(thresholdPercent, ThresholdCheck.Status.UNKNOWN, List.of());
        }
        List<ThresholdCheck.Line> lines = new ArrayList<>();
        boolean confirmed = false;
        boolean indicated = false;
        boolean judged = false;
        for (SourceRating rating : price.ratings()) {
            if (rating.normalized().isEmpty()) continue;
            BigDecimal moved = rating.normalized().get().subtract(previousClose).multiply(HUNDRED);
            BigDecimal change = moved.divide(previousClose, 2, RoundingMode.HALF_UP);
            // Compare exactly; the rounded figure is for display only.
            BigDecimal needed = thresholdPercent.multiply(previousClose);
            boolean reached = thresholdPercent.signum() < 0 ? moved.compareTo(needed) <= 0 : moved.compareTo(needed) >= 0;
            lines.add(new ThresholdCheck.Line(rating.candidate().sourceLabel(), rating.candidate().kind(), rating.grade(), change, reached));
            if (!rating.usableFor(PriceUse.ALERT)) continue;
            judged = true;
            if (reached && rating.candidate().kind() == PriceKind.VENUE_QUOTE) confirmed = true;
            else if (reached) indicated = true;
        }
        ThresholdCheck.Status status = confirmed ? ThresholdCheck.Status.CONFIRMED : indicated ? ThresholdCheck.Status.INDICATED
                : judged ? ThresholdCheck.Status.NOT_REACHED : ThresholdCheck.Status.UNKNOWN;
        return new ThresholdCheck(thresholdPercent, status, lines);
    }

    // ── steps ───────────────────────────────────────────────────

    private static final class Draft {
        PriceCandidate candidate;
        BigDecimal normalized;
        BigDecimal fxRate;
        DataQuality quality = DataQuality.UNAVAILABLE;
        Optional<Duration> age = Optional.empty();
        BigDecimal deviation;
        boolean implausible;
        boolean lagging;
        Duration delay;
        String fxProblem = "";

        /** Real-time (or demo) quality and, where a time is known, recent enough to judge others by. */
        boolean current(Duration within) {
            boolean live = quality == DataQuality.LIVE || quality == DataQuality.FIXTURE || quality == DataQuality.SIMULATED;
            return live && age.map(a -> a.compareTo(within) <= 0).orElse(false);
        }
    }

    private static String targetCurrency(UnderlyingRequest request, List<PriceCandidate> candidates) {
        if (!request.currency().isEmpty()) return request.currency();
        return candidates.stream().filter(PriceCandidate::available).filter(c -> !c.currency().isEmpty())
                .min(Comparator.comparingInt((PriceCandidate c) -> -c.kind().rank())).map(PriceCandidate::currency).orElse("");
    }

    private static Draft normalize(PriceCandidate candidate, String target, BiFunction<String, String, Sourced<BigDecimal>> fx, Instant now) {
        Draft draft = new Draft();
        draft.candidate = candidate;
        if (!candidate.available()) return draft;
        draft.age = candidate.age(now);
        draft.delay = candidate.knownDelay();
        draft.quality = candidate.inputQuality();
        if (candidate.currency().isEmpty() || target.isEmpty() || candidate.currency().equals(target)) {
            draft.normalized = candidate.price();
            return draft;
        }
        Sourced<BigDecimal> direct = fx.apply(candidate.currency(), target);
        Sourced<BigDecimal> used = null;
        BigDecimal rate = null;
        DataQuality rateQuality = DataQuality.UNAVAILABLE;
        if (direct != null && direct.available() && direct.value().signum() > 0) {
            rate = direct.value();
            rateQuality = direct.quality();
            used = direct;
        } else {
            Sourced<BigDecimal> inverse = fx.apply(target, candidate.currency());
            if (inverse != null && inverse.available() && inverse.value().signum() > 0) {
                rate = BigDecimal.ONE.divide(inverse.value(), MC);
                rateQuality = inverse.quality();
                used = inverse;
            }
        }
        if (rate == null) {
            draft.fxProblem = "Wechselkurs " + candidate.currency() + "/" + target + " fehlt.";
            return draft;
        }
        draft.fxRate = rate;
        draft.normalized = candidate.price().multiply(rate, MC);
        draft.quality = VenueQuoteSource.worse(draft.quality, rateQuality);
        // A converted price is only as current as the rate it was converted with.
        Optional<Duration> rateAge = used.asOf() == null ? Optional.empty()
                : Optional.of(Duration.between(used.asOf(), now).isNegative() ? Duration.ZERO : Duration.between(used.asOf(), now));
        draft.age = draft.age.isEmpty() || rateAge.isEmpty() ? Optional.empty()
                : Optional.of(draft.age.get().compareTo(rateAge.get()) >= 0 ? draft.age.get() : rateAge.get());
        draft.delay = VenueQuoteSource.longer(draft.delay, used.delay());
        return draft;
    }

    private static SourceRating finish(Draft draft, UnderlyingRequest request, Map<PriceUse, UsePolicy> policies) {
        PriceCandidate candidate = draft.candidate;
        List<Finding> findings = new ArrayList<>();
        Map<PriceUse, String> refusals = new EnumMap<>(PriceUse.class);
        if (draft.normalized == null) {
            String reason = !candidate.available() ? (candidate.note().isEmpty() ? "Kein Kurs geliefert." : candidate.note()) : draft.fxProblem;
            for (PriceUse use : PriceUse.values()) refusals.put(use, reason);
            if (candidate.available()) findings.add(Finding.warning(Finding.Codes.FX_MISSING, draft.fxProblem));
            return new SourceRating(candidate, Optional.empty(), null, draft.quality, draft.age, draft.delay, Optional.empty(),
                    PriceGrade.UNAVAILABLE, Integer.MIN_VALUE, refusals, findings);
        }
        if (draft.implausible) {
            findings.add(Finding.warning(SourceRating.IMPLAUSIBLE, "Weicht um " + signedPercent(draft.deviation)
                    + " von den übrigen aktuellen Quellen ab."));
        }
        if (!candidate.verified()) {
            findings.add(Finding.info(SourceRating.UNVERIFIED_RULE, candidate.note().isEmpty()
                    ? "Leseregel oder Produktbedingungen nicht bestätigt." : candidate.note()));
        } else if (!candidate.note().isEmpty()) {
            findings.add(Finding.info("QUOTE_NOTE", candidate.note()));
        }
        boolean stale = draft.quality == DataQuality.STALE
                || draft.age.map(age -> age.compareTo(draft.quality == DataQuality.DELAYED ? DELAYED_STALE_AFTER : LIVE_STALE_AFTER) > 0).orElse(false);
        for (PriceUse use : PriceUse.values()) {
            String refusal = refusal(draft, stale, policies.get(use));
            if (!refusal.isEmpty()) refusals.put(use, refusal);
        }
        PriceGrade grade = draft.implausible ? PriceGrade.IMPLAUSIBLE : stale ? PriceGrade.STALE
                : draft.quality == DataQuality.DELAYED || draft.quality == DataQuality.MANUAL || draft.quality == DataQuality.MODEL ? PriceGrade.DELAYED
                : candidate.tradable() ? PriceGrade.TRADABLE_LIVE
                : candidate.kind().derived() ? PriceGrade.DERIVED : PriceGrade.LIVE_INDICATIVE;
        int score = candidate.kind().rank();
        if (candidate.tradable()) score += 10;
        if (candidate.kind() == PriceKind.VENUE_QUOTE && !request.referenceExchange().isEmpty()
                && candidate.sourceId().endsWith("." + request.referenceExchange())) score += 5;
        if (draft.quality == DataQuality.DELAYED || draft.quality == DataQuality.MANUAL || draft.quality == DataQuality.MODEL) score -= 30;
        if (stale) score -= 60;
        if (!candidate.verified()) score -= 15;
        if (draft.implausible) score -= 100;
        score -= (int) Math.min(20, draft.age.map(Duration::toMinutes).orElse(20L));
        return new SourceRating(candidate, Optional.of(draft.normalized), draft.fxRate, draft.quality, draft.age, draft.delay,
                Optional.ofNullable(draft.deviation), grade, score, refusals, findings);
    }

    private static String refusal(Draft draft, boolean stale, UsePolicy policy) {
        PriceCandidate candidate = draft.candidate;
        PriceKind kind = candidate.kind();
        if (kind == PriceKind.DERIVED_APPROXIMATE) return "Grobe Näherung, nur zur Anzeige.";
        if (draft.implausible) return "Weicht um " + signedPercent(draft.deviation) + " von den übrigen Quellen ab.";
        if (policy.requireTradable() && !candidate.tradable()) {
            return kind == PriceKind.VENUE_QUOTE ? "Keine aktuelle beidseitige Quote." : kind.label() + " ist kein handelbarer Kurs.";
        }
        if (!policy.allowIndicative() && (kind == PriceKind.ISSUER_INDICATION || kind == PriceKind.THIRD_PARTY)) {
            return kind.label() + " ist für " + policy.use().label() + " nicht zugelassen.";
        }
        if (!policy.allowDerived() && kind.derived()) return "Abgeleiteter Wert ist für " + policy.use().label() + " nicht zugelassen.";
        if (policy.use() != PriceUse.ANALYSIS && !candidate.verified()) return "Leseregel oder Produktbedingungen nicht bestätigt.";
        if (policy.use() != PriceUse.ANALYSIS && stale) return "Kurs ist veraltet.";
        if (draft.age.isEmpty() && !policy.allowUnknownAge()) return "Kurszeit unbekannt.";
        if (draft.age.isPresent() && draft.age.get().compareTo(policy.maxAge()) > 0) {
            return "Kurs ist " + duration(draft.age.get()) + " alt, zulässig sind " + duration(policy.maxAge()) + ".";
        }
        boolean delayed = draft.quality == DataQuality.DELAYED;
        if (delayed && draft.delay == null && !policy.allowUnknownDelay()) return "Verzögerung der Quelle unbekannt.";
        if (draft.delay != null && policy.maxDelay() != null && draft.delay.compareTo(policy.maxDelay()) > 0) {
            return "Quelle ist um " + duration(draft.delay) + " verzögert.";
        }
        if (draft.quality == DataQuality.MANUAL || draft.quality == DataQuality.MODEL) {
            return policy.use() == PriceUse.ANALYSIS ? "" : "Kein beobachteter Kurs.";
        }
        return "";
    }

    private static BigDecimal tolerance(PriceKind kind) {
        return switch (kind) {
            case VENUE_QUOTE -> new BigDecimal("0.5");
            case ISSUER_INDICATION -> new BigDecimal("0.75");
            case DERIVED_LINEAR -> new BigDecimal("1.0");
            case THIRD_PARTY -> new BigDecimal("1.5");
            case DERIVED_APPROXIMATE -> new BigDecimal("5.0");
        };
    }

    static BigDecimal median(List<BigDecimal> values) {
        List<BigDecimal> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), MC);
    }

    /** "0,49 %" */
    public static String percent(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " %";
    }

    /** "+0,49 %" or "−2,31 %" */
    public static String signedPercent(BigDecimal value) {
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        return (rounded.signum() < 0 ? "−" : "+") + rounded.abs().toPlainString().replace('.', ',') + " %";
    }

    /** "12 s", "3 min", "2 h", "4 Tage" */
    public static String duration(Duration duration) {
        long seconds = duration.getSeconds();
        if (seconds < 90) return seconds + " s";
        if (seconds < 90 * 60) return Math.round(seconds / 60.0) + " min";
        if (seconds < 48 * 3600) return Math.round(seconds / 3600.0) + " h";
        return Math.round(seconds / 86400.0) + " Tage";
    }
}
