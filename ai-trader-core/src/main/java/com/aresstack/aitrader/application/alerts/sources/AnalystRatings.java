package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Happening;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * New calls of analysts for the alarms that wait for them. Windows are content with ratings that are some days old; for
 * an alarm they are read again every hour of the working day, whatever the user has set for the windows.
 */
public final class AnalystRatings implements AlertSource {
    private static final System.Logger LOG = System.getLogger(AnalystRatings.class.getName());
    /** A little less than an hour, so that the second question after a reading finds it old. */
    private static final Duration FRESH = Duration.ofMinutes(55);
    /** At night and at the weekend nobody publishes any. */
    private static final Duration QUIET = Duration.ofHours(23);
    private static final LocalTime FROM = LocalTime.of(7, 0), TO = LocalTime.of(21, 0);
    /** Each share takes the computer some seconds; with many of them every one is read less often. */
    private static final int SHARES = 6;

    private final Supplier<SecurityInformation> information;
    private final UnaryOperator<Instrument> subject;
    private final Clock clock;
    /** Why some alarms cannot hear anything, by their ids, as the last reading left it. */
    private volatile Map<String, String> silent = Map.of();

    /**
     * @param information the program's company data, or null where there is none
     * @param subject     the company it is about: the underlying of a product, else the very security
     * @param clock       in the user's zone
     */
    public AnalystRatings(Supplier<SecurityInformation> information, UnaryOperator<Instrument> subject, Clock clock) {
        this.information = Objects.requireNonNull(information, "information");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override public String name() {
        return Happening.ANALYSTS;
    }

    @Override public Duration every() {
        return Duration.ofMinutes(30);
    }

    @Override public List<Happening> read(List<Alert> waiting) {
        SecurityInformation source = information.get();
        if (source == null) throw new IllegalStateException("Keine Quelle für Analystenbewertungen.");
        Map<String, List<Alert>> companies = new LinkedHashMap<>();
        for (Alert alert : waiting) {
            companies.computeIfAbsent(alert.instrument() == null ? "" : subject.apply(alert.instrument()).isin(), isin -> new ArrayList<>()).add(alert);
        }
        Set<String> failed = source.authenticated() ? refresh(source, companies.keySet()) : Set.of();
        List<Happening> ratings = new ArrayList<>();
        Map<String, String> without = new HashMap<>();
        companies.forEach((isin, alerts) -> {
            AnalystOpinions known = isin.isBlank() ? null : source.analysts(isin).orElse(null);
            String reason = isin.isBlank() ? "ISIN fehlt" : !source.authenticated() ? "Bewertungen erst nach der Anmeldung"
                    : failed.contains(isin) || known != null && known.availability() == DataAvailability.LOGIN_REQUIRED ? "Quelle antwortet nicht"
                    : known == null ? "Bewertungen werden gelesen" : "";
            if (reason.isEmpty()) ratings.addAll(happenings(isin, known, alerts));
            else for (Alert alert : alerts) without.put(alert.id(), reason);
        });
        silent = Map.copyOf(without);
        return ratings;
    }

    @Override public String missing(Alert alert) {
        return silent.getOrDefault(alert.id(), "");
    }

    /**
     * Reads what has become old, the longest unread first.
     *
     * @return the shares whose ratings could not be read now
     */
    private Set<String> refresh(SecurityInformation source, Set<String> isins) {
        Map<String, Instant> read = new HashMap<>();
        for (String isin : isins) {
            if (!isin.isBlank()) read.put(isin, source.analysts(isin).filter(AnalystOpinions::authenticated).map(AnalystOpinions::collectedAt).orElse(Instant.EPOCH));
        }
        Instant old = clock.instant().minus(pace(ZonedDateTime.now(clock)));
        List<String> due = read.keySet().stream().filter(isin -> read.get(isin).isBefore(old)).sorted(Comparator.comparing(read::get)).limit(SHARES).toList();
        Set<String> failed = ConcurrentHashMap.newKeySet();
        try (Subscription listening = source.observe(event -> {
            if (event instanceof SecurityInformation.Event.Failed one) failed.add(one.isin());
        })) {
            for (String isin : due) {
                try {
                    source.refreshAnalysts(isin);
                } catch (RuntimeException unread) {
                    failed.add(isin);
                    LOG.log(System.Logger.Level.INFO, "Analystenbewertungen für " + isin + " nicht gelesen: " + unread.getMessage());
                }
            }
        }
        failed.retainAll(due);
        return failed;
    }

    private static Duration pace(ZonedDateTime now) {
        boolean working = now.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue() && !now.toLocalTime().isBefore(FROM) && now.toLocalTime().isBefore(TO);
        return working ? FRESH : QUIET;
    }

    private static List<Happening> happenings(String isin, AnalystOpinions known, List<Alert> alerts) {
        Set<String> about = new HashSet<>();
        for (Alert alert : alerts) about.addAll(Happening.keysOf(alert.instrument()));
        return known.ratings().stream().sorted(Comparator.comparing(AnalystRating::date, Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(rating -> happening(isin, rating, about)).toList();
    }

    /** Analysts are dated by the day, so what is there at the first look counts as known and only what comes later as new. */
    private static Happening happening(String isin, AnalystRating rating, Set<String> about) {
        String call = switch (rating.recommendation()) {
            case BUY -> "Kaufen";
            case HOLD -> "Halten";
            case SELL -> "Verkaufen";
            case OTHER -> rating.rawRecommendation();
        };
        String target = rating.targetPrice() == null ? "" : ", Kursziel " + AlertText.price(rating.targetPrice(), rating.currency());
        String title = (rating.house().isEmpty() ? "" : rating.house() + ": ") + (call.isEmpty() ? "neue Einschätzung" : call) + target;
        return new Happening(Happening.ANALYSTS, isin + " " + rating.house() + " " + rating.date() + " " + call + " "
                + (rating.targetPrice() == null ? "" : rating.targetPrice().stripTrailingZeros().toPlainString()), null, title, "", about,
                rating.date() == null ? Map.of() : Map.of(Happening.DAY, rating.date().toString()));
    }
}
