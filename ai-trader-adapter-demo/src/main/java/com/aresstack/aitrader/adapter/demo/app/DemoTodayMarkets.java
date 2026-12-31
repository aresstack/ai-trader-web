package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.application.today.MarketSentence.Group;
import com.aresstack.aitrader.application.today.cards.MarketEntry;
import com.aresstack.aitrader.application.today.cards.MarketEntry.Hours;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * The invented markets of the start page: beside the two demo indexes that are made of companies, four more indexes,
 * oil, gold and silver with a course and trading hours of their own, and a yield. The price of a day depends on the
 * market and the date alone, never on "today".
 */
public final class DemoTodayMarkets {
    /** The id of the yield, the same as that of the real one. */
    private static final String RATE = "UST10Y";
    /** On this day every market stands near the level it was given. */
    private static final LocalDate REFERENCE = LocalDate.of(2026, 12, 30);
    private static final LocalDate START = LocalDate.of(2015, 1, 1);
    private static final ZoneId BERLIN = VenueCalendars.BERLIN;

    /**
     * @param level  where it stands on the reference day
     * @param growth of a year, as a part of the level
     * @param unrest usual distance of a day's price from the course of the weeks, as a part of the level
     */
    private record Market(String key, Instrument instrument, Group group, boolean tech, Hours hours, String unit, double level, double growth,
                          double unrest, String meaning) {
    }

    private static final List<Market> MARKETS = List.of(
            market("mdax", "Demo-Mittelwerte", "DEMOMW", "DMW", Group.EUROPE, false, Hours.XETRA, "", 28_400, 0.04, 0.005, "50 erfundene mittelgroße Unternehmen."),
            market("stoxx50", "Demo-Europa 50", "DEMOEU", "DEU", Group.EUROPE, false, Hours.XETRA, "", 5_650, 0.05, 0.004, "50 erfundene große Unternehmen aus dem Euroraum."),
            market("nasdaq100", "Demo-Technik 100", "DEMOTK", "DTK", Group.USA, true, Hours.NEW_YORK, "", 24_800, 0.12, 0.008, "100 erfundene US-Unternehmen, vor allem Technologie."),
            market("dow", "Demo-USA 30", "DEMOUD", "DUD", Group.USA, false, Hours.NEW_YORK, "", 46_300, 0.06, 0.004, "30 erfundene bekannte US-Unternehmen."),
            market("oil", "Demo-Öl", "DEMOOL", "DOL", Group.OIL, false, Hours.AROUND_THE_CLOCK, "$", 71, 0, 0.012, "Ein Fass Öl aus einer erfundenen Quelle."),
            market("gold", "Demo-Gold", "DEMOGD", "DGD", Group.GOLD, false, Hours.AROUND_THE_CLOCK, "$", 2_950, 0.08, 0.005, "Eine Feinunze Gold zu einem erfundenen Preis."),
            market("silver", "Demo-Silber", "DEMOSI", "DSI", Group.OTHER, false, Hours.AROUND_THE_CLOCK, "$", 34, 0.05, 0.010, "Eine Feinunze Silber zu einem erfundenen Preis."));

    private DemoTodayMarkets() {
    }

    private static Market market(String key, String name, String wkn, String symbol, Group group, boolean tech, Hours hours, String unit, double level,
                                 double growth, double unrest, String meaning) {
        String venue = switch (hours) {
            case XETRA -> "XETRA";
            case NEW_YORK -> DemoUsCompanies.NYSE;
            case ASIA, AROUND_THE_CLOCK -> DemoMarket.FX_VENUE;
        };
        boolean index = unit.isEmpty();
        Instrument instrument = new Instrument("DEMO-M-" + symbol, name, "Demo-Markt", index ? "PKT" : "USD", DemoCompanies.isin(wkn), wkn, BigDecimal.ONE,
                List.of(venue), symbol, index ? "Index" : "Rohstoff");
        return new Market(key, instrument, group, tech, hours, unit, level, growth, unrest, meaning);
    }

    /** Lets the demo market quote them. */
    static void listAt(DemoMarket market) {
        for (Market each : MARKETS) {
            market.list(each.instrument(), BigDecimal.valueOf(each.level()).toPlainString(), "0.02");
            market.course(each.instrument().id(), new Walk(each));
        }
    }

    /** Where one of these markets closed on a day, or on the last day before without its exchange; for funds that follow it. */
    static double close(String key, LocalDate day) {
        return StrictMath.exp(new Walk(find(key)).close(day));
    }

    /** One of these markets as an instrument, by its key. */
    static Instrument instrument(String key) {
        return find(key).instrument();
    }

    private static Market find(String key) {
        return MARKETS.stream().filter(market -> market.key().equals(key)).findFirst().orElseThrow();
    }

    /** What the card "Märkte" can show in the demo, under the keys of the real markets, so that the same ones stand there at first. */
    public static List<MarketEntry> entries() {
        List<MarketEntry> entries = new ArrayList<>();
        entries.add(new MarketEntry("dax", DemoIndexes.INSTRUMENT.name(), Group.EUROPE, false, Hours.XETRA, ids(DemoIndexes.INSTRUMENT), List.of(), "", 2, "",
                "Die zwölf erfundenen Unternehmen der Demo-Börse."));
        entries.add(new MarketEntry("sp500", DemoIndexes.US_NAME, Group.USA, false, Hours.NEW_YORK, ids(DemoIndexes.US_INSTRUMENT), List.of(), "", 2, "",
                "Sechzig erfundene US-Unternehmen."));
        for (Market each : MARKETS) {
            entries.add(new MarketEntry(each.key(), each.instrument().name(), each.group(), each.tech(), each.hours(), ids(each.instrument()), List.of(), "", 2,
                    each.unit(), each.meaning()));
        }
        // The rate all sums of the demo are converted with stands still.
        MarketEntry.all().stream().filter(entry -> entry.key().equals("eurusd")).forEach(entries::add);
        entries.add(new MarketEntry("ust10y", "Demo-Zinsen USA", Group.RATES, false, Hours.NEW_YORK, List.of(), List.of(), RATE, 2, "%",
                "Rendite einer erfundenen zehnjährigen US-Staatsanleihe."));
        return entries;
    }

    /** The demo market knows it by its id, the daily prices kept on this computer by its ISIN. */
    private static List<String> ids(Instrument instrument) {
        return List.of(instrument.id(), instrument.isin());
    }

    /** The invented yield, published for every American trading day that is over. */
    public static InterestRatesPort yields(Clock clock) {
        return new InterestRatesPort() {
            @Override public String provider() {
                return "demo-rates";
            }

            @Override public String label() {
                return "Demo-Zinsen";
            }

            @Override public List<RateQuote> recent(int days) {
                List<RateQuote> quotes = new ArrayList<>();
                TradingCalendar newYork = VenueCalendars.newYork();
                for (LocalDate day = newYork.dayOf(clock.instant()).minusDays(1); quotes.size() < days; day = day.minusDays(1)) {
                    if (!newYork.tradingDay(day)) continue;
                    double percent = 4.2 + 0.25 * wave(day, 41, 1) + 0.1 * wave(day, 13, 2) + 0.035 * gauss(RATE, day, 1);
                    quotes.add(new RateQuote(RATE, "Demo-Staatsanleihen 10 Jahre", "Demo-Zinsen", day, Math.round(percent * 100) / 100.0, ""));
                }
                return quotes;
            }
        };
    }

    private static double wave(LocalDate day, double length, double shift) {
        return StrictMath.sin(ChronoUnit.DAYS.between(START, day) / length + shift);
    }

    private static double gauss(String market, LocalDate day, int salt) {
        return new SplittableRandom(market.hashCode() * 1_000_003L + day.toEpochDay() * 31 + salt).nextGaussian();
    }

    /** The daily prices of one market. */
    private record Walk(Market market) implements DemoMarket.Course {
        private boolean trades(LocalDate day) {
            return switch (market.hours()) {
                case XETRA -> VenueCalendars.of("ETR").tradingDay(day);
                case NEW_YORK -> VenueCalendars.newYork().tradingDay(day);
                case ASIA, AROUND_THE_CLOCK -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY;
            };
        }

        /** Logarithm of the closing price: a slow rise, waves of weeks and months, and the unrest of the day. */
        private double close(LocalDate day) {
            String id = market.instrument().id();
            double shift = Math.floorMod(id.hashCode(), 628) / 100.0;
            double years = ChronoUnit.DAYS.between(REFERENCE, day) / 365.25;
            return StrictMath.log(market.level()) + years * market.growth() + 8 * market.unrest() * wave(day, 47, shift) + 3 * market.unrest() * wave(day, 9, shift)
                    + market.unrest() * gauss(id, day, 0);
        }

        @Override public List<Day> days(LocalDate from, LocalDate to) {
            List<Day> days = new ArrayList<>();
            LocalDate before = from.isBefore(START) ? START : from.minusDays(1);
            while (!trades(before)) before = before.minusDays(1);
            double last = close(before);
            for (LocalDate day = before.plusDays(1); !day.isAfter(to); day = day.plusDays(1)) {
                if (!trades(day)) continue;
                String id = market.instrument().id();
                double close = close(day);
                double open = last + 0.3 * (close - last) + 0.2 * market.unrest() * gauss(id, day, 2);
                double high = Math.max(open, close) + 0.4 * market.unrest() * Math.abs(gauss(id, day, 3));
                double low = Math.min(open, close) - 0.4 * market.unrest() * Math.abs(gauss(id, day, 4));
                days.add(new Day(day, StrictMath.exp(open), StrictMath.exp(high), StrictMath.exp(low), StrictMath.exp(close), 0));
                last = close;
            }
            return days;
        }

        @Override public ZoneId zone() {
            return market.hours() == Hours.NEW_YORK ? VenueCalendars.newYork().zone() : BERLIN;
        }

        @Override public LocalTime open() {
            return market.hours() == Hours.NEW_YORK ? LocalTime.of(9, 30) : market.hours() == Hours.XETRA ? LocalTime.of(9, 0) : LocalTime.of(0, 0);
        }

        @Override public LocalTime close() {
            return market.hours() == Hours.NEW_YORK ? LocalTime.of(16, 0) : market.hours() == Hours.XETRA ? LocalTime.of(17, 30) : LocalTime.of(23, 0);
        }
    }
}
