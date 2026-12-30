package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Base;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Course;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Grid;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Issuer;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Kind;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoProducts;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.CertificateTerms;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.pricing.PricingPoint;
import com.aresstack.aitrader.domain.trading.derivative.pricing.ProductPricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** One invented product of {@link DemoDerivatives}: its terms, its price at any price of the underlying, and its data sheet. */
final class DemoPaper implements DemoProducts.Product {
    static final int[] FACTORS = {2, 3, 4, 5, 6, 8, 10};
    /** Barriers of the express certificates as shares of the starting price. */
    static final double[] EXPRESS_BARRIERS = {0.50, 0.55, 0.60, 0.65, 0.70};
    private static final double NOMINAL = 100;
    private static final double[] OUTPERFORMANCE = {1.2, 1.4, 1.6};
    private static final double[] PROTECTED = {1.00, 0.95, 0.90};
    /** What a new bond-like product is worth when it is sold for 100; the rest is what the issuer earns. */
    private static final double ISSUE_VALUE = 98.5;
    private static final double WORTHLESS = 0.001;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMANY);
    /** Coupons and participation rates found at issue; they depend on the product alone and take a while to find. */
    private static final Map<String, Double> CONDITIONS = new ConcurrentHashMap<>();

    final Issuer issuer;
    final Base base;
    private final Grid grid;
    final Kind kind;
    final DerivativeTerms terms;
    final double volatility;
    /** The day the barrier was reached; {@code null} while it holds. A knock-out product ended then. */
    final LocalDate touched;
    private final Instrument instrument;
    private final LocalDate since;
    private final Course course;
    private final DemoMarket market;
    private final boolean fixture;
    private volatile double[] factorCloses;
    private volatile Optional<DemoProducts.End> end;

    /** @param last the last valuation day; {@code null} for a product without an end */
    DemoPaper(String id, String wkn, Issuer issuer, Base base, Grid grid, Kind kind, int level, LocalDate since, LocalDate last, Course course,
              DemoMarket market) {
        this.issuer = issuer;
        this.base = base;
        this.grid = grid;
        this.kind = kind;
        this.since = since;
        this.course = course;
        this.market = market;
        this.fixture = false;
        double main = grid.level(level);
        this.volatility = volatility(base, grid, issuer, kind == Kind.DISCOUNT_CALL ? main + grid.step() : kind == Kind.DISCOUNT_PUT ? main - grid.step()
                : kind == Kind.EXPRESS || kind.factor() || kind == Kind.INDEX || kind == Kind.BASKET ? grid.centre() : main);
        InstrumentRef reference = new InstrumentRef(id, wkn, DemoCompanies.isin(wkn), "");
        DerivativeTerms made = terms(reference, base, grid, kind, issuer.title, volatility, level, since, last, course);
        this.instrument = new Instrument(id, name(base, kind, made, last), "Demo Stuttgart", "EUR", DemoCompanies.isin(wkn), wkn, BigDecimal.ONE,
                List.of(TradingFixtures.VENUE, DemoMarket.DIRECT_VENUE), "", category(kind), issuer.title);
        this.touched = touched(made, since, course);
        this.terms = made;
    }

    private DemoPaper(Instrument instrument, Base base, Grid grid, Kind kind, DerivativeTerms terms, LocalDate since, Course course, DemoMarket market,
                      boolean fixture) {
        this.issuer = Issuer.PARTNER;
        this.base = base;
        this.grid = grid;
        this.kind = kind;
        this.since = since;
        this.course = course;
        this.market = market;
        this.fixture = fixture;
        this.volatility = volatility(base, grid, issuer, terms.cap() == null ? grid.centre() : terms.strike().add(terms.cap()).doubleValue() / 2);
        this.instrument = instrument;
        this.touched = touched(terms, since, course);
        this.terms = terms;
    }

    /** A product of the shared fixtures with its known levels. */
    static DemoPaper fixture(Instrument instrument, Base base, Grid grid, LocalDate last, LocalDate start, Course course, DemoMarket market) {
        InstrumentRef reference = InstrumentRef.of(instrument);
        boolean turbo = instrument == DemoMarket.TURBO;
        String strike = turbo ? "90" : instrument == DemoMarket.PRODUCT ? "78" : instrument == DemoMarket.SECOND_PRODUCT ? "95" : "140";
        String cap = turbo ? null : instrument == DemoMarket.USD_PRODUCT ? "165" : "110";
        DerivativeTerms terms = new DerivativeTerms(reference, turbo ? ProductType.TURBO_LONG : ProductType.DISCOUNT_CALL, Optional.empty(),
                base.instrument.currency(), "EUR", new BigDecimal(strike), cap == null ? null : new BigDecimal(cap), turbo ? new BigDecimal(strike) : null,
                new BigDecimal("0.1"), last, last, null, false, false, TradingFixtures.ISSUER, Set.of(), "", Instant.EPOCH);
        LocalDate since = start;
        if (turbo) {
            // The one known turbo is always there: it counts as issued after the last day its barrier was reached.
            LocalDate last90 = course.lastTouch(90, true);
            if (last90 != null && last90.isBefore(course.today())) since = last90.plusDays(1);
        }
        return new DemoPaper(instrument, base, grid, turbo ? Kind.TURBO_LONG : Kind.DISCOUNT_CALL, terms, since, course, market, true);
    }

    /**
     * A warrant in its last weeks. Its strike lies a little below the price its underlying had four weeks before the
     * end, or below today's when the price has fallen since: a worthless one has nothing to show.
     */
    static DemoPaper lastWeeks(Instrument instrument, Base base, Grid grid, LocalDate last, LocalDate start, Course course, DemoMarket market) {
        double then = course.prices()[Math.max(0, course.at(last.minusWeeks(4)))][3];
        double now = course.prices()[course.prices().length - 1][3];
        BigDecimal strike = amount(Math.floor(Math.min(then, now) / grid.step()) * grid.step());
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(instrument), ProductType.CLASSIC_CALL, Optional.empty(), base.instrument.currency(), "EUR",
                strike, null, null, new BigDecimal(grid.ratio()), last, last, null, false, false, TradingFixtures.ISSUER, Set.of(), DemoDerivativeFinder.SOURCE,
                Instant.EPOCH);
        return new DemoPaper(instrument, base, grid, Kind.CALL, terms, start, course, market, false);
    }

    // ── Terms ───────────────────────────────────────────────────

    /** Options far from the usual price are a little dearer below it and cheaper above it. */
    private static double volatility(Base base, Grid grid, Issuer issuer, double level) {
        double skew = 1 + 0.35 * Math.log(grid.centre() / level);
        return Math.min(0.9, Math.max(0.08, base.volatility * skew * issuer.dearness));
    }

    /** The barrier of a kind for a level; zero for kinds without one. */
    static double barrier(Grid grid, Kind kind, int level) {
        double main = grid.level(level);
        return switch (kind) {
            case TURBO_LONG, TURBO_SHORT, DATED_LONG, DATED_SHORT -> main;
            case MINI_LONG -> round(main * 1.03, grid.step() / 5);
            case MINI_SHORT -> round(main * 0.97, grid.step() / 5);
            case BONUS -> round(main * 0.66, grid.step());
            case BONUS_CAP -> round(main * 0.62, grid.step());
            case BONUS_CAP_NEAR -> round(main * 0.74, grid.step());
            case REVERSE_BONUS -> round(main * 1.4, grid.step());
            case CONVERTIBLE_PROTECT -> round(main * 0.75, grid.step());
            default -> 0;
        };
    }

    private static double round(double value, double step) {
        return Math.round(value / step) * step;
    }

    private static DerivativeTerms terms(InstrumentRef product, Base base, Grid grid, Kind kind, String issuer, double volatility, int level,
                                         LocalDate since, LocalDate last, Course course) {
        double main = grid.level(level);
        double step = grid.step();
        double barrier = barrier(grid, kind, level);
        Double strike = main;
        Double cap = null;
        String ratio = kind.type.leveraged() ? grid.ratio() : grid.whole();
        CertificateTerms more = CertificateTerms.NONE;
        switch (kind) {
            case DISCOUNT_CALL -> cap = main + (2 + level % 3) * step;
            case DISCOUNT_PUT -> cap = main - (2 + level % 3) * step;
            case FACTOR_LONG, FACTOR_SHORT -> {
                strike = null;
                ratio = null;
                more = more.withFactor(BigDecimal.valueOf(FACTORS[level]));
            }
            case DISCOUNT -> {
                strike = null;
                cap = main;
            }
            case BONUS, BONUS_CAP, BONUS_CAP_NEAR -> {
                strike = null;
                more = more.withBonusLevel(amount(main));
                if (kind != Kind.BONUS) cap = main;
            }
            case REVERSE_BONUS -> {
                strike = round(grid.centre() * 2, step);
                cap = main;
                more = more.withBonusLevel(amount(main));
            }
            case EXPRESS -> {
                strike = Math.round(course.prices()[Math.max(0, course.at(since))][3] * 100) / 100.0;
                barrier = Math.round(strike * EXPRESS_BARRIERS[level] * 100) / 100.0;
                ratio = null;
                List<LocalDate> days = new ArrayList<>();
                for (int quarter = DemoDerivatives.quarter(last) - 4; DemoDerivatives.quarterDay(quarter).isAfter(since.plusMonths(6)); quarter -= 4) {
                    days.add(DemoDerivatives.quarterDay(quarter));
                }
                more = more.withNominal(amount(NOMINAL)).withRedemption(amount(strike), since, days).withBarrier(null, true);
            }
            case CONVERTIBLE -> {
                ratio = null;
                more = more.withNominal(amount(NOMINAL));
            }
            case CONVERTIBLE_PROTECT -> {
                ratio = null;
                more = more.withNominal(amount(NOMINAL)).withBarrier(null, true);
            }
            case PROTECTION, PROTECTION_CAP -> {
                ratio = null;
                more = more.withNominal(amount(NOMINAL)).withParticipation(BigDecimal.ONE)
                        .withProtection(BigDecimal.valueOf(kind == Kind.PROTECTION ? PROTECTED[level % 3] : 1).setScale(2, RoundingMode.HALF_UP));
            }
            case OUTPERFORMANCE -> more = more.withParticipation(BigDecimal.valueOf(OUTPERFORMANCE[level % 3]));
            case RANGE -> {
                cap = main + 4 * step;
                more = more.withParticipation(BigDecimal.valueOf(2));
            }
            case INDEX, BASKET -> strike = null;
            default -> { }
        }
        DerivativeTerms terms = new DerivativeTerms(product, kind.type, Optional.empty(), base.index() ? "" : base.instrument.currency(), "EUR",
                strike == null ? null : amount(strike), cap == null ? null : amount(cap), barrier == 0 ? null : amount(barrier),
                ratio == null ? null : new BigDecimal(ratio), last, last, null, false, false, issuer, Set.of(), DemoDerivativeFinder.SOURCE, Instant.EPOCH, more);
        return withConditions(terms, base, grid, kind, volatility, since, last);
    }

    /** Find the coupon, the participation rate or the cap an issuer can offer so that the product is worth its price at issue. */
    private static DerivativeTerms withConditions(DerivativeTerms terms, Base base, Grid grid, Kind kind, double volatility, LocalDate since,
                                                  LocalDate last) {
        if (terms.certificate().nominal() == null) return terms;
        String key = terms.product().wkn();
        double years = ChronoUnit.DAYS.between(since, last) / 365.0;
        double spot = kind == Kind.EXPRESS ? terms.strike().doubleValue() : grid.centre();
        PricingPoint issue = new PricingPoint(spot, 0, volatility, base.rate, years, false, since);
        CertificateTerms more = terms.certificate();
        return switch (kind) {
            case EXPRESS, CONVERTIBLE, CONVERTIBLE_PROTECT -> {
                double coupon = CONDITIONS.computeIfAbsent(key, ignored -> {
                    // What a product pays grows in a straight line with its coupon.
                    double without = ProductPricing.value(terms.withCertificate(more.withCoupon(BigDecimal.ZERO)), issue, years).orElseThrow();
                    double with = ProductPricing.value(terms.withCertificate(more.withCoupon(BigDecimal.ONE)), issue, years).orElseThrow();
                    return Math.max(0.01, Math.round((ISSUE_VALUE - without) / (with - without) * 400) / 400.0);
                });
                yield terms.withCertificate(more.withCoupon(amount(coupon)));
            }
            case PROTECTION -> {
                double participation = CONDITIONS.computeIfAbsent(key, ignored -> {
                    double full = ProductPricing.value(terms, issue, years).orElseThrow();
                    double kept = more.protection().doubleValue() * NOMINAL * Math.exp(-base.rate * years);
                    return Math.min(1.5, Math.max(0.2, Math.round((ISSUE_VALUE - kept) / (full - kept) * 20) / 20.0));
                });
                yield terms.withCertificate(more.withParticipation(amount(participation)));
            }
            case PROTECTION_CAP -> {
                double cap = CONDITIONS.computeIfAbsent(key, ignored -> {
                    double best = terms.strike().doubleValue() * 1.1;
                    double closest = Double.MAX_VALUE;
                    for (int percent = 104; percent <= 220; percent += 2) {
                        double level = terms.strike().doubleValue() * percent / 100;
                        double value = ProductPricing.value(capped(terms, level), issue, years).orElseThrow();
                        if (Math.abs(value - ISSUE_VALUE) < closest) {
                            closest = Math.abs(value - ISSUE_VALUE);
                            best = level;
                        }
                    }
                    return best;
                });
                yield capped(terms, cap);
            }
            default -> terms;
        };
    }

    private static DerivativeTerms capped(DerivativeTerms terms, double cap) {
        return new DerivativeTerms(terms.product(), terms.type(), terms.underlying(), terms.underlyingCurrency(), terms.settlementCurrency(), terms.strike(),
                amount(cap), terms.barrier(), terms.ratio(), terms.valuationDate(), terms.maturity(), terms.minimumAmount(), terms.quanto(), terms.adjusted(),
                terms.issuer(), terms.unverified(), terms.source(), terms.collectedAt(), terms.certificate());
    }

    private static BigDecimal amount(double value) {
        BigDecimal exact = BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
        return exact.scale() < 0 ? exact.setScale(0) : exact;
    }

    /** The first day a barrier that counts on the way was reached. */
    private static LocalDate touched(DerivativeTerms terms, LocalDate since, Course course) {
        if (terms.barrier() == null || terms.certificate().barrierAtEnd()) return null;
        boolean below = terms.type() != ProductType.TURBO_SHORT && terms.type() != ProductType.REVERSE_BONUS_CERTIFICATE;
        return course.firstTouch(since, terms.barrier().doubleValue(), below);
    }

    // ── Price ───────────────────────────────────────────────────

    @Override public Optional<DemoProducts.End> end() {
        Optional<DemoProducts.End> known = end;
        if (known == null) {
            known = Optional.empty();
            LocalDate last = terms.valuationDate();
            if (kind.type.hasBarrier() && touched != null && (last == null || !touched.isAfter(last))) {
                boolean falling = kind.type == ProductType.TURBO_LONG;
                known = Optional.of(new DemoProducts.End(market.reached(base.parts, touched, terms.barrier().doubleValue(), falling), WORTHLESS));
            } else if (last != null && !last.isAfter(course.today())) {
                // After its last day a product shows what it paid.
                double close = course.prices()[Math.max(0, course.at(last))][3];
                known = Optional.of(new DemoProducts.End(market.close(base.parts, last), price(close, last)));
            }
            end = known;
        }
        return known;
    }

    @Override public double[] prices(double[] underlying, LocalDate day) {
        double[] prices = new double[underlying.length];
        boolean reached = touched != null && !day.isBefore(touched);
        LocalDate last = terms.valuationDate();
        if (kind.factor()) {
            for (int i = 0; i < prices.length; i++) prices[i] = factorPrice(underlying[i], day);
            return prices;
        }
        double years = last == null ? 0 : Math.max(0, ChronoUnit.DAYS.between(day, last)) / 365.0;
        PricingPoint at = new PricingPoint(underlying[0], 0, volatility, base.rate, years, reached, day);
        double[] values = ProductPricing.values(terms, at, years, underlying).orElseThrow(() -> new IllegalStateException("Demo-Produkt ohne Preis: " + instrument.name()));
        double perEuro = ProductPricing.inSettlementCurrency(kind.type) ? 1 : base.perEuro;
        double premium = kind.type.hasBarrier() ? premium(years) : 0;
        for (int i = 0; i < prices.length; i++) prices[i] = Math.max(WORTHLESS, values[i] / perEuro + premium);
        return prices;
    }

    double price(double underlying, LocalDate day) {
        return prices(new double[] {underlying}, day)[0];
    }

    /** What a knock-out product costs beyond its distance to the strike: the risk of a jump, and the financing until its last day. */
    private double premium(double years) {
        double ratio = terms.ratio().doubleValue() / base.perEuro;
        return ratio * (grid.centre() * 0.0015 + terms.strike().doubleValue() * base.rate * years);
    }

    /** A factor product starts at ten euros and multiplies every daily move. */
    private double factorPrice(double underlying, LocalDate day) {
        int position = Math.max(0, course.at(day));
        if (position == 0) return grown(10, underlying / course.prices()[0][0]);
        return grown(factorCloses()[position - 1], underlying / course.prices()[position - 1][3]);
    }

    private double[] factorCloses() {
        double[] known = factorCloses;
        if (known != null) return known;
        double[][] prices = course.prices();
        double[] closes = new double[prices.length];
        closes[0] = grown(10, prices[0][3] / prices[0][0]);
        for (int i = 1; i < closes.length; i++) closes[i] = grown(closes[i - 1], prices[i][3] / prices[i - 1][3]);
        factorCloses = closes;
        return closes;
    }

    private double grown(double before, double change) {
        double factor = terms.certificate().factor().doubleValue() * (kind == Kind.FACTOR_LONG ? 1 : -1);
        double cost = Math.abs(factor - 1) * base.rate / 252;
        return before * Math.max(0.01, 1 + factor * (change - 1) - cost);
    }

    @Override public double halfSpread(double price) {
        // Products that replace a share are quoted much closer than those with leverage.
        return price * issuer.halfSpread * (kind.type.leveraged() ? 1 : 0.15);
    }

    boolean ended(LocalDate today) {
        return terms.valuationDate() != null && !today.isBefore(terms.valuationDate()) || kind.type.hasBarrier() && touched != null;
    }

    /** Whether the underlying stands so close to the barrier of a knock-out product, or beyond it, that nobody would offer it. */
    boolean outOfPlay(double underlying) {
        double barrier = terms.barrier().doubleValue();
        return kind.type == ProductType.TURBO_LONG ? underlying < barrier * 1.004 : underlying > barrier * 0.996;
    }

    /** The way from a price of the underlying to the barrier as a fraction of that price. */
    double barrierDistance(double underlying) {
        return Math.abs(underlying - terms.barrier().doubleValue()) / underlying;
    }

    /** How far the product is from what most people look for: levels near the current price, knock-out barriers a tenth away, then factors. */
    double remoteness(double underlying) {
        if (kind.factor()) return 0.05 + terms.certificate().factor().doubleValue() / 100;
        if (kind.type.hasBarrier()) return Math.abs(barrierDistance(underlying) - 0.10);
        BigDecimal level = terms.certificate().bonusLevel() != null ? terms.certificate().bonusLevel() : terms.strike() != null ? terms.strike() : terms.cap();
        // A bonus certificate that has lost its bonus is just the share with a cap.
        return (touched != null ? 1 : 0) + (level == null ? 0 : Math.abs(level.doubleValue() / underlying - 1));
    }

    // ── What the market and the pages show ──────────────────────

    @Override public Instrument instrument() {
        return instrument;
    }

    @Override public Map<String, Double> parts() {
        return base.parts;
    }

    @Override public LocalDate since() {
        return since;
    }

    @Override public Optional<Instrument> underlying() {
        return Optional.of(base.instrument);
    }

    private static String category(Kind kind) {
        return switch (kind) {
            case CALL, PUT, DISCOUNT_CALL, DISCOUNT_PUT -> "Optionsschein";
            case MINI_LONG, MINI_SHORT -> "Mini-Future";
            default -> "Strukturiertes Produkt";
        };
    }

    private static String name(Base base, Kind kind, DerivativeTerms terms, LocalDate last) {
        String share = base.instrument.name();
        CertificateTerms more = terms.certificate();
        String month = last == null ? "" : " " + MONTH.format(last);
        return switch (kind) {
            case CALL, PUT, DATED_LONG, DATED_SHORT, OUTPERFORMANCE -> kind.title + " " + share + " " + plain(terms.strike()) + month;
            case DISCOUNT_CALL, DISCOUNT_PUT, RANGE -> kind.title + " " + share + " " + plain(terms.strike()) + "/" + plain(terms.cap()) + month;
            case TURBO_LONG, TURBO_SHORT, MINI_LONG, MINI_SHORT -> kind.title + " " + share + " " + plain(terms.barrier()) + " endlos";
            case FACTOR_LONG, FACTOR_SHORT -> kind.title + " " + plain(more.factor()) + "x " + share;
            case DISCOUNT -> kind.title + " " + share + " Cap " + plain(terms.cap()) + month;
            case BONUS, BONUS_CAP, BONUS_CAP_NEAR, REVERSE_BONUS -> kind.title + " " + share + " " + plain(more.bonusLevel()) + "/" + plain(terms.barrier()) + month;
            case EXPRESS -> kind.title + " " + percent(more.coupon()) + " " + share + month;
            case CONVERTIBLE, CONVERTIBLE_PROTECT -> kind.title + " " + percent(more.coupon()) + " " + share + " " + plain(terms.strike()) + month;
            case PROTECTION, PROTECTION_CAP -> kind.title + " " + percent(more.protection()) + " " + share + month;
            case INDEX, BASKET -> kind.title + " " + share + " endlos";
        };
    }

    /** The data sheet with the labels a provider's page shows. The shared fixtures have their own. */
    @Override public Map<String, String> sheet() {
        if (fixture) return Map.of();
        Map<String, String> fields = new LinkedHashMap<>();
        CertificateTerms more = terms.certificate();
        fields.put("WKN", instrument.wkn());
        fields.put("ISIN", instrument.isin());
        fields.put("Name", instrument.name());
        fields.put("Typ", kind.title);
        fields.put("Emittent", issuer.title);
        fields.put("Basiswert", base.instrument.name());
        fields.put("WKN Basiswert", base.instrument.wkn());
        fields.put("ISIN Basiswert", base.instrument.isin());
        if (kind == Kind.EXPRESS) put(fields, "Startwert", level(terms.strike()));
        else if (kind == Kind.REVERSE_BONUS) put(fields, "Reverselevel", level(terms.strike()));
        else put(fields, "Basispreis", level(terms.strike()));
        put(fields, "Cap", level(terms.cap()));
        put(fields, kind.type.hasBarrier() ? "Knock Out" : "Barriere", level(terms.barrier()));
        put(fields, "Bonuslevel", level(more.bonusLevel()));
        if (more.factor() != null) fields.put("Faktor", plain(more.factor()));
        if (more.participation() != null) fields.put("Partizipationsrate", percent(more.participation()));
        if (more.protection() != null) fields.put("Kapitalschutz", percent(more.protection()));
        if (more.nominal() != null) fields.put("Nennbetrag", euros(more.nominal()));
        if (more.coupon() != null) fields.put("Kupon p.a.", percent(more.coupon()));
        put(fields, "Auszahlungslevel", level(more.redemptionLevel()));
        nextObservation().ifPresent(day -> fields.put("Nächster Bewertungstermin", DAY.format(day)));
        if (terms.barrier() != null && !kind.type.hasBarrier()) {
            fields.put("Barrierebeobachtung", more.barrierAtEnd() ? "am Bewertungstag" : "laufend");
            if (!more.barrierAtEnd()) fields.put("Barriere berührt", touched == null ? "nein" : "ja, am " + DAY.format(touched));
        }
        if (terms.ratio() != null) fields.put("Bezugsverhältnis", plain(terms.ratio()));
        fields.put("Ausgabetag", DAY.format(since));
        if (terms.valuationDate() == null) {
            fields.put("Laufzeit", "endlos");
        } else {
            fields.put("Bewertungstag", DAY.format(terms.valuationDate()));
            fields.put("Fälligkeit", DAY.format(terms.valuationDate()));
        }
        if (!terms.underlyingCurrency().isEmpty()) fields.put("Währung Basiswert", terms.underlyingCurrency());
        fields.put("Währung", "EUR");
        return fields;
    }

    /** The next day the product may be paid back early. */
    Optional<LocalDate> nextObservation() {
        return terms.certificate().observationDays().stream().filter(day -> day.isAfter(course.today())).findFirst();
    }

    private static void put(Map<String, String> fields, String label, String value) {
        if (!value.isEmpty()) fields.put(label, value);
    }

    /** A price level of the underlying with its unit; empty when there is none. */
    String level(BigDecimal value) {
        if (value == null) return "";
        return number(value, 2) + (base.index() ? " Pkt." : " " + base.instrument.currency());
    }

    static String euros(BigDecimal value) {
        return number(value, 2) + " EUR";
    }

    static String percent(BigDecimal fraction) {
        return plain(fraction.movePointRight(2)) + " %";
    }

    static String day(LocalDate day) {
        return DAY.format(day);
    }

    /** German notation without needless decimals, e.g. "97,5" and "10.250". */
    static String plain(BigDecimal value) {
        return number(value, Math.max(0, value.stripTrailingZeros().scale()));
    }

    static String number(BigDecimal value, int decimals) {
        return String.format(Locale.GERMANY, "%,." + decimals + "f", value);
    }
}
