package com.aresstack.aitrader.application.trading.derivative;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Dividends from what the application already stores: ex-days of the event calendar first (by ISIN and by the exchange symbol the screener assigned), then the
 * dividend history of the stored company data. Order of trust:
 * <ol>
 *   <li>ex-days with amount from the event calendar inside the period;</li>
 *   <li>the latest dated dividend of the company data, moved forward by whole years (estimated);</li>
 *   <li>the latest dividend yield of the company data as a continuous yield (estimated).</li>
 * </ol>
 * A dividend in another currency than the price of the underlying, e.g. in dollars for a share quoted in euros, is
 * converted at the rate of the valuation day; without a rate it is left out.
 *
 * <p>Information collected after the valuation moment is ignored, so a replay does not look ahead.
 * One limit remains: the calendar keeps the current amount of an ex-day only, so an amount a source
 * corrected after the valuation moment reaches a replay of an earlier moment.
 */
public final class KnownDividends implements DividendSource {
    private static final String CALENDAR = "Ereigniskalender";
    private final Function<String, List<SecurityFundamentals>> history;
    private final Supplier<EventCalendar> calendar;
    private final Function<String, Optional<String>> ticker;
    private final CurrencyRates rates;

    /** An amount as the underlying is priced; {@code rate} is null when nothing had to be converted. */
    private record Paid(BigDecimal amount, ExchangeRate rate) { }

    /**
     * @param history  stored company snapshots of an ISIN, newest first; never a network read
     * @param calendar the shared event calendar; may supply {@code null} while none exists
     */
    public KnownDividends(Function<String, List<SecurityFundamentals>> history, Supplier<EventCalendar> calendar) {
        this(history, calendar, null);
    }

    public KnownDividends(Function<String, List<SecurityFundamentals>> history, Supplier<EventCalendar> calendar,
                          Function<String, Optional<String>> ticker) {
        this(history, calendar, ticker, CurrencyRates.none());
    }

    /**
     * @param ticker the exchange symbol known for an ISIN, e.g. the one the screener assigned; calendar
     *               sources that name a share by its symbol only are found through it
     * @param rates  for dividends in another currency than the price of the underlying
     */
    public KnownDividends(Function<String, List<SecurityFundamentals>> history, Supplier<EventCalendar> calendar,
                          Function<String, Optional<String>> ticker, CurrencyRates rates) {
        this.rates = rates;
        this.ticker = ticker == null ? isin -> Optional.empty() : ticker;
        this.history = history == null ? isin -> List.of() : history;
        this.calendar = calendar == null ? () -> null : calendar;
    }

    @Override public DividendOutlook outlook(UnderlyingId underlying, String currency, LocalDate after, LocalDate until, Instant knownAt) {
        Optional<String> isin = isin(underlying);
        if (isin.isEmpty()) return DividendOutlook.unknown("Basiswert ohne ISIN: Dividenden nicht zuordenbar.");
        if (until == null || !until.isAfter(after)) return DividendOutlook.nothingDue("", DataQuality.MODEL, "Keine Restlaufzeit.");
        DividendOutlook fromCalendar = fromCalendar(isin.get(), currency, after, until, knownAt);
        if (fromCalendar != null) return fromCalendar;
        return fromCompanyData(isin.get(), currency, after, until, knownAt);
    }

    static Optional<String> isin(UnderlyingId underlying) {
        if (underlying == null) return Optional.empty();
        String value = underlying.value().strip().toUpperCase(Locale.ROOT);
        if (value.startsWith("ISIN:")) value = value.substring(5);
        return value.matches("[A-Z]{2}[A-Z0-9]{9}[0-9]") ? Optional.of(value) : Optional.empty();
    }

    private DividendOutlook fromCalendar(String isin, String currency, LocalDate after, LocalDate until, Instant knownAt) {
        EventCalendar events;
        try {
            events = calendar.get();
        } catch (RuntimeException e) {
            return null;
        }
        if (events == null) return null;
        List<DividendOutlook.Payment> payments = new ArrayList<>();
        ExchangeRate used = null;
        EventQuery query = EventQuery.between(after.plusDays(1), until).ofKinds(Set.of(EventKind.EX_DIVIDEND)).forSubjects(subjects(isin));
        for (CalendarEntry entry : events.entries(query)) {
            if (!entry.timing().dated() || entry.firstKnownAt() != null && entry.firstKnownAt().isAfter(knownAt)) continue;
            if (!(entry.details() instanceof EventDetails.Dividend dividend) || dividend.amount() == null || dividend.amount().signum() <= 0) continue;
            Optional<Paid> paid = paid(dividend.amount(), dividend.currency(), currency, after);
            if (paid.isEmpty()) continue;
            if (paid.get().rate() != null) used = paid.get().rate();
            // A day or amount the source itself only expects stays an estimate in the valuation.
            boolean estimated = entry.status() != com.aresstack.aitrader.domain.events.EventStatus.CONFIRMED;
            payments.add(new DividendOutlook.Payment(entry.timing().date(), paid.get().amount(), estimated));
        }
        if (payments.isEmpty()) return null;
        payments.sort(Comparator.comparing(DividendOutlook.Payment::exDay));
        boolean estimated = payments.stream().anyMatch(DividendOutlook.Payment::estimated);
        return new DividendOutlook(payments, null, CALENDAR, estimated ? DataQuality.MODEL : DataQuality.DELAYED,
                payments.size() + " Ex-Tag(e) laut Ereigniskalender" + (estimated ? ", nicht alle bestätigt." : ".") + converted(used));
    }

    /** What a dividend is worth in the currency of the underlying's price; one without a stated currency is taken to be in it. */
    private Optional<Paid> paid(BigDecimal amount, String stated, String wanted, LocalDate day) {
        boolean asPriced = stated == null || stated.isBlank() || wanted == null || wanted.isBlank() || CurrencyUnit.same(stated, wanted);
        return asPriced ? Optional.of(new Paid(amount, null)) : rates.rateOn(stated, wanted, day).map(rate -> new Paid(rounded(rate.convert(amount)), rate));
    }

    /** Dividends are stated to a hundredth of a cent at most. */
    private static BigDecimal rounded(BigDecimal amount) {
        BigDecimal rounded = amount.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }

    private static String converted(ExchangeRate rate) {
        return rate == null || rate.same() ? "" : " " + CurrencyNotes.converted(rate).message();
    }

    private Set<String> subjects(String isin) {
        Set<String> keys = new java.util.LinkedHashSet<>();
        keys.add(isin);
        try {
            Optional<String> symbol = ticker.apply(isin);
            if (symbol != null) symbol.filter(value -> !value.isBlank()).ifPresent(keys::add);
        } catch (RuntimeException e) {
            // The symbol is a convenience; without it the ISIN alone decides.
        }
        return keys;
    }

    private DividendOutlook fromCompanyData(String isin, String currency, LocalDate after, LocalDate until, Instant knownAt) {
        List<SecurityFundamentals> snapshots;
        try {
            snapshots = history.apply(isin);
        } catch (RuntimeException e) {
            snapshots = List.of();
        }
        SecurityFundamentals snapshot = snapshots == null ? null : snapshots.stream()
                .filter(candidate -> candidate.available() && !candidate.collectedAt().isAfter(knownAt))
                .max(Comparator.comparing(SecurityFundamentals::collectedAt)).orElse(null);
        if (snapshot == null) return DividendOutlook.unknown("Keine Unternehmensdaten, die zum Bewertungszeitpunkt bekannt waren.");
        List<DividendRecord> records = snapshot.dividends();
        if (records.isEmpty()) return DividendOutlook.unknown("Die Unternehmensdaten nennen keine Dividende.");
        String source = snapshot.source().isBlank() ? "Unternehmensdaten" : snapshot.source();

        // Move the latest dated dividend forward by whole years until it passes the valuation day.
        Optional<DividendRecord> dated = records.stream().filter(record -> record.date() != null && record.amount() != null && record.amount().signum() > 0)
                .max(Comparator.comparing(DividendRecord::date));
        Optional<Paid> paid = dated.flatMap(record -> paid(record.amount(), record.currency(), currency, after));
        if (paid.isPresent()) {
            BigDecimal amount = paid.get().amount();
            List<DividendOutlook.Payment> payments = new ArrayList<>();
            LocalDate day = dated.get().date();
            while (!day.isAfter(after)) day = day.plusYears(1);
            for (; !day.isAfter(until); day = day.plusYears(1)) {
                payments.add(new DividendOutlook.Payment(day, amount, !day.equals(dated.get().date())));
            }
            String note = "Letzte Dividende " + amount.toPlainString() + " vom " + dated.get().date()
                    + " jährlich fortgeschrieben; Betrag und Tag sind Schätzungen." + converted(paid.get().rate());
            return payments.isEmpty() ? DividendOutlook.nothingDue(source, DataQuality.MODEL, note)
                    : new DividendOutlook(payments, null, source, DataQuality.MODEL, note);
        }

        // Without any day, fall back to the latest stated yield of a completed year; a yield knows no currency.
        Optional<DividendRecord> yielding = records.stream().filter(record -> record.yield() != null && record.yield().signum() >= 0)
                .max(Comparator.comparing(KnownDividends::year));
        if (yielding.isPresent()) {
            BigDecimal fraction = yielding.get().yield().movePointLeft(2).setScale(6, RoundingMode.HALF_UP);
            String note = "Dividendenrendite " + yielding.get().yield().toPlainString() + " % (" + yielding.get().period()
                    + ") als laufende Rendite angesetzt; kein Ex-Tag bekannt.";
            return new DividendOutlook(List.of(), fraction, source, DataQuality.MODEL, note);
        }
        return DividendOutlook.unknown(dated.isEmpty() ? "Die Unternehmensdaten nennen weder Ex-Tag noch Dividendenrendite."
                : "Dividenden nur in anderer Währung als der Basiswertkurs. " + rates.missing(dated.get().currency(), currency));
    }

    /** Read the year out of a provider's period label such as "2025" or "GJ 2025e"; zero when there is none. */
    static int year(DividendRecord record) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(19|20)\\d{2}").matcher(record.period());
        return matcher.find() ? Integer.parseInt(matcher.group()) : 0;
    }
}
