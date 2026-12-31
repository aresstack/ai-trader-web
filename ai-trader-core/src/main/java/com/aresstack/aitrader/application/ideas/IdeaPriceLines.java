package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.WatchIdea;
import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The marks of the one idea the user looks at, in every chart of its share: entry, stop and target, the stop the rules
 * suggest for what is held, or the price one waits for. A chart in another currency shows them at today's exchange rate
 * with the real price beside it. Nothing of it can be dragged: an idea stays what it was written down as.
 *
 * <p>The charts ask often, so everything is answered from memory.
 */
public final class IdeaPriceLines implements PriceLines.Source, AutoCloseable {
    private static final ExchangeRate AS_IT_IS = CurrencyRates.none().rate("EUR", "EUR").orElseThrow();
    /** Short, because three lines carry it and a chart may be narrow. */
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d.M."), DAY_YEAR = DateTimeFormatter.ofPattern("d.M.yy");

    private record Mark(String id, Kind kind, BigDecimal price, String label) {
    }

    private record Marks(IdeaSecurity security, List<Mark> all) {
    }

    private final PriceLines charts;
    private final CurrencyRates rates;
    private final Clock clock;
    private final ZoneId zone;
    private final List<Subscription> subscriptions = new ArrayList<>();
    private volatile Marks shown;

    /** @param zone where the user is; an idea that is over is named by the day it was written down on there */
    public IdeaPriceLines(PriceLines charts, CurrencyRates rates, Clock clock, ZoneId zone) {
        this.charts = Objects.requireNonNull(charts, "charts");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.zone = Objects.requireNonNull(zone, "zone");
        subscriptions.add(rates.onChange(() -> {
            if (shown != null) charts.changed();
        }));
        subscriptions.add(charts.register(this));
    }

    /** An idea; one that is over says of which day it was. */
    public void show(IdeaEntry entry) {
        PriceLevels levels = entry.idea().levels();
        LocalDate written = LocalDate.ofInstant(entry.idea().createdAt(), zone), today = LocalDate.ofInstant(clock.instant(), zone);
        String name = entry.open() ? "Idee: " : "Idee vom " + (written.getYear() == today.getYear() ? DAY : DAY_YEAR).format(written) + ": ";
        show(new Marks(entry.idea().security(), List.of(new Mark("entry", Kind.ENTRY, levels.entry(), name + "Einstieg"),
                new Mark("stop", Kind.STOP, levels.stop(), name + "Stopp"), new Mark("target", Kind.TARGET, levels.target(), name + "Ziel"))));
    }

    /** What the rules say about a position; the chart of its share shows the stop, no chart anything where they name none. */
    public void show(PositionAdvice advice) {
        show(advice.stop() == null ? null : new Marks(advice.position().security(), List.of(new Mark("stop", Kind.STOP, advice.stop(), "Vorschlag: Stopp"))));
    }

    /** What almost is an idea. */
    public void show(WatchIdea watch) {
        show(new Marks(watch.security(), List.of(new Mark("wait", Kind.IDEA, watch.mark(), "Idee: ab hier interessant"))));
    }

    /** Nobody looks at an idea any more. */
    public void clear() {
        show((Marks) null);
    }

    private void show(Marks next) {
        if (Objects.equals(next, shown)) return;
        shown = next;
        charts.changed();
    }

    @Override public List<Line> lines(Instrument instrument, Listing listing) {
        Marks marks = shown;
        if (marks == null) return List.of();
        IdeaSecurity share = marks.security();
        if (!new InstrumentRef(share.instrumentId(), "", share.isin(), "").sameInstrument(InstrumentRef.of(instrument))) return List.of();
        ExchangeRate rate = rate(share.currency(), listing).orElse(null);
        // Without a rate the lines would stand at wrong prices.
        if (rate == null) return List.of();
        return marks.all().stream().map(mark -> rate == AS_IT_IS ? new Line(mark.id(), mark.kind(), mark.price(), mark.label(), false)
                : new Line(mark.id(), mark.kind(), AlertText.rounded(rate.convert(mark.price())), mark.label() + " " + AlertText.price(mark.price(), share.currency()), false)).toList();
    }

    /** A price of which nobody names the currency needs no rate. */
    private Optional<ExchangeRate> rate(String currency, Listing chart) {
        Optional<CurrencyUnit> from = CurrencyUnit.of(currency), to = chart == null ? Optional.empty() : CurrencyUnit.of(chart.currency());
        return from.isEmpty() || to.isEmpty() || from.equals(to) ? Optional.of(AS_IT_IS) : rates.rate(from.get().code(), to.get().code());
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
    }
}
