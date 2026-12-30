package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.alerts.AlertSource;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Happening;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** New calls of analysts for the alarms that wait for them. */
public final class AnalystRatings implements AlertSource {
    private final Function<String, Optional<AnalystOpinions>> opinions;
    private final UnaryOperator<Instrument> subject;

    /**
     * @param opinions what the program knows about a company by its ISIN, read again when it has become old; may block
     * @param subject  the company it is about: the underlying of a product, else the very security
     */
    public AnalystRatings(Function<String, Optional<AnalystOpinions>> opinions, UnaryOperator<Instrument> subject) {
        this.opinions = Objects.requireNonNull(opinions, "opinions");
        this.subject = Objects.requireNonNull(subject, "subject");
    }

    @Override public String name() {
        return Happening.ANALYSTS;
    }

    @Override public Duration every() {
        return Duration.ofMinutes(30);
    }

    @Override public List<Happening> read(List<Alert> waiting) {
        Map<String, Set<String>> followers = new LinkedHashMap<>();
        for (Alert alert : waiting) {
            if (alert.instrument() == null) continue;
            String isin = subject.apply(alert.instrument()).isin();
            if (!isin.isBlank()) followers.computeIfAbsent(isin, key -> new HashSet<>()).addAll(Happening.keysOf(alert.instrument()));
        }
        List<Happening> ratings = new ArrayList<>();
        followers.forEach((isin, about) -> {
            List<AnalystRating> known = new ArrayList<>(opinions.apply(isin).map(AnalystOpinions::ratings).orElse(List.of()));
            known.sort(Comparator.comparing(AnalystRating::date, Comparator.nullsFirst(Comparator.naturalOrder())));
            for (AnalystRating rating : known) ratings.add(happening(isin, rating, about));
        });
        return ratings;
    }

    /** Analysts are dated by the day at best, so what is there at the first look counts as known and only what comes later as new. */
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
                + (rating.targetPrice() == null ? "" : rating.targetPrice().stripTrailingZeros().toPlainString()), null, title, "", about);
    }
}
