package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * What a company paid its shareholders: one sum per year, the single payments, and what it means in one sentence.
 *
 * @param years    the sums, oldest year first
 * @param currency of the sums
 * @param payments the payments as the provider lists them, newest first; empty when it only names whole years
 * @param sentence the last dividend, what it is worth at today's price, and whether it can be relied on
 */
public record DividendYears(List<Paid> years, String currency, List<DividendRecord> payments, String sentence) {
    public record Paid(int year, BigDecimal amount) {
    }

    private static final int REGULAR = 4;

    /**
     * @param price    today's price; null when unknown
     * @param priceIn  its currency
     */
    public static DividendYears of(CompanyFigures figures, BigDecimal price, String priceIn, LocalDate today) {
        List<DividendRecord> records = figures.latest().map(latest -> latest.dividends()).orElse(List.of()).stream()
                .filter(record -> record.amount() != null).toList();
        String currency = records.isEmpty() ? figures.lastReported(CompanyFigure.DIVIDEND).map(year -> CompanyFigures.currency(year.unit())).orElse("")
                : records.stream().max(Comparator.comparingInt(DividendYears::year)).map(DividendRecord::currency).map(CompanyFigures::currency).orElse("");
        TreeMap<Integer, BigDecimal> sums = new TreeMap<>();
        Map<Integer, Integer> times = new HashMap<>();
        for (DividendRecord record : records) {
            int year = year(record);
            if (year <= 0 || !CompanyFigures.currency(record.currency()).equals(currency)) continue;
            sums.merge(year, record.amount(), BigDecimal::add);
            times.merge(year, 1, Integer::sum);
        }
        // Who pays every quarter has not paid all of the running year yet.
        if (!sums.isEmpty() && sums.lastKey() >= today.getYear() && times.get(sums.lastKey()) < times.getOrDefault(sums.lastKey() - 1, 0)) sums.pollLastEntry();
        // A source without the days of payment names whole years, and among its figures those without a dividend too.
        if (records.stream().noneMatch(record -> record.date() != null)) figures.reported(CompanyFigure.DIVIDEND).forEach(year -> sums.put(year.year(), year.value()));
        List<Paid> years = new ArrayList<>(sums.entrySet().stream().map(entry -> new Paid(entry.getKey(), entry.getValue())).toList());
        // Years before the first payment say nothing.
        while (!years.isEmpty() && years.getFirst().amount().signum() == 0) years.removeFirst();
        List<DividendRecord> payments = records.stream().sorted(Comparator.comparingInt(DividendYears::year)
                .thenComparing(DividendRecord::date, Comparator.nullsFirst(Comparator.naturalOrder())).reversed()).toList();
        return new DividendYears(List.copyOf(years), currency, payments, sentence(figures, years, payments, currency, price, priceIn, today));
    }

    private static int year(DividendRecord record) {
        Integer year = FundamentalHistory.year(record.period());
        return year != null ? year : record.date() != null ? record.date().getYear() : 0;
    }

    public boolean isEmpty() {
        return years.isEmpty();
    }

    private static String sentence(CompanyFigures figures, List<Paid> years, List<DividendRecord> payments, String currency, BigDecimal price, String priceIn,
                                   LocalDate today) {
        CompanyFigures.Year lately = figures.running(CompanyFigure.DIVIDEND).orElse(null);
        Paid last = years.isEmpty() ? null : years.getLast();
        if (last == null || last.amount().signum() == 0 || last.year() < today.getYear() - 2 || lately != null && lately.value().signum() == 0) {
            return withoutARecentYear(figures, lately, years.stream().filter(year -> year.amount().signum() > 0).reduce((one, other) -> other).orElse(null),
                    payments.stream().anyMatch(record -> record.date() != null), price, priceIn);
        }
        boolean ahead = payments.stream().anyMatch(record -> year(record) == last.year() && record.date() != null && record.date().isAfter(today));
        return "Für " + last.year() + (ahead ? " gibt es " : " gab es ") + BriefingText.price(last.amount(), currency) + " je Aktie" + worth(last.amount(), currency, price, priceIn) + "."
                + reliable(years, currency);
    }

    /**
     * What is newer than the last year with a dividend, and else that year. Nobody is said to pay nothing while the source
     * names what all shares together were paid, or does not name the dividend at all.
     *
     * @param paid   the last year with a dividend; null without any
     * @param listed whether the source lists every payment, so that none is missing after the last one
     */
    private static String withoutARecentYear(CompanyFigures figures, CompanyFigures.Year lately, Paid paid, boolean listed, BigDecimal price, String priceIn) {
        if (lately != null && lately.value().signum() > 0) {
            String currency = CompanyFigures.currency(lately.unit());
            return "In den letzten zwölf Monaten gab es " + BriefingText.price(lately.value(), currency) + " je Aktie" + worth(lately.value(), currency, price, priceIn) + ".";
        }
        List<FundamentalFigure> stated = figures.latest().map(latest -> latest.figures()).orElse(List.of()).stream().filter(figure -> CompanyFigure.DIVIDEND.matches(figure.label())).toList();
        int since = paid == null ? 0 : FundamentalHistory.order(Integer.toString(paid.year()));
        if (lately == null) {
            FundamentalFigure quarter = stated.stream().filter(figure -> figure.present() && figure.period().startsWith("Q") && FundamentalHistory.order(figure.period()) > since)
                    .max(Comparator.comparingInt(figure -> FundamentalHistory.order(figure.period()))).orElse(null);
            if (quarter != null && quarter.value().signum() > 0) {
                return "Im " + quarter.period().charAt(1) + ". Quartal " + quarter.period().substring(3) + " gab es " + BriefingText.price(quarter.value(), CompanyFigures.currency(quarter.unit())) + " je Aktie.";
            }
            CompanyFigures.Year together = figures.lastReported(CompanyFigure.PAYOUT).orElse(null);
            if (together != null && together.value().signum() > 0 && (paid == null || together.year() > paid.year())) {
                return "Für " + together.year() + " hat die Firma ihren Aktionären zusammen " + BriefingText.money(together.value(), CompanyFigures.currency(together.unit()))
                        + " gezahlt. Wie viel es je Aktie war, sagt die Quelle nicht.";
            }
        }
        if (figures.isEmpty()) return "";
        if (paid == null) return stated.isEmpty() ? "Zur Dividende macht die Quelle keine Angabe." : "Diese Firma hat zuletzt keine Dividende gezahlt.";
        int results = figures.lastReported(CompanyFigure.NET_INCOME).or(() -> figures.lastReported(CompanyFigure.EPS)).map(CompanyFigures.Year::year).orElse(paid.year());
        boolean told = listed || IntStream.rangeClosed(paid.year() + 1, results).allMatch(year -> stated.stream().anyMatch(figure -> Objects.equals(FundamentalHistory.year(figure.period()), year)));
        return "Die letzte " + (told ? "" : "bekannte ") + "Dividende gab es für " + paid.year() + ".";
    }

    /** Nothing where price and dividend are not in the same currency. */
    private static String worth(BigDecimal amount, String currency, BigDecimal price, String priceIn) {
        if (price == null || price.signum() <= 0 || !currency.equalsIgnoreCase(priceIn == null ? "" : priceIn)) return "";
        return ", das sind " + BriefingText.percent(amount.doubleValue() / price.doubleValue() * 100) + " vom aktuellen Kurs";
    }

    private static String reliable(List<Paid> years, String currency) {
        if (years.size() < 2) return "";
        Paid last = years.getLast(), before = years.get(years.size() - 2);
        if (last.amount().compareTo(before.amount()) < 0) return " Im Jahr davor waren es " + BriefingText.price(before.amount(), currency) + ".";
        int steady = years.size() - 1, raised = years.size() - 1;
        while (steady > 0 && follows(years, steady) && years.get(steady).amount().compareTo(years.get(steady - 1).amount()) >= 0) steady--;
        while (raised > 0 && follows(years, raised) && years.get(raised).amount().compareTo(years.get(raised - 1).amount()) > 0) raised--;
        if (years.size() - raised >= REGULAR) return " Seit " + years.get(raised).year() + " steigt sie jedes Jahr.";
        return years.size() - steady >= REGULAR ? " Seit " + years.get(steady).year() + " wurde sie nicht gekürzt." : "";
    }

    private static boolean follows(List<Paid> years, int index) {
        return years.get(index).year() == years.get(index - 1).year() + 1;
    }
}
