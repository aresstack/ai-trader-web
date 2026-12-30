package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductRules;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;

/**
 * The criteria somebody with experience would fill in for an expectation, kind by kind. They only choose
 * which products are looked at; which of them fits best is calculated afterwards. Limits lie on a coarse
 * grid, so that a price that moves a little asks the same question again.
 */
final class ProductQueries {
    private static final List<String> STRIKE = List.of("basispreis", "strike");
    private static final List<String> KNOCK_OUT = List.of("knock");
    private static final List<String> CAP = List.of("cap", "obergrenze");
    private static final List<String> BARRIER = List.of("barriere", "sicherheitslevel", "sicherheitsschwelle", "kursschwelle");
    private static final List<String> SIDE = List.of("vorauswahl", "ausprägung", "richtung");
    private static final double GRID = 0.025;
    private static final double FINE_GRID = 0.005;
    private static final int WEEK = 7;

    /** The leverage products with the highest leverage first; the barrier's limit already keeps the dangerous ones out. */
    private static final String HIGHEST_LEVERAGE = "GEARING_ASK:DESCENDING";

    /**
     * What the criteria follow from.
     *
     * @param price      price of the underlying in the currency of the levels
     * @param volatility annual volatility as a fraction
     */
    record Aim(double price, double volatility, Expectation expectation, LocalDate today, FittingProducts.Limits limits) {
        int days() {
            return expectation.days();
        }

        boolean falls() {
            return expectation.view() == View.FALLS;
        }

        boolean sideways() {
            return expectation.view() == View.SIDEWAYS;
        }

        /** A part of the price on the side that is wrong for the holder: below for rising prices, above for falling ones. */
        double against(double share) {
            return price * (falls() ? 1 + share : 1 - share);
        }

        /** How far away a barrier has to be: outside the usual fluctuation and behind the stop. */
        double barrierDistance() {
            double usual = ProductRules.barrierDistance(volatility, days());
            double behindStop = expectation.stopPrice().map(stop -> Math.abs(stop.doubleValue() / price - 1) * 1.1).orElse(0.0);
            double wanted = limits.barrierDistance() == null ? 0 : limits.barrierDistance();
            return Math.min(0.9, Math.max(wanted, Math.max(usual, behindStop)));
        }
    }

    private ProductQueries() {
    }

    /** Everything of a kind on an underlying, for the provider's answer to say what the underlying costs. */
    static Optional<FinderQuery> open(FinderForm form, FinderOption underlying) {
        FormFiller filler = new FormFiller(form);
        return filler.underlying(underlying) ? Optional.of(filler.query("")) : Optional.empty();
    }

    /** Warrants of all issuers with about the same strike and last day as one that was found. */
    static Optional<FinderQuery> like(DerivativeTerms warrant, FinderForm form, FinderOption underlying, LocalDate today, String sort) {
        FormFiller filler = new FormFiller(form);
        if (warrant.strike() == null || warrant.valuationDate() == null || !filler.underlying(underlying)) return Optional.empty();
        direction(filler, !warrant.type().gainsWhenUnderlyingRises());
        double strike = warrant.strike().doubleValue();
        filler.range("STRIKE_ABS", STRIKE, strike * 0.97, strike * 1.03);
        long margin = Math.max(20, ChronoUnit.DAYS.between(today, warrant.valuationDate()) * 15 / 100);
        filler.maturity(today, warrant.valuationDate().minusDays(margin), warrant.valuationDate().plusDays(margin));
        return Optional.of(filler.query(sort));
    }

    /**
     * @param issuer name of the issuer; empty for all
     * @param sort   the provider's key for the difference between ask and bid; empty when it is not known
     * @param wide   less strict limits, for underlyings with few products
     * @return empty when the form cannot ask for this kind on this underlying
     */
    static Optional<FinderQuery> query(ProductFamily family, FinderForm form, FinderOption underlying, Aim aim, String issuer, String sort, boolean wide) {
        FormFiller filler = new FormFiller(form);
        if (!filler.underlying(underlying) || !filler.issuer(issuer)) return Optional.empty();
        boolean falls = aim.falls();
        double price = aim.price();
        int days = aim.days();
        String order = sort;
        switch (family) {
            case WARRANT -> {
                direction(filler, falls);
                int first = wide ? days + WEEK : days * ProductRules.TERM_PER_HOLDING_TIME;
                int last = wide ? first + 730 : first + Math.max(150, 2 * days);
                double years = last / 365.0;
                double fluctuation = aim.volatility() * Math.sqrt(years);
                // Where the delta is 0.5; half a fluctuation further into the money it is 0.7.
                double middle = price * Math.exp((aim.volatility() * aim.volatility() / 2 + 0.02) * years);
                double depth = wide ? 1.2 : 0.55;
                double beyond = wide ? 0.6 : 0.02;
                if (falls) levels(filler, "STRIKE_ABS", STRIKE, price * Math.exp(-beyond * fluctuation) * 0.99, middle * Math.exp(depth * fluctuation));
                else levels(filler, "STRIKE_ABS", STRIKE, price * Math.exp(-depth * fluctuation), middle * Math.exp(beyond * fluctuation) * 1.01);
                term(filler, aim, first, last);
            }
            case DISCOUNT_WARRANT -> {
                boolean own = filler.choose("PRESELECTION", SIDE, option -> FormFiller.says(option, "discount", falls ? "put" : "call"));
                if (!own) {
                    filler.choose("PRESELECTION", SIDE, option -> FormFiller.says(option, falls ? "put" : "call"));
                    if (!filler.text("Discount")) return Optional.empty();
                }
                double near = aim.sideways() ? 0.03 : -0.03;
                double far = wide ? 0.45 : aim.sideways() ? 0.35 : 0.20;
                levels(filler, "STRIKE_ABS", STRIKE, aim.against(far), aim.against(near));
                term(filler, aim, days, days + (wide ? 540 : 120));
            }
            case KNOCK_OUT -> {
                side(filler, falls);
                double nearest = aim.barrierDistance() * (wide && aim.limits().barrierDistance() == null ? 0.6 : 1);
                // The list starts with the highest leverage, so the near side is exact and never closer than wanted.
                double near = grid(aim.against(nearest), FINE_GRID, falls);
                double far = grid(aim.against(Math.min(0.95, nearest + (wide ? 0.6 : 0.25))), GRID, falls);
                filler.range("KNOCK_OUT_ABS", KNOCK_OUT, Math.min(near, far), Math.max(near, far));
                term(filler, aim, days + WEEK, 0);
                order = HIGHEST_LEVERAGE;
            }
            case FACTOR -> {
                String word = falls ? "short" : "long";
                boolean own = filler.chooseAnywhere("faktor", word) || filler.chooseAnywhere("factor", word) || filler.chooseAnywhere("faktor") || filler.chooseAnywhere("factor");
                if (!own) {
                    side(filler, falls);
                    if (!filler.text("Faktor")) return Optional.empty();
                }
            }
            case DISCOUNT -> {
                double low = aim.sideways() ? 0.80 : 0.90;
                double high = aim.sideways() ? 1.02 : 1.20;
                levels(filler, "CAP_ABS", CAP, price * (wide ? low - 0.25 : low), price * (wide ? high + 0.15 : high));
                term(filler, aim, days, days + (wide ? 900 : 180));
            }
            case BONUS -> {
                double nearest = Math.max(0.10, aim.barrierDistance());
                if (!wide) levels(filler, "BARRIER_ABS", BARRIER, aim.against(Math.min(0.9, nearest + 0.35)), aim.against(nearest));
                term(filler, aim, days, days + (wide ? 1100 : 365));
            }
            case EXPRESS -> {
                if (!wide) levels(filler, "BARRIER_ABS", BARRIER, price * 0.40, price * 0.80);
                term(filler, aim, days, 0);
            }
            case REVERSE_CONVERTIBLE -> {
                // Whoever expects a rise gets more interest for a strike the price has yet to reach.
                levels(filler, "STRIKE_ABS", STRIKE, price * (wide ? 0.4 : aim.sideways() ? 0.70 : 0.90), price * (wide ? 1.4 : aim.sideways() ? 1.05 : 1.20));
                term(filler, aim, days, days + (wide ? 1100 : 365));
            }
            case RANGE -> {
                levels(filler, "STRIKE_ABS", STRIKE, price * (wide ? 0.7 : 0.92), price * (wide ? 1.35 : 1.18));
                term(filler, aim, days, days + (wide ? 1100 : 365));
            }
            case OUTPERFORMANCE -> {
                levels(filler, "STRIKE_ABS", STRIKE, price * (wide ? 0.5 : 0.80), price * (wide ? 1.3 : 1.05));
                term(filler, aim, days, days + (wide ? 1800 : 730));
            }
            case CAPITAL_PROTECTION -> term(filler, aim, days, 0);
            case INDEX, BASKET -> { }
            case SHARE -> {
                return Optional.empty();
            }
        }
        return Optional.of(filler.query(order));
    }

    /** Plain calls or puts, not the ones with a cap. */
    private static void direction(FormFiller filler, boolean falls) {
        filler.choose("PRESELECTION", SIDE, option -> FormFiller.says(option, falls ? "put" : "call") && !FormFiller.says(option, "discount"));
    }

    private static void side(FormFiller filler, boolean falls) {
        filler.choose("PRESELECTION", SIDE, option -> falls ? FormFiller.says(option, "bear") || FormFiller.says(option, "short") || FormFiller.says(option, "put")
                : FormFiller.says(option, "bull") || FormFiller.says(option, "long") || FormFiller.says(option, "call"));
    }

    private static void levels(FormFiller filler, String name, List<String> labels, double one, double other) {
        filler.range(name, labels, grid(Math.min(one, other), GRID, false), grid(Math.max(one, other), GRID, true));
    }

    /** The next step of a grid of prices above or below a level. */
    static double grid(double level, double step, boolean up) {
        double steps = Math.log(level) / step;
        return Math.exp((up ? Math.ceil(steps - 1e-9) : Math.floor(steps + 1e-9)) * step);
    }

    /** @param last days until the latest last day; 0 for products without an end as well */
    private static void term(FormFiller filler, Aim aim, int first, int last) {
        LocalDate from = monday(aim.today().plusDays(first));
        LocalDate after = aim.limits().endsAfter();
        LocalDate to = last == 0 ? null : monday(aim.today().plusDays(last));
        if (after != null && after.plusDays(1).isAfter(from)) {
            // A successor may run as much longer as the search would have allowed anyway.
            if (to != null) to = after.plusDays(Math.max(180, last - first));
            from = after.plusDays(1);
        }
        filler.maturity(aim.today(), from, to);
    }

    /** The day itself or the next Monday, so that a day later still asks the same question. */
    private static LocalDate monday(LocalDate day) {
        return day.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
    }
}
