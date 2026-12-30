package demo.ui.fx.chart.events;

import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.briefing.OpinionSummary;
import com.aresstack.aitrader.application.chart.ChartEvents.Event;
import com.aresstack.aitrader.application.chart.ChartEvents.Kind;
import com.aresstack.aitrader.application.chart.ChartEvents.Query;
import com.aresstack.aitrader.application.chart.ChartEvents.Source;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** What the research houses said about the share; a changed opinion stands out. */
final class AnalystEvents implements Source {
    private final SecurityInformation companies;
    private final Subject subject;
    private final Settled settled;
    private final Opening opening;
    private final Clock clock;

    AnalystEvents(SecurityInformation companies, Subject subject, Settled settled, Opening opening, Clock clock) {
        this.companies = companies;
        this.subject = subject;
        this.settled = settled;
        this.opening = opening;
        this.clock = clock;
    }

    @Override public Set<Kind> kinds() {
        return Set.of(Kind.ANALYST);
    }

    @Override public String missing(Kind kind, Instrument instrument) {
        return subject.share(instrument) != null || subject.open(instrument) ? "" : "Analysten beurteilen nur Aktien.";
    }

    @Override public List<Event> events(Query query) {
        Instrument share = subject.share(query.instrument());
        if (share == null) return List.of();
        settled.read(query.instrument(), "analysts " + share.isin(), () -> companies.ensureAnalysts(share.isin()));
        LocalDate today = LocalDate.now(clock.withZone(EventTime.ZONE));
        LocalDate from = EventTime.dayOf(query.from());
        return companies.analysts(share.isin()).stream().flatMap(opinions -> opinions.ratings().stream())
                .filter(rating -> rating.date() != null && !rating.date().isBefore(from) && !rating.date().isAfter(today))
                .map(rating -> event(rating, share, today)).toList();
    }

    private static Event event(AnalystRating rating, Instrument share, LocalDate today) {
        Instant at = rating.time() == null ? EventTime.startOf(rating.date()) : rating.date().atTime(rating.time()).atZone(EventTime.ZONE).toInstant();
        OpinionSummary.Call call = OpinionSummary.call(rating);
        return new Event("analyst-" + share.id() + "-" + rating.house() + "-" + rating.date(), Kind.ANALYST, "", at,
                rating.time() == null ? EventTime.day(rating.date(), today) : EventTime.when(at, today), call.text(), before(rating), call.change() != 0, "Analysten öffnen");
    }

    /** "Vorher: Kaufen, Kursziel 120,00 $."; only what is another one now. */
    private static String before(AnalystRating rating) {
        String advice = rating.previous() == null || rating.previous() == rating.recommendation() ? "" : rating.previous().label();
        boolean moved = rating.previousTarget() != null && rating.targetPrice() != null && rating.previousTarget().compareTo(rating.targetPrice()) != 0;
        String target = moved ? "Kursziel " + BriefingText.price(rating.previousTarget(), rating.currency()) : "";
        if (advice.isEmpty() && target.isEmpty()) return "";
        return "Vorher: " + advice + (advice.isEmpty() || target.isEmpty() ? "" : ", ") + target + ".";
    }

    @Override public void open(Event event, Instrument instrument, Listing listing) {
        opening.analysts(subject.of(instrument));
    }
}
