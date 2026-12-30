package demo.ui.fx.research.statistics;

import com.aresstack.aitrader.analysis.evidence.PriceHistory;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;

/**
 * The dividends of a share the application happens to know, as {@link PriceHistory} needs them to tell a dividend from a
 * loss: from the event calendar with the exact day, else from the stored company data, whose day may be the one of
 * payment. Never asks a source.
 */
public final class StoredDividends {
    /** A payment so many days after a known ex-day belongs to the same dividend. */
    private static final int SAME_DIVIDEND_DAYS = 10;

    private final ResearchServices services;
    private final SecurityInformation companies;

    /** @param companies the stored company data; may be null */
    public StoredDividends(ResearchServices services, SecurityInformation companies) {
        this.services = services;
        this.companies = companies;
    }

    /** @param currency the currency of the prices; a dividend in another one is converted at the rate of its day, or left out */
    public List<PriceHistory.Dividend> of(String isin, String currency) {
        Map<LocalDate, PriceHistory.Dividend> known = new TreeMap<>();
        try {
            Optional<SecurityFundamentals> company = companies == null ? Optional.empty() : companies.fundamentals(isin);
            for (DividendRecord dividend : company.map(SecurityFundamentals::dividends).orElse(List.of())) {
                if (dividend.date() == null) continue;
                amount(dividend.amount(), dividend.currency(), currency, dividend.date())
                        .ifPresent(amount -> known.put(dividend.date(), new PriceHistory.Dividend(dividend.date(), amount, false)));
            }
            services.find(EventCalendar.class).ifPresent(calendar -> {
                LocalDate today = LocalDate.now(calendar.clock());
                EventQuery query = EventQuery.between(today.minusYears(2), today).ofKinds(Set.of(EventKind.EX_DIVIDEND)).forSubjects(Set.of(isin));
                for (CalendarEntry entry : calendar.entries(query)) {
                    if (!(entry.details() instanceof EventDetails.Dividend dividend)) continue;
                    LocalDate day = entry.timing().date();
                    amount(dividend.amount(), dividend.currency(), currency, day).ifPresent(amount -> {
                        known.keySet().removeIf(other -> !other.isBefore(day) && !other.isAfter(day.plusDays(SAME_DIVIDEND_DAYS)));
                        known.put(day, new PriceHistory.Dividend(day, amount, true));
                    });
                }
            });
        } catch (RuntimeException unreadable) {
            // Without dividends the prices are still right on every other day.
        }
        return new ArrayList<>(known.values());
    }

    private OptionalDouble amount(BigDecimal amount, String from, String to, LocalDate day) {
        if (amount == null || amount.signum() <= 0) return OptionalDouble.empty();
        if (from == null || from.isBlank() || to.isBlank() || from.equalsIgnoreCase(to)) return OptionalDouble.of(amount.doubleValue());
        return services.findOr(CurrencyRates.class, CurrencyRates.none()).convertOn(new Money(amount, from), to, day)
                .map(converted -> OptionalDouble.of(converted.amount().doubleValue())).orElse(OptionalDouble.empty());
    }
}
