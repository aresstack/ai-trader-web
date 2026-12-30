package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Base;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Issuer;
import com.aresstack.aitrader.adapter.demo.app.DemoDerivatives.Kind;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * The derivative finders on the products of {@link DemoDerivatives}. They behave like the
 * provider's own: two finders, a form of its own for every type of certificate, the same names for
 * the criteria, twenty hits a page, the same columns for warrants and leverage products. A row
 * says no more about a product than the provider's row would, so whatever works on it works with
 * the real search too.
 */
public final class DemoDerivativeFinder implements DerivativeFinderPort {
    static final String SOURCE = "Demo-Daten";
    static final int PAGE_SIZE = 20;
    private static final String UNDERLYING = "ID_NOTATION_UNDERLYING";
    private static final String MORE = "Mehr Kriterien";
    private static final String LEVERAGE_TYPE = "HEBEL";
    private static final List<FinderOption> TYPES = List.of(new FinderOption("", "Alle Zertifikate"), new FinderOption(LEVERAGE_TYPE, "Hebel (Knock-Out)"),
            new FinderOption("INDEX", "Index"), new FinderOption("BASKET", "Basket"), new FinderOption("DISCOUNT", "Discount"),
            new FinderOption("AKTIENANLEIHEN", "Aktienanleihen"), new FinderOption("BANDBREITE", "Bandbreite"),
            new FinderOption("OUTPERFORMANCE", "Outperformance"), new FinderOption("EXPRESS", "Express"), new FinderOption("BONUS", "Bonus"),
            new FinderOption("KAPITALSCHUTZ", "Kapitalschutz"));
    private static final List<FinderOption> COMPARATORS = List.of(new FinderOption("gt", ">"), new FinderOption("lt", "<"), new FinderOption("eq", "="));
    private static final List<FinderOption> TERMS = List.of(new FinderOption("Range_NOW", "jetzt"), new FinderOption("Range_3M", "3 Monate"),
            new FinderOption("Range_6M", "6 Monate"), new FinderOption("Range_1Y", "1 Jahr"), new FinderOption("Range_2Y", "2 Jahre"),
            new FinderOption("Range_ENDLESS", "endlos"), new FinderOption("Range_CHOOSE_DATE", "Eigener Zeitraum"));

    /** A product with everything a search compares. */
    private record Row(DemoPaper paper, LocalDate today, double spot, BigDecimal bid, BigDecimal ask) {
        double middle() {
            return (bid.doubleValue() + ask.doubleValue()) / 2;
        }

        double spreadPercent() {
            return ask.subtract(bid).doubleValue() / ask.doubleValue() * 100;
        }

        /** How many euros of the underlying one euro in the product moves, before its delta. */
        double leverage() {
            if (paper.kind.factor()) return paper.terms.certificate().factor().doubleValue();
            return paper.terms.ratio() == null ? 1 : spot * paper.terms.ratio().doubleValue() / paper.base.perEuro / ask.doubleValue();
        }

        double omega() {
            double up = paper.price(spot * 1.005, today);
            double down = paper.price(spot * 0.995, today);
            return (up - down) / 0.01 / middle();
        }

        double years() {
            LocalDate last = paper.terms.valuationDate();
            return last == null ? Double.POSITIVE_INFINITY : ChronoUnit.DAYS.between(today, last) / 365.0;
        }

        double barrierDistance() {
            return paper.terms.barrier() == null ? Double.NaN : Math.abs(spot - paper.terms.barrier().doubleValue()) / spot * 100;
        }

        /** The price of the underlying in euros a one-to-one product stands for. */
        double wholeEuros() {
            return spot * (paper.terms.ratio() == null ? 1 : paper.terms.ratio().doubleValue()) / paper.base.perEuro;
        }

        double discountPercent() {
            return (1 - ask.doubleValue() / wholeEuros()) * 100;
        }

        /** The yearly gain when the product pays {@code amount} on its last day. */
        double yieldPercent(double amount) {
            return Double.isInfinite(years()) || years() <= 0 ? Double.NaN : (Math.pow(amount / ask.doubleValue(), 1 / Math.max(years(), 0.1)) - 1) * 100;
        }

        /** What a product with a cap, a bonus or a coupon pays when its condition holds. */
        double wanted() {
            double unit = paper.terms.ratio() == null ? 1 : paper.terms.ratio().doubleValue() / paper.base.perEuro;
            return switch (paper.kind.type) {
                case DISCOUNT_CERTIFICATE -> paper.terms.cap().doubleValue() * unit;
                case BONUS_CERTIFICATE -> paper.terms.certificate().bonusLevel().doubleValue() * unit;
                case REVERSE_BONUS_CERTIFICATE -> paper.terms.strike().subtract(paper.terms.certificate().bonusLevel()).doubleValue() * unit;
                case REVERSE_CONVERTIBLE -> 100 * (1 + paper.terms.certificate().coupon().doubleValue() * Math.max(0, years()));
                default -> Double.NaN;
            };
        }

        /** How far the product is from what most people look for: levels near the current price, knock-out barriers a tenth away, then factors. */
        double remoteness() {
            if (paper.kind.factor()) return 0.05 + paper.terms.certificate().factor().doubleValue() / 100;
            if (paper.kind.type.hasBarrier()) return Math.abs(barrierDistance() / 100 - 0.10);
            BigDecimal level = paper.terms.certificate().bonusLevel() != null ? paper.terms.certificate().bonusLevel()
                    : paper.terms.strike() != null ? paper.terms.strike() : paper.terms.cap();
            return level == null ? 0 : Math.abs(level.doubleValue() / spot - 1);
        }
    }

    /** A column of the hit list: its label, its key for sorting, what it shows and what it sorts by. */
    private record Column(String label, String key, Function<Row, String> text, Function<Row, Double> order) {
        Comparator<Row> comparator() {
            return order == null ? Comparator.comparing(text)
                    : Comparator.comparing(row -> Double.isNaN(order.apply(row)) ? Double.MAX_VALUE : order.apply(row));
        }
    }

    private static final Column ISIN = new Column("ISIN", "ISIN", row -> row.paper().instrument().isin(), null);
    private static final Column WKN = new Column("WKN", "NSIN", row -> row.paper().instrument().wkn(), null);
    private static final Column TYPE = new Column("Typ", "TYPE", row -> row.paper().kind.title, null);
    private static final Column ON = new Column("Basiswert", "NAME_UNDERLYING", row -> row.paper().base.instrument.name(), null);
    private static final Column STRIKE = level("Basispreis", "STRIKE_ABS", paper -> paper.terms.strike());
    private static final Column START = level("Startwert", "STRIKE_ABS", paper -> paper.terms.strike());
    private static final Column REVERSE = level("Reverselevel", "REVERSE_LEVEL", paper -> paper.kind == Kind.REVERSE_BONUS ? paper.terms.strike() : null);
    private static final Column CAP = level("Cap", "CAP_ABS", paper -> paper.terms.cap());
    private static final Column KNOCK_OUT = level("Knock Out", "KNOCK_OUT_ABS", paper -> paper.terms.barrier());
    private static final Column BARRIER = level("Barriere", "BARRIER_ABS", paper -> paper.terms.barrier());
    private static final Column BONUS = level("Bonuslevel", "BONUS_LEVEL", paper -> paper.terms.certificate().bonusLevel());
    private static final Column KNOCK_OUT_DISTANCE = percent("Abstand zum K.O.", "DISTANCE_KNOCK_OUT_PCT", Row::barrierDistance);
    private static final Column BARRIER_DISTANCE = percent("Abstand zur Barriere", "DISTANCE_BARRIER_PCT", Row::barrierDistance);
    private static final Column RATIO = new Column("Bez.Verh.", "RATIO", row -> row.paper().terms.ratio() == null ? ""
            : DemoPaper.plain(BigDecimal.ONE.divide(row.paper().terms.ratio(), 4, RoundingMode.HALF_UP).stripTrailingZeros()) + " : 1",
            row -> row.paper().terms.ratio() == null ? Double.NaN : -row.paper().terms.ratio().doubleValue());
    private static final Column MATURITY = new Column("Fälligkeit", "DATETIME_MATURITY", row -> row.paper().terms.valuationDate() == null ? "endlos"
            : DemoPaper.day(row.paper().terms.valuationDate()), Row::years);
    private static final Column NEXT = new Column("Nächster Bewertungstermin", "STRIKE_DATE_START", row -> row.paper().nextObservation().map(DemoPaper::day).orElse(""),
            row -> row.paper().nextObservation().map(day -> (double) day.toEpochDay()).orElse(Double.NaN));
    private static final Column BID = new Column("Geld", "BID", row -> price(row.bid()), row -> row.bid().doubleValue());
    private static final Column ASK = new Column("Brief", "ASK", row -> price(row.ask()), row -> row.ask().doubleValue());
    private static final Column SPREAD = percent("Spread", "SPREAD_ASK_PCT", Row::spreadPercent);
    private static final Column LEVERAGE = number("Hebel", "GEARING_ASK", Row::leverage);
    private static final Column OMEGA = number("Omega", "OMEGA", Row::omega);
    private static final Column VOLATILITY = percent("Impl. Vola", "IMPLIED_VOLATILITY", row -> row.paper().volatility * 100);
    private static final Column DISCOUNT = percent("Discount", "DISCOUNT_ASK_PCT", Row::discountPercent);
    private static final Column HIGHEST_YIELD = percent("Max. Rendite p.a.", "MAX_YIELD_PA_PCT", row -> row.yieldPercent(row.wanted()));
    private static final Column BONUS_YIELD = percent("Bonusrendite p.a.", "BONUS_YIELD_PA_PCT", row -> row.paper().touched != null ? Double.NaN : row.yieldPercent(row.wanted()));
    private static final Column COUPON = percent("Kupon p.a.", "COUPON", row -> row.paper().terms.certificate().coupon() == null ? Double.NaN
            : row.paper().terms.certificate().coupon().doubleValue() * 100);
    private static final Column PARTICIPATION = percent("Partizipationsrate", "PARTICIPATION_RATE_WIN", row -> row.paper().terms.certificate().participation() == null
            ? Double.NaN : row.paper().terms.certificate().participation().doubleValue() * 100);
    private static final Column PROTECTION = percent("Kapitalschutz", "CAPITAL_PROTECTION", row -> row.paper().terms.certificate().protection() == null
            ? Double.NaN : row.paper().terms.certificate().protection().doubleValue() * 100);
    private static final Column INTACT = new Column("Barriere berührt", "BARRIER_HIT", row -> row.paper().touched == null ? "nein" : "ja", null);
    private static final Column ISSUER = new Column("Emittent", "NAME_ISSUER", row -> row.paper().issuer.title, null);

    private final Clock clock;
    private final DemoDerivatives derivatives;
    private final DemoMarket market;

    public DemoDerivativeFinder(Clock clock, DemoDerivatives derivatives, DemoMarket market) {
        this.clock = clock;
        this.derivatives = derivatives;
        this.market = market;
    }

    private static Column level(String label, String key, Function<DemoPaper, BigDecimal> level) {
        return new Column(label, key, row -> row.paper().level(level.apply(row.paper())),
                row -> level.apply(row.paper()) == null ? Double.NaN : level.apply(row.paper()).doubleValue());
    }

    private static Column percent(String label, String key, Function<Row, Double> value) {
        return new Column(label, key, row -> two(value.apply(row), " %"), value);
    }

    private static Column number(String label, String key, Function<Row, Double> value) {
        return new Column(label, key, row -> two(value.apply(row), ""), value);
    }

    private static String two(double value, String unit) {
        return Double.isNaN(value) || Double.isInfinite(value) ? "" : String.format(Locale.GERMANY, "%,.2f", value) + unit;
    }

    private static String price(BigDecimal value) {
        return DemoPaper.number(value, value.scale());
    }

    // ── Form ────────────────────────────────────────────────────

    /** The certificate finder opens with the leverage products, as the provider's does. */
    @Override public FinderForm form(FinderKind kind, String productType) {
        String wanted = productType == null ? "" : productType.strip();
        String type = kind == FinderKind.WARRANTS ? "" : wanted.isEmpty() ? LEVERAGE_TYPE : wanted;
        List<FinderField> fields = new ArrayList<>();
        if (kind == FinderKind.WARRANTS) {
            fields.add(choice("PRESELECTION", "Vorauswahl", "", "", List.of(new FinderOption("", "alle"), new FinderOption("CALL", "Call"),
                    new FinderOption("PUT", "Put"), new FinderOption("DISCOUNT_CALL", "Discount-Call"), new FinderOption("DISCOUNT_PUT", "Discount-Put"))));
        } else if (type.equals(LEVERAGE_TYPE)) {
            fields.add(choice("PRESELECTION", "Vorauswahl", "", "", List.of(new FinderOption("", "alle"), new FinderOption("BULL", "Bull (steigende Kurse)"),
                    new FinderOption("BEAR", "Bear (fallende Kurse)"))));
        }
        fields.add(new FinderField(UNDERLYING, "Basiswert", FinderField.Type.UNDERLYING, List.of(), "", "", ""));
        switch (kind == FinderKind.WARRANTS ? "WARRANTS" : type) {
            case "WARRANTS" -> fields.add(range("STRIKE_ABS", "Basispreis", ""));
            case LEVERAGE_TYPE -> {
                fields.add(range("KNOCK_OUT_ABS", "Knock-Out", ""));
                fields.add(new FinderField("KNOCKOUT_EQ_STRIKE", "Knock-Out = Basispreis", FinderField.Type.FLAG, List.of(), "", "", ""));
            }
            case "DISCOUNT" -> {
                fields.add(range("CAP_ABS", "Cap", ""));
                fields.add(range("DISCOUNT_ASK_PCT", "Discount", "%"));
            }
            case "BONUS" -> {
                fields.add(range("BONUS_LEVEL", "Bonuslevel", ""));
                fields.add(range("BARRIER_ABS", "Barriere", ""));
            }
            case "EXPRESS" -> {
                fields.add(range("BARRIER_ABS", "Barriere", ""));
                fields.add(range("COUPON", "Kupon", "%"));
            }
            case "AKTIENANLEIHEN" -> {
                fields.add(range("STRIKE_ABS", "Basispreis", ""));
                fields.add(range("COUPON", "Kupon", "%"));
            }
            case "KAPITALSCHUTZ" -> fields.add(range("PARTICIPATION_RATE_WIN", "Partizipationsrate", "%"));
            case "OUTPERFORMANCE" -> {
                fields.add(range("STRIKE_ABS", "Basispreis", ""));
                fields.add(range("PARTICIPATION_RATE_WIN", "Partizipationsrate", "%"));
            }
            case "BANDBREITE" -> {
                fields.add(range("STRIKE_ABS", "Basispreis", ""));
                fields.add(range("CAP_ABS", "Cap", ""));
            }
            default -> { }
        }
        if (!type.equals("INDEX") && !type.equals("BASKET")) {
            fields.add(choice("DATE_TIME_MATURITY_FROM", "Restlaufzeit von", "", "Range_NOW", TERMS));
            fields.add(new FinderField("DATE_TIME_MATURITY_FROM_CAL", "Eigener Zeitraum von", FinderField.Type.DATE, List.of(), "", "", ""));
            fields.add(choice("DATE_TIME_MATURITY_TO", "Restlaufzeit bis", "", "Range_ENDLESS", TERMS));
            fields.add(new FinderField("DATE_TIME_MATURITY_TO_CAL", "Eigener Zeitraum bis", FinderField.Type.DATE, List.of(), "", "", ""));
        }
        List<FinderOption> issuers = new ArrayList<>(List.of(new FinderOption("", "--")));
        for (Issuer issuer : Issuer.values()) issuers.add(new FinderOption(issuer.code, issuer.title));
        fields.add(choice("ID_GROUP_ISSUER", "Emittent", "", "", issuers));
        if (kind == FinderKind.WARRANTS || type.equals(LEVERAGE_TYPE)) {
            fields.add(new FinderField(kind == FinderKind.WARRANTS ? "GEARING_VALUE" : "GEARING_ASK_VALUE", "Hebel", FinderField.Type.NUMBER, COMPARATORS, "", MORE, "gt"));
        }
        fields.add(new FinderField("SPREAD_ASK_PCT_VALUE", "Spread", FinderField.Type.NUMBER, COMPARATORS, "%", MORE, "lt"));
        if (kind == FinderKind.WARRANTS) {
            fields.add(new FinderField("IMPLIED_VOLATILITY_VALUE", "Implizite Volatilität", FinderField.Type.NUMBER, COMPARATORS, "%", MORE, "lt"));
        }
        fields.add(new FinderField("SEARCH_VALUE", "Volltextsuche", FinderField.Type.TEXT, List.of(), "", MORE, ""));
        return new FinderForm(kind, type, kind == FinderKind.WARRANTS ? List.of() : TYPES, fields, clock.instant(), SOURCE, address(kind));
    }

    private static FinderField choice(String name, String label, String group, String preset, List<FinderOption> options) {
        return new FinderField(name, label, FinderField.Type.CHOICE, options, "", group, preset);
    }

    private static FinderField range(String name, String label, String unit) {
        return new FinderField(name, label, FinderField.Type.RANGE, List.of(), unit, "", "");
    }

    private static String address(FinderKind kind) {
        return "demo://finder/" + kind.name().toLowerCase(Locale.ROOT);
    }

    // ── Search ──────────────────────────────────────────────────

    @Override public FinderResultPage search(FinderQuery query) {
        Map<String, String> values = query.values();
        LocalDate today = market.tradingDay(clock.instant());
        String chosen = text(values, UNDERLYING);
        List<Base> bases = chosen.isEmpty() ? derivatives.underlyings() : derivatives.underlying(chosen).map(List::of).orElse(List.of());
        List<Kind> kinds = kinds(query);
        List<Row> rows = new ArrayList<>();
        for (Base base : bases) {
            double spot = derivatives.price(base);
            for (Kind kind : kinds) {
                for (DemoPaper paper : derivatives.offered(base, kind)) {
                    if (!fitsTerms(paper, values, today)) continue;
                    double middle = paper.price(spot, today);
                    // Nobody offers a product that is worth next to nothing.
                    if (middle < 0.008) continue;
                    BigDecimal[] quote = DemoMarket.bidAsk(middle, paper.halfSpread(middle));
                    Row row = new Row(paper, today, spot, quote[0], quote[1]);
                    if (fitsQuote(row, values)) rows.add(row);
                }
            }
        }
        List<Column> columns = columns(query, kinds, chosen.isEmpty());
        rows.sort(order(query.sort(), columns));
        int pages = (rows.size() + PAGE_SIZE - 1) / PAGE_SIZE;
        int from = Math.min(rows.size(), (query.page() - 1) * PAGE_SIZE);
        List<DerivativeHit> hits = rows.subList(from, Math.min(rows.size(), from + PAGE_SIZE)).stream().map(row -> hit(row, columns)).toList();
        Map<String, String> sortKeys = new LinkedHashMap<>();
        for (Column column : columns) sortKeys.put(column.label(), column.key());
        return new FinderResultPage(query, columns.stream().map(Column::label).toList(), sortKeys, summary(query, rows.size(), bases, chosen), hits,
                query.page(), pages, rows.size(), clock.instant(), SOURCE, address(query.kind()), null);
    }

    private static DerivativeHit hit(Row row, List<Column> columns) {
        Map<String, String> cells = new LinkedHashMap<>();
        for (Column column : columns) cells.put(column.label(), column.text().apply(row));
        Instrument product = row.paper().instrument();
        return new DerivativeHit(product.wkn(), product.isin(), "", "demo://produkt/" + product.wkn(), cells);
    }

    private String summary(FinderQuery query, int count, List<Base> bases, String chosen) {
        String hits = String.format(Locale.GERMANY, "%,d Treffer", count);
        String type = query.kind() == FinderKind.WARRANTS ? "Optionsscheine"
                : TYPES.stream().filter(option -> option.value().equals(query.productType())).map(FinderOption::label).findFirst().orElse("Zertifikate");
        if (chosen.isEmpty() || bases.isEmpty()) return hits + " · " + type;
        Base base = bases.getFirst();
        return hits + " · " + type + " | Basiswert: " + base.instrument.name() + " (Aktuell: "
                + DemoPaper.number(BigDecimal.valueOf(derivatives.price(base)), 2) + (base.index() ? " Pkt.)" : " " + base.instrument.currency() + ")");
    }

    private static List<Kind> kinds(FinderQuery query) {
        String side = text(query.values(), "PRESELECTION");
        if (query.kind() == FinderKind.WARRANTS) {
            return switch (side) {
                case "CALL" -> List.of(Kind.CALL);
                case "PUT" -> List.of(Kind.PUT);
                case "DISCOUNT_CALL" -> List.of(Kind.DISCOUNT_CALL);
                case "DISCOUNT_PUT" -> List.of(Kind.DISCOUNT_PUT);
                default -> List.of(Kind.CALL, Kind.PUT, Kind.DISCOUNT_CALL, Kind.DISCOUNT_PUT);
            };
        }
        return switch (query.productType()) {
            case LEVERAGE_TYPE -> java.util.Arrays.stream(Kind.values()).filter(DemoDerivativeFinder::leverageCertificate)
                    .filter(kind -> side.isEmpty() || side.equals("BULL") == kind.type.gainsWhenUnderlyingRises()).toList();
            case "INDEX" -> List.of(Kind.INDEX);
            case "BASKET" -> List.of(Kind.BASKET);
            case "DISCOUNT" -> List.of(Kind.DISCOUNT);
            case "AKTIENANLEIHEN" -> List.of(Kind.CONVERTIBLE, Kind.CONVERTIBLE_PROTECT);
            case "BANDBREITE" -> List.of(Kind.RANGE);
            case "OUTPERFORMANCE" -> List.of(Kind.OUTPERFORMANCE);
            case "EXPRESS" -> List.of(Kind.EXPRESS);
            case "BONUS" -> List.of(Kind.BONUS, Kind.BONUS_CAP, Kind.BONUS_CAP_NEAR, Kind.REVERSE_BONUS);
            case "KAPITALSCHUTZ" -> List.of(Kind.PROTECTION, Kind.PROTECTION_CAP);
            default -> java.util.Arrays.stream(Kind.values()).filter(kind -> !kind.type.tariffGroup().equals("WARRANT")).toList();
        };
    }

    private static boolean leverageCertificate(Kind kind) {
        return kind.type.hasBarrier() || kind.factor();
    }

    private static List<Column> columns(FinderQuery query, List<Kind> kinds, boolean everyUnderlying) {
        List<Column> columns = new ArrayList<>(List.of(ISIN, WKN));
        boolean warrants = query.kind() == FinderKind.WARRANTS;
        if (kinds.size() > 1 && (warrants || query.productType().isEmpty())) columns.add(TYPE);
        if (everyUnderlying) columns.add(ON);
        if (warrants) {
            columns.add(STRIKE);
            if (kinds.contains(Kind.DISCOUNT_CALL) || kinds.contains(Kind.DISCOUNT_PUT)) columns.add(CAP);
            columns.addAll(List.of(RATIO, MATURITY, BID, ASK, ISSUER, VOLATILITY, OMEGA, SPREAD));
            return columns;
        }
        columns.addAll(switch (query.productType()) {
            case LEVERAGE_TYPE -> List.of(MATURITY, KNOCK_OUT, KNOCK_OUT_DISTANCE, LEVERAGE, STRIKE, SPREAD, ISSUER, BID, ASK);
            case "INDEX", "BASKET" -> List.of(RATIO, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "DISCOUNT" -> List.of(CAP, DISCOUNT, HIGHEST_YIELD, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "AKTIENANLEIHEN" -> List.of(STRIKE, BARRIER, COUPON, HIGHEST_YIELD, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "BANDBREITE" -> List.of(STRIKE, CAP, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "OUTPERFORMANCE" -> List.of(STRIKE, PARTICIPATION, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "EXPRESS" -> List.of(START, BARRIER, BARRIER_DISTANCE, COUPON, NEXT, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "BONUS" -> List.of(BONUS, BARRIER, BARRIER_DISTANCE, INTACT, CAP, REVERSE, BONUS_YIELD, MATURITY, BID, ASK, SPREAD, ISSUER);
            case "KAPITALSCHUTZ" -> List.of(PROTECTION, STRIKE, PARTICIPATION, CAP, MATURITY, BID, ASK, SPREAD, ISSUER);
            default -> List.of(MATURITY, BID, ASK, SPREAD, ISSUER);
        });
        return columns;
    }

    /** The order asked for as "KEY:ASCENDING" or "KEY:DESCENDING"; without one, what most people look for first. */
    private static Comparator<Row> order(String sort, List<Column> columns) {
        Comparator<Row> usual = Comparator.comparingDouble((Row row) -> Math.round(row.remoteness() * 50))
                .thenComparingDouble(Row::years).thenComparing(row -> row.paper().instrument().wkn());
        String[] parts = sort.split(":", 2);
        for (Column column : columns) {
            if (!column.key().equals(parts[0])) continue;
            Comparator<Row> order = column.comparator();
            return (parts.length > 1 && parts[1].startsWith("DESC") ? order.reversed() : order).thenComparing(usual);
        }
        return usual;
    }

    // ── Criteria ────────────────────────────────────────────────

    private static boolean fitsTerms(DemoPaper paper, Map<String, String> values, LocalDate today) {
        String issuer = text(values, "ID_GROUP_ISSUER");
        if (!issuer.isEmpty() && !issuer.equals(paper.issuer.code)) return false;
        if (!within(paper.terms.strike(), values, "STRIKE_ABS") || !within(paper.terms.cap(), values, "CAP_ABS")
                || !within(paper.terms.barrier(), values, "KNOCK_OUT_ABS") || !within(paper.terms.barrier(), values, "BARRIER_ABS")
                || !within(paper.terms.certificate().bonusLevel(), values, "BONUS_LEVEL") || !within(hundredfold(paper.terms.certificate().coupon()), values, "COUPON")
                || !within(hundredfold(paper.terms.certificate().participation()), values, "PARTICIPATION_RATE_WIN")) return false;
        if (text(values, "KNOCKOUT_EQ_STRIKE").equals("true") && (paper.terms.barrier() == null || paper.terms.barrier().compareTo(paper.terms.strike()) != 0)) return false;
        LocalDate last = paper.terms.valuationDate();
        LocalDate from = limit(values, "DATE_TIME_MATURITY_FROM", today);
        LocalDate to = limit(values, "DATE_TIME_MATURITY_TO", today);
        if (last == null ? to != null : from != null && last.isBefore(from) || to != null && last.isAfter(to)) return false;
        String text = text(values, "SEARCH_VALUE").toLowerCase(Locale.ROOT);
        Instrument product = paper.instrument();
        return text.isEmpty() || (product.wkn() + " " + product.isin() + " " + product.name()).toLowerCase(Locale.ROOT).contains(text);
    }

    private static boolean fitsQuote(Row row, Map<String, String> values) {
        return compares(row.leverage(), values, "GEARING") && compares(row.leverage(), values, "GEARING_ASK")
                && compares(row.spreadPercent(), values, "SPREAD_ASK_PCT") && compares(row.paper().volatility * 100, values, "IMPLIED_VOLATILITY")
                && (row.paper().kind.type != ProductType.DISCOUNT_CERTIFICATE || within(BigDecimal.valueOf(row.discountPercent()), values, "DISCOUNT_ASK_PCT"));
    }

    private static String text(Map<String, String> values, String name) {
        String value = values.get(name);
        return value == null ? "" : value.strip();
    }

    private static BigDecimal hundredfold(BigDecimal share) {
        return share == null ? null : share.movePointRight(2);
    }

    /** Whether a term lies inside a range; a product without the term fits only when nothing is asked. */
    private static boolean within(BigDecimal value, Map<String, String> values, String name) {
        BigDecimal from = number(text(values, name + FinderField.FROM));
        BigDecimal to = number(text(values, name + FinderField.TO));
        if (from == null && to == null) return true;
        return value != null && (from == null || value.compareTo(from) >= 0) && (to == null || value.compareTo(to) <= 0);
    }

    private static boolean compares(double value, Map<String, String> values, String name) {
        BigDecimal wanted = number(text(values, name + FinderField.VALUE));
        if (wanted == null) return true;
        return switch (text(values, name + FinderField.COMPARATOR)) {
            case "lt" -> value < wanted.doubleValue();
            case "eq" -> Math.abs(value - wanted.doubleValue()) < 0.5;
            default -> value > wanted.doubleValue();
        };
    }

    /** The day a choice of the term stands for; {@code null} for no limit. */
    private static LocalDate limit(Map<String, String> values, String name, LocalDate today) {
        return switch (text(values, name)) {
            case "Range_3M" -> today.plusMonths(3);
            case "Range_6M" -> today.plusMonths(6);
            case "Range_1Y" -> today.plusYears(1);
            case "Range_2Y" -> today.plusYears(2);
            case "Range_CHOOSE_DATE" -> date(text(values, name + "_CAL"));
            default -> null;
        };
    }

    private static LocalDate date(String text) {
        String[] parts = text.split("\\.");
        if (parts.length != 3) return null;
        try {
            int year = Integer.parseInt(parts[2]);
            return LocalDate.of(year < 100 ? 2000 + year : year, Integer.parseInt(parts[1]), Integer.parseInt(parts[0]));
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /** A number as it is typed in Germany. */
    private static BigDecimal number(String text) {
        if (text.isEmpty()) return null;
        String plain = text.replace("%", "").replace("EUR", "").strip();
        if (plain.contains(",")) plain = plain.replace(".", "").replace(',', '.');
        try {
            return new BigDecimal(plain);
        } catch (NumberFormatException unreadable) {
            return null;
        }
    }

    // ── Underlyings ─────────────────────────────────────────────

    /** The shares, the index and the baskets that have products; the option value is the WKN. */
    @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
        String term = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return List.of();
        List<FinderOption> options = new ArrayList<>();
        for (Base base : derivatives.underlyings()) {
            if (kind == FinderKind.WARRANTS && base.basket()) continue;
            Instrument instrument = base.instrument;
            String haystack = (instrument.name() + " " + instrument.wkn() + " " + instrument.isin() + " " + instrument.symbol() + " " + instrument.id()).toLowerCase(Locale.ROOT);
            if (haystack.contains(term)) options.add(new FinderOption(instrument.wkn(), instrument.name()));
        }
        return options;
    }
}
