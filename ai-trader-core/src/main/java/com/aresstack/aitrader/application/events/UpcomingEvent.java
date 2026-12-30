package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ReportOutcome;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * One date ahead that concerns a security or the whole market, ready to be shown where somebody is about to
 * trade: in an order, a plan, an idea.
 *
 * @param day       day in Germany
 * @param moment    time as far as it is documented; empty for the expiry of a product, which concerns the whole day
 * @param estimated no company and no authority has announced the day; see also {@link #guessed()}
 * @param title     a few words, e.g. "Quartalszahlen" or "Zinsentscheid der Fed"
 * @param sentence  everything in one or two sentences, e.g. "Quartalszahlen am Donnerstag, 15. Januar, nach
 *                  Börsenschluss (ab 22:00 Uhr). Üblich sind danach ±6 %."
 * @param usualMove the move after the last reports in percent, whichever way; empty when too few are known
 * @param entry     the calendar's entry; empty for the expiry of a product
 */
public record UpcomingEvent(Type type, LocalDate day, Optional<GermanMoment> moment, boolean estimated, String title, String sentence,
                            OptionalDouble usualMove, Optional<CalendarEntry> entry) {
    /** The most important first. */
    public enum Type {
        /** Figures of the company: the price can jump by more than a stop order catches. */
        REPORT,
        /** The product itself ends. */
        EXPIRY,
        /** A split or new shares: the price stands on another level afterwards. */
        CAPITAL,
        EX_DIVIDEND, MEETING, CENTRAL_BANK, ECONOMY;

        /** Worth a warning before buying, not only a line in a list. */
        public boolean critical() {
            return this == REPORT || this == EXPIRY || this == CAPITAL;
        }
    }

    public UpcomingEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(day, "day");
        title = title == null ? "" : title;
        sentence = sentence == null ? "" : sentence;
        moment = moment == null ? Optional.empty() : moment;
        usualMove = usualMove == null ? OptionalDouble.empty() : usualMove;
        entry = entry == null ? Optional.empty() : entry;
    }

    public boolean critical() {
        return type.critical();
    }

    /** The first day on which the price has answered, see {@link GermanMoment#answered}. */
    public LocalDate answered() {
        return moment.map(GermanMoment::answered).orElse(day);
    }

    /**
     * What these figures do to a warrant, knock-out or certificate on the company, for a holding or for one piece bought now:
     * the jump everybody expects is part of its price until then. Empty for any other date, and where nothing can be told.
     */
    public Optional<ReportOutcome> outcome(ProductSituation product) {
        return type != Type.REPORT || usualMove.isEmpty() ? Optional.empty() : ReportOutcome.of(product, answered(), usualMove.getAsDouble());
    }

    /** No source names the day, the program worked it out from former reports: it can be off by a week, see {@link ReportRhythm#AROUND_DAYS}. */
    public boolean guessed() {
        return entry.filter(ReportForecast::made).isPresent();
    }
}
