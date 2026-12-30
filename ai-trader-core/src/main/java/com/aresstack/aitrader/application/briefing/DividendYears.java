package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.fundamentals.CompanyFigure;
import com.aresstack.aitrader.application.fundamentals.CompanyFigures;
import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.DividendRecord;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
        if (sums.isEmpty()) figures.reported(CompanyFigure.DIVIDEND).forEach(year -> sums.put(year.year(), year.value()));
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
        if (years.isEmpty()) return figures.isEmpty() ? "" : "Diese Firma hat zuletzt keine Dividende gezahlt.";
        Paid last = years.getLast();
        if (last.amount().signum() == 0 || last.year() < today.getYear() - 2) {
            Paid paid = years.stream().filter(year -> year.amount().signum() > 0).reduce((one, other) -> other).orElse(last);
            return "Die letzte Dividende gab es für " + paid.year() + ".";
        }
        boolean ahead = payments.stream().anyMatch(record -> year(record) == last.year() && record.date() != null && record.date().isAfter(today));
        StringBuilder text = new StringBuilder("Für ").append(last.year()).append(ahead ? " gibt es " : " gab es ").append(BriefingText.price(last.amount(), currency)).append(" je Aktie");
        if (price != null && price.signum() > 0 && currency.equalsIgnoreCase(priceIn == null ? "" : priceIn)) {
            text.append(", das sind ").append(BriefingText.percent(last.amount().doubleValue() / price.doubleValue() * 100)).append(" vom aktuellen Kurs");
        }
        return text.append('.').append(reliable(years, currency)).toString();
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
