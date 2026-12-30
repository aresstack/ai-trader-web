package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Invented reports about the insiders of the American demo companies, written the way the US authority hands them out: the
 * last name first and often in capital letters, the function in English, an order in the parts it was carried out in, options
 * turned into shares together with the shares kept back for taxes, and a sale that is only announced.
 *
 * <p>The companies take turns with four stories: some insiders buy and some sell, several buy within a few days, they only
 * sell, or nothing but pay and taxes for months. The prices are those of the demo on that day.
 */
final class DemoUsInsiders {
    private enum Person {
        HEAD("SAMPLE ALICE M", "Director, President and CEO", 184_000), FINANCE("Example Robert", "EVP and Chief Financial Officer", 41_500),
        LEGAL("MOCKUP HENRY T", "General Counsel and Secretary", 22_300), BOARD("Tester Claire", "Director", 8_400),
        OWNER("PLACEHOLDER PARTNERS LP / PATTERN DAVID", "10% Owner", 6_200_000);

        final String name, role;
        final long holds;

        Person(String name, String role, long holds) {
            this.name = name;
            this.role = role;
            this.holds = holds;
        }
    }

    /** Four in the afternoon is over, the report is written: about then most of them appear. */
    private static final LocalTime PUBLISHED = LocalTime.of(17, 35);

    private final String symbol;
    private final Instant now;
    private final List<DemoMarket.Course.Day> days;
    private final List<InsiderTransaction> lines = new ArrayList<>();
    /** The person's shares after the deal written last. The reports are written from the newest back. */
    private final long[] holding = new long[Person.values().length];
    private int number;

    private DemoUsInsiders(DemoUsCompanies.Share share, Instant now) {
        this.now = now;
        symbol = share.company().instrument().symbol();
        LocalDate today = now.atZone(DemoUsPrices.ZONE).toLocalDate();
        days = DemoUsPrices.course(share).days(today.minusYears(1), today.minusDays(1));
        for (Person person : Person.values()) holding[person.ordinal()] = person.holds;
    }

    static List<InsiderTransaction> of(DemoUsCompanies.Share share, Instant now) {
        DemoUsInsiders reports = new DemoUsInsiders(share, now);
        switch (DemoUsCompanies.all().indexOf(share.company()) % 4) {
            case 0 -> reports.someBuySomeSell();
            case 1 -> reports.severalBuy();
            case 2 -> reports.onlySales();
            default -> reports.quiet();
        }
        // Whatever is not public yet cannot be known.
        return reports.lines.stream().filter(line -> !line.publishedAt().isAfter(now)).toList();
    }

    private void someBuySomeSell() {
        announced(1, 900_000);
        trade(Person.FINANCE, 3, 480_000, 3, true);
        trade(Person.BOARD, 12, 210_000, 1, true);
        trade(Person.HEAD, 20, 2_300_000, 2, false);
        options(Person.HEAD, 21);
        granted(Person.BOARD, 38);
        trade(Person.OWNER, 51, 4_100_000, 1, true);
        trade(Person.FINANCE, 96, 700_000, 1, false);
        trade(Person.BOARD, 150, 120_000, 1, true);
        trade(Person.HEAD, 228, 3_000_000, 2, false);
    }

    private void severalBuy() {
        trade(Person.HEAD, 3, 1_150_000, 2, true);
        trade(Person.FINANCE, 5, 240_000, 1, true);
        trade(Person.BOARD, 9, 130_000, 1, true);
        granted(Person.BOARD, 38);
        trade(Person.LEGAL, 120, 310_000, 1, false);
    }

    private void onlySales() {
        trade(Person.HEAD, 6, 5_200_000, 3, false);
        trade(Person.LEGAL, 26, 640_000, 1, false);
        options(Person.FINANCE, 34);
        trade(Person.FINANCE, 33, 1_400_000, 1, false);
        trade(Person.HEAD, 110, 4_800_000, 2, false);
    }

    private void quiet() {
        options(Person.HEAD, 15);
        granted(Person.BOARD, 38);
        one(Person.OWNER, 44, InsiderTransactionType.OTHER, "G", -25_000, null);
        trade(Person.FINANCE, 130, 260_000, 1, true);
    }

    // ── Reports ───────────────────────────────────────────────

    /** An order of about this sum, carried out in one or more parts at slightly different prices. */
    private void trade(Person person, int ago, double sum, int parts, boolean bought) {
        DemoMarket.Course.Day day = day(ago);
        String filing = filing();
        long all = Math.max(parts, Math.round(sum / day.close() / 100) * 100L), after = holding[person.ordinal()], left = all;
        holding[person.ordinal()] = after - (bought ? all : -all);
        long held = holding[person.ordinal()];
        for (int part = 0; part < parts; part++) {
            // The first part is the largest one.
            long shares = part == parts - 1 ? left : Math.max(1, left * 11 / 20);
            left -= shares;
            held += bought ? shares : -shares;
            line(filing, part + 1, person, day.day(), bought ? InsiderTransactionType.PURCHASE : InsiderTransactionType.SALE, bought ? "P" : "S", shares,
                    price(day.close() * (0.996 + 0.0035 * part)), held, false);
        }
    }

    /** Options from the pay turned into shares: once as shares received, once as options used up, and what is kept for taxes. */
    private void options(Person person, int ago) {
        DemoMarket.Course.Day day = day(ago);
        String filing = filing();
        long shares = 6_000, taxes = 2_480, after = holding[person.ordinal()], before = after - shares + taxes;
        holding[person.ordinal()] = before;
        BigDecimal strike = price(day.close() * 0.31);
        line(filing, 1, person, day.day(), InsiderTransactionType.OPTION_EXERCISE, "M", shares, strike, before + shares, false);
        line(filing, 2, person, day.day(), InsiderTransactionType.OTHER, "F", taxes, price(day.close()), after, false);
        line(filing, 3, person, day.day(), InsiderTransactionType.OPTION_EXERCISE, "M", shares, null, 18_000, true);
    }

    private void granted(Person person, int ago) {
        one(person, ago, InsiderTransactionType.GRANT, "A", 340, null);
    }

    private void one(Person person, int ago, InsiderTransactionType type, String code, long change, BigDecimal price) {
        long after = holding[person.ordinal()];
        holding[person.ordinal()] = after - change;
        line(filing(), 1, person, day(ago).day(), type, code, Math.abs(change), price, after, false);
    }

    /** The notice of a sale names the person, here {@link Person#LEGAL}, the other way round, without an id, and only says about how much. */
    private void announced(int ago, double sum) {
        DemoMarket.Course.Day day = day(ago);
        BigDecimal shares = BigDecimal.valueOf(Math.round(sum / day.close() / 100) * 100L);
        lines.add(new InsiderTransaction(filing(), 1, symbol, "Henry T. Mockup", "", "Officer", InsiderTransactionType.PLANNED_SALE, "Form 144", shares, null,
                shares.multiply(price(day.close())), "USD", null, now.atZone(DemoUsPrices.ZONE).toLocalDate().plusDays(3),
                day.day().atTime(PUBLISHED).atZone(DemoUsPrices.ZONE).toInstant(), url(), false, null, false));
    }

    private void line(String filing, int position, Person person, LocalDate day, InsiderTransactionType type, String code, long shares, BigDecimal price, long after, boolean derivative) {
        lines.add(new InsiderTransaction(filing, position, symbol, person.name, "DEMO-US-" + person.name(), person.role, type, code, BigDecimal.valueOf(shares), price, null, "USD",
                BigDecimal.valueOf(after), day, after(day, 2).atTime(PUBLISHED).atZone(DemoUsPrices.ZONE).toInstant(), url(), false, null, derivative));
    }

    private String filing() {
        return "DEMO-" + symbol + "-" + ++number;
    }

    private String url() {
        return "demo://insider/" + symbol + "/" + number;
    }

    /** So many trading days before today. */
    private DemoMarket.Course.Day day(int ago) {
        return days.get(Math.max(0, days.size() - ago));
    }

    private static LocalDate after(LocalDate day, int tradingDays) {
        LocalDate next = day;
        for (int left = tradingDays; left > 0; ) {
            next = next.plusDays(1);
            if (DemoUsPrices.tradingDay(next)) left--;
        }
        return next;
    }

    private static BigDecimal price(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN);
    }
}
