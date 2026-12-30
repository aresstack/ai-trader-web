package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoProductSheets;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoProducts;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The invented warrants and certificates of the demo: every kind the product search knows, on
 * every demo share at home and in America, on the demo indexes and on three baskets, from three
 * invented issuers. None of them is stored anywhere. A product follows from the six characters of
 * its WKN, so a WKN means the same product on every start, and its price follows from the price of
 * its underlying by the formulas the valuation uses. What the program calculates about a product
 * therefore fits its price.
 *
 * <p>A WKN is made of two letters for the issuer, one for the underlying, one for the kind, one
 * for the level the product is built around and one for the quarter it ends in; a product without
 * an end carries the month it was issued in. The letter O or I in the issuer's part never occurs
 * in a real WKN.
 */
public final class DemoDerivatives implements DemoProducts {
    /** The characters of a WKN, without the letters that look like digits. */
    static final String DIGITS = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final double USD_PER_EUR = Double.parseDouble(TradingFixtures.USD_PER_EUR);
    /** A warrant that always ends within the next weeks, so there is one to be reminded of and to be replaced. */
    public static final Instrument LAST_WEEKS = new Instrument("DEMO-OC1", "Demo Call", "Demo Stuttgart", "EUR", DemoCompanies.isin("DEMO06"), "DEMO06",
            java.math.BigDecimal.ONE, List.of(TradingFixtures.VENUE), "", "Optionsschein", TradingFixtures.ISSUER);
    /** So many days, or up to six more, that warrant has left. */
    private static final int LAST_DAYS = 18;
    private static final String ID = "DEMO-Z-";
    private static final LocalDate START = LocalDate.of(2025, 1, 1);
    /** Position of the level next to the usual price. */
    private static final int MIDDLE = 16;
    /** The quarters the longest-running products still have ahead of them. */
    private static final int LONGEST = 20;

    /** An invented issuer: which products it offers, how far its bid and ask lie apart and how dear its options are. */
    enum Issuer {
        PARTNER("DO DI EO", TradingFixtures.ISSUER, 1, 0.004, 1.00),
        SECOND("MO MI NO", "Musterbank", 2, 0.007, 1.03),
        THIRD("BO BI CO", "Beispiel Securities", 3, 0.011, 1.07);

        /** The beginnings of the issuer's WKNs, one for each page of underlyings, because one letter does not name them all. */
        final List<String> codes;
        final String title;
        /** Every how many-th product this issuer offers. */
        final int every;
        final double halfSpread;
        final double dearness;

        Issuer(String codes, String title, int every, double halfSpread, double dearness) {
            this.codes = List.of(codes.split(" "));
            this.title = title;
            this.every = every;
            this.halfSpread = halfSpread;
            this.dearness = dearness;
        }
    }

    /** The kinds of products with their letter in a WKN, the quarters they run (zero: no end) and the issue quarters still offered. */
    enum Kind {
        CALL('C', ProductType.CLASSIC_CALL, "Call", 8, 8),
        PUT('P', ProductType.CLASSIC_PUT, "Put", 8, 8),
        DISCOUNT_CALL('D', ProductType.DISCOUNT_CALL, "Discount-Call", 5, 5),
        DISCOUNT_PUT('E', ProductType.DISCOUNT_PUT, "Discount-Put", 5, 5),
        TURBO_LONG('L', ProductType.TURBO_LONG, "Turbo Long", 0, 0),
        TURBO_SHORT('S', ProductType.TURBO_SHORT, "Turbo Short", 0, 0),
        MINI_LONG('M', ProductType.TURBO_LONG, "Mini Future Long", 0, 0),
        MINI_SHORT('N', ProductType.TURBO_SHORT, "Mini Future Short", 0, 0),
        DATED_LONG('T', ProductType.TURBO_LONG, "Turbo Long", 3, 3),
        DATED_SHORT('U', ProductType.TURBO_SHORT, "Turbo Short", 3, 3),
        FACTOR_LONG('F', ProductType.FACTOR_LONG, "Faktor Long", 0, 0),
        FACTOR_SHORT('G', ProductType.FACTOR_SHORT, "Faktor Short", 0, 0),
        DISCOUNT('Z', ProductType.DISCOUNT_CERTIFICATE, "Discount-Zertifikat", 6, 6),
        BONUS('B', ProductType.BONUS_CERTIFICATE, "Bonus-Zertifikat", 8, 8),
        BONUS_CAP('H', ProductType.BONUS_CERTIFICATE, "Bonus-Zertifikat mit Cap", 8, 8),
        BONUS_CAP_NEAR('J', ProductType.BONUS_CERTIFICATE, "Bonus-Zertifikat mit Cap", 6, 6),
        REVERSE_BONUS('R', ProductType.REVERSE_BONUS_CERTIFICATE, "Reverse-Bonus-Zertifikat", 6, 6),
        EXPRESS('X', ProductType.EXPRESS_CERTIFICATE, "Express-Zertifikat", 16, 4),
        CONVERTIBLE('A', ProductType.REVERSE_CONVERTIBLE, "Aktienanleihe", 6, 6),
        CONVERTIBLE_PROTECT('Y', ProductType.REVERSE_CONVERTIBLE, "Aktienanleihe Protect", 6, 6),
        PROTECTION('K', ProductType.CAPITAL_PROTECTION, "Kapitalschutz-Zertifikat", 20, 6),
        PROTECTION_CAP('Q', ProductType.CAPITAL_PROTECTION, "Kapitalschutz-Zertifikat mit Cap", 16, 6),
        OUTPERFORMANCE('V', ProductType.OUTPERFORMANCE_CERTIFICATE, "Outperformance-Zertifikat", 8, 8),
        RANGE('W', ProductType.RANGE_CERTIFICATE, "Bandbreiten-Zertifikat", 6, 6),
        INDEX('7', ProductType.INDEX_CERTIFICATE, "Index-Zertifikat", 0, 0),
        BASKET('8', ProductType.BASKET_CERTIFICATE, "Basket-Zertifikat", 0, 0);

        final char letter;
        final ProductType type;
        final String title;
        final int quarters;
        final int offered;

        Kind(char letter, ProductType type, String title, int quarters, int offered) {
            this.letter = letter;
            this.type = type;
            this.title = title;
            this.quarters = quarters;
            this.offered = offered;
        }

        boolean dated() {
            return quarters > 0;
        }

        boolean factor() {
            return type == ProductType.FACTOR_LONG || type == ProductType.FACTOR_SHORT;
        }

        /** Whether the price depends on prices of earlier days, so it needs a past that never changes. */
        boolean dependsOnTheWay() {
            return type.hasBarrier() || factor() || type == ProductType.BONUS_CERTIFICATE || type == ProductType.REVERSE_BONUS_CERTIFICATE
                    || type == ProductType.EXPRESS_CERTIFICATE;
        }

        /** Levels the kind is offered with, as shares of the usual price of the underlying. */
        double[] range() {
            return switch (this) {
                case DISCOUNT -> new double[] {0.60, 1.30};
                case BONUS, BONUS_CAP -> new double[] {0.96, 1.36};
                case BONUS_CAP_NEAR -> new double[] {0.96, 1.26};
                case REVERSE_BONUS -> new double[] {0.70, 1.03};
                case CONVERTIBLE, CONVERTIBLE_PROTECT -> new double[] {0.74, 1.06};
                case PROTECTION, PROTECTION_CAP -> new double[] {0.93, 1.09};
                case OUTPERFORMANCE -> new double[] {0.88, 1.16};
                case RANGE -> new double[] {0.84, 1.09};
                default -> new double[] {0, 10};
            };
        }
    }

    /**
     * The round levels products of one time are built around.
     *
     * @param ratio pieces of the underlying per warrant
     * @param whole pieces per product that replaces the underlying
     */
    record Grid(double centre, double step, String ratio, String whole) {
        static Grid around(double centre) {
            return new Grid(centre, roundStep(centre * 0.03), centre >= 1000 ? "0.01" : centre >= 50 ? "0.1" : "1", centre >= 1000 ? "0.01" : "1");
        }

        double level(int index) {
            return step * (Math.round(centre / step) - MIDDLE + index);
        }

        /** The round number closest to a tenth, a quarter, a half or one of a power of ten. */
        private static double roundStep(double wanted) {
            double best = 1;
            for (int power = -3; power <= 4; power++) {
                for (double digit : new double[] {1, 2, 2.5, 5}) {
                    double step = digit * Math.pow(10, power);
                    if (Math.abs(Math.log(step / wanted)) < Math.abs(Math.log(best / wanted))) best = step;
                }
            }
            return best;
        }
    }

    /** Something products are made on: a share, an index or a basket. */
    static final class Base {
        /** The page and the letter that name it in a WKN. */
        final int page;
        final char letter;
        final Instrument instrument;
        final Map<String, Double> parts;
        final double volatility;
        final double rate;
        /** Units of the underlying's currency per euro; a point of an index counts as one euro. */
        final double perEuro;
        /** Whether the past of the price stays as it is; a share with a pattern that moves along with the clock has none. */
        final boolean steady;
        private final double usual;
        private final Map<Integer, Grid> grids = new ConcurrentHashMap<>();
        private volatile Course course;

        Base(int page, char letter, Instrument instrument, Map<String, Double> parts, double usual, double volatility, boolean steady) {
            this.page = page;
            this.letter = letter;
            this.instrument = instrument;
            this.parts = parts;
            this.usual = usual;
            this.volatility = volatility;
            boolean dollar = instrument.currency().equals("USD");
            this.rate = dollar ? 0.04 : 0.02;
            this.perEuro = dollar ? USD_PER_EUR : 1;
            this.steady = steady;
        }

        boolean basket() {
            return instrument.type().equals("Basket");
        }

        boolean index() {
            return instrument.isIndex();
        }
    }

    /** Open, high, low and close of an underlying per trading day up to today. */
    record Course(LocalDate today, LocalDate[] days, double[][] prices) {
        /** Position of a day, or of the last trading day before it; -1 before the first. */
        int at(LocalDate day) {
            int found = java.util.Arrays.binarySearch(days, day);
            return found >= 0 ? found : -found - 2;
        }

        /** The first day from {@code from} on that reached a level; {@code null} when none did. */
        LocalDate firstTouch(LocalDate from, double level, boolean below) {
            for (int i = Math.max(0, at(from.minusDays(1)) + 1); i < days.length; i++) if (reached(i, level, below)) return days[i];
            return null;
        }

        /** The last day that reached a level; {@code null} when none did. */
        LocalDate lastTouch(double level, boolean below) {
            for (int i = days.length - 1; i >= 0; i--) if (reached(i, level, below)) return days[i];
            return null;
        }

        private boolean reached(int i, double level, boolean below) {
            return below ? prices[i][2] <= level : prices[i][1] >= level;
        }
    }

    private final DemoMarket market;
    private final Clock clock;
    private final List<Base> bases;
    private final Map<String, Product> sums = new LinkedHashMap<>();
    private final Map<String, DemoPaper> papers = new ConcurrentHashMap<>();
    private volatile LocalDate papersOf = LocalDate.MIN;

    public DemoDerivatives(DemoMarket market, Clock clock) {
        this.market = market;
        this.clock = clock;
        this.bases = bases();
        for (Base base : bases) {
            if (base.index() || base.basket()) {
                Sum sum = new Sum(base.instrument, base.parts);
                for (String key : List.of(base.instrument.id(), base.instrument.wkn(), base.instrument.isin())) sums.put(key, sum);
            }
        }
    }

    /** The letters name the underlyings in every WKN: never give one to another share. */
    private static List<Base> bases() {
        List<Base> bases = new ArrayList<>();
        bases.add(share('A', "DEMO-A", 100, 0.24));
        bases.add(share('U', "DEMO-US", 150, 0.34));
        bases.add(share('B', "DEMO-B", 64, 0.30));
        bases.add(share('C', "DEMO-C", 70, 0.26));
        bases.add(share('D', "DEMO-D", 28, 0.20));
        bases.add(share('E', "DEMO-E", 15.5, 0.28));
        bases.add(share('F', "DEMO-F", 88, 0.22));
        bases.add(share('G', "DEMO-G", 72, 0.32));
        bases.add(share('H', "DEMO-H", 33, 0.25));
        bases.add(share('V', "DEMO-I", 210, 0.19));
        bases.add(share('J', "DEMO-J", 132, 0.36));
        bases.add(share('K', "DEMO-K", 42, 0.27));
        for (DemoIndexes.Basket index : DemoIndexes.baskets()) {
            Map<String, Double> members = new LinkedHashMap<>();
            for (DemoCompanies.Company company : index.companies()) members.put(company.instrument().id(), index.pointsPerPrice(company).doubleValue());
            boolean home = index.instrument().equals(DemoIndexes.INSTRUMENT);
            bases.add(new Base(0, home ? 'X' : 'Y', index.instrument(), members, home ? 10_000 : 7_000, 0.16, true));
        }
        bases.add(basket('1', "Demo-Basket Zukunft", 0.24, "DEMO-B", "DEMO-J", "DEMO-US"));
        bases.add(basket('2', "Demo-Basket Dividende", 0.15, "DEMO-D", "DEMO-E", "DEMO-I"));
        bases.add(basket('3', "Demo-Basket Alltag", 0.17, "DEMO-F", "DEMO-H", "DEMO-K"));
        List<DemoUsCompanies.Share> american = DemoUsCompanies.shares();
        for (int i = 0; i < american.size(); i++) {
            DemoUsCompanies.Share share = american.get(i);
            // A quarterly report or a sharp fall now and then makes options dearer than the quiet days suggest.
            double volatility = Math.round((0.16 + 10 * share.volatility() + 0.05 * Math.abs(share.beta())) * 100) / 100.0;
            Instrument instrument = share.company().instrument();
            bases.add(new Base(1 + i / DIGITS.length(), DIGITS.charAt(i % DIGITS.length()), instrument, Map.of(instrument.id(), 1.0),
                    Double.parseDouble(share.company().open()), volatility, true));
        }
        return List.copyOf(bases);
    }

    private static Base share(char letter, String id, double usual, double volatility) {
        return new Base(0, letter, DemoCompanies.byInstrumentId(id).orElseThrow().instrument(), Map.of(id, 1.0), usual, volatility,
                !id.equals(DemoPullback.INSTRUMENT_ID));
    }

    /** Equal parts of several shares, worth one hundred euros at their starting prices. */
    private static Base basket(char letter, String name, double volatility, String... ids) {
        Map<String, Double> parts = new LinkedHashMap<>();
        for (String id : ids) {
            DemoCompanies.Company company = DemoCompanies.byInstrumentId(id).orElseThrow();
            double start = company.open() == null ? 150 : Double.parseDouble(company.open());
            parts.put(id, 100.0 / ids.length / start);
        }
        Instrument instrument = new Instrument("DEMO-W" + letter, name, "Demo Xetra", "EUR", DemoCompanies.isin("DEMOW0" + letter), "DEMOW" + letter,
                java.math.BigDecimal.ONE, List.of("XETRA"), "", "Basket");
        return new Base(0, letter, instrument, parts, 100, volatility, true);
    }

    // ── Finding one ─────────────────────────────────────────────

    @Override public Optional<Product> find(String key) {
        if (key == null) return Optional.empty();
        String wanted = key.strip().toUpperCase(Locale.ROOT);
        Product sum = sums.get(wanted);
        if (sum != null) return Optional.of(sum);
        if (wanted.startsWith("DEMO") && !wanted.startsWith(ID)) return fixture(wanted);
        String wkn;
        if (wanted.startsWith(ID)) {
            wkn = wanted.substring(ID.length());
        } else if (wanted.length() == 12 && wanted.startsWith("XX000")) {
            wkn = wanted.substring(5, 11);
            if (!DemoCompanies.isin(wkn).equals(wanted)) return Optional.empty();
            if (wkn.equals(LAST_WEEKS.wkn())) return fixture(wkn);
        } else {
            wkn = wanted;
        }
        return paper(wkn).map(paper -> paper);
    }

    /** The product a WKN stands for; empty when its characters make none. */
    Optional<DemoPaper> paper(String wkn) {
        if (wkn.length() != 6) return Optional.empty();
        int page = -1;
        Issuer issuer = null;
        for (Issuer each : Issuer.values()) {
            if (!each.codes.contains(wkn.substring(0, 2))) continue;
            issuer = each;
            page = each.codes.indexOf(wkn.substring(0, 2));
        }
        if (issuer == null) return Optional.empty();
        Base base = null;
        for (Base each : bases) if (each.page == page && each.letter == wkn.charAt(2)) base = each;
        Kind kind = null;
        for (Kind each : Kind.values()) if (each.letter == wkn.charAt(3)) kind = each;
        int level = DIGITS.indexOf(wkn.charAt(4));
        int code = DIGITS.indexOf(wkn.charAt(5));
        if (base == null || kind == null || level < 0 || code < 0) return Optional.empty();
        LocalDate today = today();
        forgetYesterday(today);
        DemoPaper known = papers.get(wkn);
        if (known != null) return Optional.of(known);
        int end = end(kind, code, today);
        if (end < 0 || issued(kind, end).isAfter(today) || !offers(issuer, base, kind, level, end)) return Optional.empty();
        DemoPaper made = make(wkn, issuer, base, kind, level, end);
        // Only products somebody holds on to are asked for by their key; a search makes its own.
        if (papers.size() > 400) papers.clear();
        papers.put(wkn, made);
        return Optional.of(made);
    }

    private DemoPaper make(String wkn, Issuer issuer, Base base, Kind kind, int level, int end) {
        LocalDate last = kind.dated() ? quarterDay(end) : null;
        return new DemoPaper(ID + wkn, wkn, issuer, base, grid(base, issued(kind, end)), kind, level, issued(kind, end), last, course(base), market);
    }

    /**
     * What the last character of a WKN means today: the quarter a product ends in, from three
     * years back to five years ahead, or the newest month a knock-out product may have been issued
     * in. The characters repeat after some years.
     */
    private static int end(Kind kind, int code, LocalDate today) {
        if (!kind.dated() && !kind.type.hasBarrier()) return code;
        int latest = kind.dated() ? quarter(today) + LONGEST : month(today);
        return latest - Math.floorMod(latest - code, DIGITS.length());
    }

    private static char code(int end) {
        return DIGITS.charAt(Math.floorMod(end, DIGITS.length()));
    }

    /** The day a product came to the market; the oldest ones on the first day of the demo market. */
    private static LocalDate issued(Kind kind, int end) {
        LocalDate day = kind.dated() ? quarterStart(end - kind.quarters) : START.plusMonths(end);
        return day.isBefore(START) ? START : day;
    }

    /**
     * The levels of products issued in the quarter of a day. They stay the same as long as the
     * price stays near them; for a share that has risen or fallen a lot since, issuers bring
     * products with new ones.
     */
    private Grid grid(Base base, LocalDate issued) {
        return base.grids.computeIfAbsent(quarter(issued), quarter -> {
            if (!base.steady) return Grid.around(base.usual);
            Course course = course(base);
            double then = course.prices()[Math.max(0, course.at(quarterStart(quarter)))][0];
            long cells = Math.round(Math.log(then / base.usual) / Math.log(1.25));
            return Grid.around(cells == 0 ? base.usual : Double.parseDouble(String.format(Locale.ROOT, "%.3g", base.usual * Math.pow(1.25, cells))));
        });
    }

    /** The products of the shared fixtures, whose dates and prices follow the running clock here. */
    private Optional<Product> fixture(String key) {
        Instrument instrument = switch (key) {
            case "DEMO-DC1", "DEMO01" -> DemoMarket.PRODUCT;
            case "DEMO-DC2", "DEMO02" -> DemoMarket.SECOND_PRODUCT;
            case "DEMO-DCUSD", "DEMO03" -> DemoMarket.USD_PRODUCT;
            case "DEMO-TL1", "DEMO04" -> DemoMarket.TURBO;
            case "DEMO-OC1", "DEMO06" -> LAST_WEEKS;
            default -> null;
        };
        if (instrument == null) return Optional.empty();
        LocalDate today = today();
        forgetYesterday(today);
        return Optional.of(papers.computeIfAbsent(instrument.id(), id -> {
            if (instrument == LAST_WEEKS) {
                Base base = bases.stream().filter(each -> each.instrument.id().equals("DEMO-C")).findFirst().orElseThrow();
                LocalDate last = today.plusDays(LAST_DAYS).with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
                return DemoPaper.lastWeeks(instrument, base, Grid.around(base.usual), last, START, course(base), market);
            }
            boolean dollar = instrument == DemoMarket.USD_PRODUCT;
            Base base = bases.stream().filter(each -> each.instrument.id().equals(dollar ? "DEMO-US" : "DEMO-A")).findFirst().orElseThrow();
            LocalDate last = instrument == DemoMarket.TURBO ? null : DemoProductSheets.valuationDay(clock);
            return DemoPaper.fixture(instrument, base, Grid.around(base.usual), last, START, course(base), market);
        }));
    }

    /**
     * A product of a type close to the current price of an underlying which still runs for at least
     * half a year, for whoever needs a good example of it, e.g. the demo's depot. It is the same
     * all day long; later days may have another one.
     *
     * @param underlying id, WKN or ISIN of a share, an index or a basket
     */
    public Optional<Instrument> example(String underlying, ProductType type) {
        Optional<Base> base = underlying(underlying);
        if (base.isEmpty()) return Optional.empty();
        LocalDate soonest = today().plusMonths(6);
        double price = course(base.get()).prices()[course(base.get()).prices().length - 1][3];
        List<DemoPaper> papers = new ArrayList<>();
        for (Kind kind : Kind.values()) if (kind.type == type) papers.addAll(offered(base.get(), kind));
        return papers.stream().filter(paper -> paper.issuer == Issuer.PARTNER && (paper.terms.valuationDate() == null || paper.terms.valuationDate().isAfter(soonest)))
                .min(java.util.Comparator.comparingDouble((DemoPaper paper) -> paper.remoteness(price))
                        .thenComparing(paper -> paper.terms.valuationDate() == null ? LocalDate.MAX : paper.terms.valuationDate())
                        .thenComparing(paper -> paper.instrument().wkn()))
                .map(DemoPaper::instrument);
    }

    private void forgetYesterday(LocalDate today) {
        if (today.equals(papersOf)) return;
        papers.clear();
        papersOf = today;
    }

    // ── Listing them ────────────────────────────────────────────

    List<Base> underlyings() {
        return bases;
    }

    /** The underlying an option of the search names: by WKN, ISIN or id. */
    Optional<Base> underlying(String key) {
        return bases.stream().filter(base -> key.equalsIgnoreCase(base.instrument.wkn()) || key.equalsIgnoreCase(base.instrument.isin())
                || key.equalsIgnoreCase(base.instrument.id())).findFirst();
    }

    /** Everything of one kind that can be bought on an underlying today. */
    List<DemoPaper> offered(Base base, Kind kind) {
        LocalDate today = today();
        Course course = course(base);
        double now = course.prices()[course.prices().length - 1][3];
        List<DemoPaper> offered = new ArrayList<>();
        for (int level = 0; level < DIGITS.length(); level++) {
            for (int end : ends(base, kind, level, today, course)) {
                for (Issuer issuer : Issuer.values()) {
                    if (!offers(issuer, base, kind, level, end)) continue;
                    DemoPaper paper = make(issuer.codes.get(base.page) + base.letter + kind.letter + DIGITS.charAt(level) + code(end),
                            issuer, base, kind, level, end);
                    if (paper.ended(today) || kind.type.hasBarrier() && paper.outOfPlay(now)) continue;
                    offered.add(paper);
                }
            }
        }
        return offered;
    }

    /** The quarters products of a kind end in, or the months products without an end were issued in. */
    private int[] ends(Base base, Kind kind, int level, LocalDate today, Course course) {
        if (kind.dated()) {
            int now = quarter(today);
            return java.util.stream.IntStream.rangeClosed(Math.max(0, now), now + LONGEST)
                    .filter(end -> quarterDay(end).isAfter(today.plusDays(3)))
                    .filter(end -> end - kind.quarters <= now && end - kind.quarters > now - kind.offered).toArray();
        }
        if (!kind.type.hasBarrier()) return new int[] {0};
        // A knock-out product lives until its barrier is touched. Of those with the same levels the oldest one still alive is on offer.
        int thisMonth = month(today);
        List<Integer> months = new ArrayList<>();
        for (int from = Math.max(0, thisMonth - DIGITS.length() + 1), to; from <= thisMonth; from = to + 1) {
            Grid grid = grid(base, START.plusMonths(from));
            to = from;
            while (to < thisMonth && grid(base, START.plusMonths(to + 1)).equals(grid)) to++;
            LocalDate touched = course.lastTouch(DemoPaper.barrier(grid, kind, level), kind.type == ProductType.TURBO_LONG);
            int issued = touched == null ? from : Math.max(from, month(touched) + 1);
            if (issued <= to) months.add(issued);
        }
        return months.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Whether an issuer has this product at all; the answer never changes. */
    private boolean offers(Issuer issuer, Base base, Kind kind, int level, int end) {
        if (base.basket() != (kind == Kind.BASKET) || !base.index() && kind == Kind.INDEX) return false;
        if (base.index() && (kind == Kind.CONVERTIBLE || kind == Kind.CONVERTIBLE_PROTECT)) return false;
        if (kind.dependsOnTheWay() && !base.steady) return false;
        if (kind == Kind.INDEX || kind == Kind.BASKET) return level == 0 && end == 0;
        if (kind.factor()) return level < DemoPaper.FACTORS.length && end == 0 && (level + issuer.ordinal()) % issuer.every == 0;
        if (kind == Kind.EXPRESS) return level < DemoPaper.EXPRESS_BARRIERS.length && (level + end) % Issuer.values().length == issuer.ordinal();
        Grid grid = grid(base, issued(kind, end));
        double share = grid.level(level) / grid.centre();
        if (share < kind.range()[0] || share > kind.range()[1]) return false;
        // Issuers leave out strikes; most products of the long-running kinds exist once only.
        if (kind == Kind.PROTECTION || kind == Kind.PROTECTION_CAP) return (level + end) % Issuer.values().length == issuer.ordinal();
        int every = kind == Kind.DISCOUNT_CALL || kind == Kind.DISCOUNT_PUT || kind == Kind.MINI_LONG || kind == Kind.MINI_SHORT ? issuer.every * 2 : issuer.every;
        return (level + (kind.dated() ? end : 0)) % every == 0;
    }

    // ── Calendar and prices ─────────────────────────────────────

    LocalDate today() {
        return clock.instant().atZone(TradingFixtures.ZONE).toLocalDate();
    }

    static int quarter(LocalDate day) {
        return (day.getYear() - START.getYear()) * 4 + (day.getMonthValue() - 1) / 3;
    }

    private static int month(LocalDate day) {
        return (day.getYear() - START.getYear()) * 12 + day.getMonthValue() - 1;
    }

    private static LocalDate quarterStart(int quarter) {
        return START.plusMonths(quarter * 3L);
    }

    /** The third Friday of the last month of a quarter, the day most listed options end on. */
    static LocalDate quarterDay(int quarter) {
        return quarterStart(quarter).plusMonths(2).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.FRIDAY));
    }

    Course course(Base base) {
        LocalDate today = today();
        Course known = base.course;
        if (known != null && known.today().equals(today)) return known;
        Map<LocalDate, double[]> days = market.course(base.parts);
        Course course = new Course(today, days.keySet().toArray(new LocalDate[0]), days.values().toArray(new double[0][]));
        base.course = course;
        return course;
    }

    /** The price of an underlying at this moment. */
    double price(Base base) {
        return market.level(base.parts, clock.instant());
    }

    /** Bid and ask of a product around its middle price, as its venues show them now. */
    java.math.BigDecimal[] bidAsk(DemoPaper paper, double middle) {
        return DemoMarket.bidAsk(middle, market.halfSpread(paper, middle, clock.instant()));
    }

    /** The trading day that price belongs to: in the morning here it is still yesterday in New York. */
    LocalDate day(Base base) {
        return market.tradingDay(base.parts, clock.instant());
    }

    /** An index or a basket: worth the sum of its parts, and not for sale itself. */
    private record Sum(Instrument instrument, Map<String, Double> parts) implements Product {
        @Override public LocalDate since() {
            return START;
        }

        @Override public double[] prices(double[] underlying, LocalDate day) {
            return underlying.clone();
        }

        @Override public double halfSpread(double price) {
            return -1;
        }
    }
}
