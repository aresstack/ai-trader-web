package com.aresstack.aitrader.adapter.demo.research.sectors;

import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.research.sectors.SectorGroup;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Synthetic example universe for the sector comparison and the market map: invented companies
 * with recognisably synthetic names ("Demo …"), deterministic numbers, no market data. It holds
 * the cases the views must handle: a stock clearly behind a flat industry, a stock slightly ahead
 * of a weak industry, a missing return, a missing capitalisation and two share classes of one
 * company.
 */
public final class DemoSectorBoard implements SectorBoardPort {
    public static final MarketUniverse UNIVERSE = new MarketUniverse("demo", "Demo-Universum");
    /** The stock four percent down in an industry half a percent down. */
    public static final String LAGGARD = "DHL1";
    /** The stock four percent down in an industry four and a half percent down. */
    public static final String WITH_INDUSTRY = "DSP1";
    public static final String MISSING_RETURN = "DBK4";
    public static final String MISSING_CAP = "DVS3";
    public static final String SECOND_CLASS = "DSW1B";

    private static final String[][] SECTORS = {
            {"Technologie", "Halbleiter:HL:6", "Software:SW:7", "Hardware:HW:4"},
            {"Finanzen", "Banken:BK:6", "Versicherungen:VS:4", "Vermögensverwalter:VV:3"},
            {"Gesundheit", "Pharma:PH:6", "Medizintechnik:MT:4", "Biotechnologie:BT:4"},
            {"Zyklischer Konsum", "Einzelhandel:EH:5", "Spielwaren:SP:4", "Automobile:AU:4"},
            {"Basiskonsum", "Getränke:GT:4", "Nahrungsmittel:NM:4", "Haushaltswaren:HH:3"},
            {"Industrie", "Maschinenbau:MB:5", "Luftfahrt:LF:3", "Personaldienste:PD:3"},
            {"Energie", "Öl und Gas:OG:5", "Erneuerbare:EE:3"},
            {"Kommunikation", "Medien:MD:4", "Telekommunikation:TK:3"},
            {"Versorger", "Stromversorger:SV:4"},
            {"Grundstoffe", "Chemie:CH:4", "Metalle:ME:3"},
            {"Immobilien", "Immobilienfonds:IF:4"}};

    private final Clock clock;

    public DemoSectorBoard(Clock clock) {
        this.clock = clock;
    }

    @Override public String name() {
        return "Beispieldaten";
    }

    @Override public List<MarketUniverse> universes() {
        return List.of(UNIVERSE);
    }

    @Override public SectorBoard load(MarketUniverse universe) {
        Instant now = clock.instant();
        LocalDate session = lastSession(LocalDate.ofInstant(now, ZoneId.of("America/New_York")));
        Random random = new Random(20261222L);
        List<SectorStock> stocks = new ArrayList<>();
        for (String[] sector : SECTORS) {
            double[] sectorDrift = {random.nextGaussian() * 0.6, random.nextGaussian() * 1.2, random.nextGaussian() * 2.5};
            for (int i = 1; i < sector.length; i++) {
                String[] parts = sector[i].split(":");
                String industry = parts[0];
                double[] drift = {sectorDrift[0] + random.nextGaussian() * 0.7, sectorDrift[1] + random.nextGaussian() * 1.4,
                        sectorDrift[2] + random.nextGaussian() * 2.8};
                if (industry.equals("Halbleiter")) drift[0] = 0.3;
                if (industry.equals("Spielwaren")) drift[0] = -4.6;
                int count = Integer.parseInt(parts[2]);
                for (int n = 1; n <= count; n++) {
                    String symbol = "D" + parts[1] + n;
                    BigDecimal cap = BigDecimal.valueOf(Math.round(Math.exp(2.2 + random.nextDouble() * 3.6) * 10) / 10.0)
                            .multiply(BigDecimal.valueOf(1_000_000_000L)).setScale(0, RoundingMode.HALF_UP);
                    double day = drift[0] + random.nextGaussian() * 1.1;
                    double week = drift[1] + random.nextGaussian() * 2.2;
                    double month = drift[2] + random.nextGaussian() * 4.5;
                    if (symbol.equals(LAGGARD)) day = -4.0;
                    if (symbol.equals(WITH_INDUSTRY)) day = -4.0;
                    Map<ReturnPeriod, PeriodReturn> returns = symbol.equals(MISSING_RETURN) ? Map.of()
                            : returns(day, week, month, session);
                    String company = symbol.equals("DSW1") ? "DEMO-SOFTWARE-1" : null;
                    stocks.add(new SectorStock(symbol, "Demo " + industry + " " + n, null, sector[0], industry, company,
                            symbol.equals(MISSING_CAP) ? null : cap, symbol.equals(MISSING_CAP) ? null : "USD", returns));
                    if (symbol.equals("DSW1")) {
                        stocks.add(new SectorStock(SECOND_CLASS, "Demo Software 1 (B)", null, sector[0], industry, company, cap, "USD",
                                returns(day - 0.1, week - 0.2, month + 0.1, session)));
                    }
                }
            }
        }
        List<SectorGroup> groups = new ArrayList<>();
        Map<String, String> sectorOf = new LinkedHashMap<>();
        stocks.forEach(stock -> sectorOf.putIfAbsent(stock.industry(), stock.sector()));
        for (String industry : sectorOf.keySet()) {
            List<SectorStock> members = stocks.stream().filter(stock -> stock.industry().equals(industry)).toList();
            Map<ReturnPeriod, PeriodReturn> returns = aggregate(members, session);
            // The two reference cases of the comparison: a flat and a weak industry.
            if (industry.equals("Halbleiter")) returns = with(returns, ReturnPeriod.DAY, "-0.5", session);
            if (industry.equals("Spielwaren")) returns = with(returns, ReturnPeriod.DAY, "-4.5", session);
            groups.add(new SectorGroup(GroupLevel.INDUSTRY, industry, sectorOf.get(industry), returns, cap(members), members.size()));
        }
        for (String sector : new LinkedHashSet<>(sectorOf.values())) {
            List<SectorStock> members = stocks.stream().filter(stock -> stock.sector().equals(sector)).toList();
            groups.add(new SectorGroup(GroupLevel.SECTOR, sector, null, aggregate(members, session), cap(members), members.size()));
        }
        return new SectorBoard(UNIVERSE.id(), UNIVERSE.label(), "Demo-Klassifikation (frei erfunden)", "Beispieldaten, keine Marktdaten",
                now, true, UNIVERSE.label(), "Demo-Index", aggregate(stocks, session), groups, stocks);
    }

    /** Example screener result: the rebound filter's core on the synthetic day returns (more than two percent down). */
    public static ScreenerHits hits(SectorBoard board) {
        Set<String> symbols = new LinkedHashSet<>();
        for (SectorStock stock : board.stocks()) {
            stock.performance(ReturnPeriod.DAY).filter(value -> value.percent().doubleValue() < -2).ifPresent(value -> symbols.add(stock.symbol()));
        }
        return ScreenerHits.of("Beispielprofil (Tagesverlust über 2 %)", symbols);
    }

    /** Example events: every seventh stock reports within the next days. */
    public static UpcomingEvents events(SectorBoard board) {
        Map<String, Integer> offsets = new LinkedHashMap<>();
        for (int i = 0; i < board.stocks().size(); i += 7) offsets.put(board.stocks().get(i).symbol(), i / 7 % 6);
        return (symbol, from) -> Optional.ofNullable(offsets.get(symbol)).map(offset -> new UpcomingEvents.Event(
                from.plusDays(offset), "Quartalszahlen (Beispiel)", offset % 2 == 0 ? "vorbörslich" : "nachbörslich"));
    }

    private static Map<ReturnPeriod, PeriodReturn> returns(double day, double week, double month, LocalDate session) {
        Map<ReturnPeriod, PeriodReturn> returns = new EnumMap<>(ReturnPeriod.class);
        returns.put(ReturnPeriod.DAY, value(day, session));
        returns.put(ReturnPeriod.WEEK, value(week, session));
        returns.put(ReturnPeriod.MONTH, value(month, session));
        return returns;
    }

    private static PeriodReturn value(double percent, LocalDate session) {
        return new PeriodReturn(BigDecimal.valueOf(percent).setScale(2, RoundingMode.HALF_UP), session, null, ReturnBasis.PRICE, "USD");
    }

    private static Map<ReturnPeriod, PeriodReturn> with(Map<ReturnPeriod, PeriodReturn> returns, ReturnPeriod period, String percent, LocalDate session) {
        Map<ReturnPeriod, PeriodReturn> changed = new EnumMap<>(returns);
        changed.put(period, PeriodReturn.price(percent, session));
        return changed;
    }

    private static BigDecimal cap(List<SectorStock> members) {
        Set<String> companies = new LinkedHashSet<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (SectorStock stock : members) {
            if (stock.marketCap() != null && companies.add(stock.company())) sum = sum.add(stock.marketCap());
        }
        return sum;
    }

    private static Map<ReturnPeriod, PeriodReturn> aggregate(List<SectorStock> members, LocalDate session) {
        Map<ReturnPeriod, PeriodReturn> returns = new EnumMap<>(ReturnPeriod.class);
        for (ReturnPeriod period : ReturnPeriod.values()) {
            double weights = 0;
            double sum = 0;
            Set<String> companies = new LinkedHashSet<>();
            for (SectorStock stock : members) {
                Optional<PeriodReturn> value = stock.performance(period);
                if (value.isEmpty() || stock.marketCap() == null || !companies.add(stock.company())) continue;
                weights += stock.marketCap().doubleValue();
                sum += stock.marketCap().doubleValue() * value.get().percent().doubleValue();
            }
            if (weights > 0) returns.put(period, value(sum / weights, session));
        }
        return returns;
    }

    private static LocalDate lastSession(LocalDate day) {
        LocalDate session = day.minusDays(1);
        while (session.getDayOfWeek() == DayOfWeek.SATURDAY || session.getDayOfWeek() == DayOfWeek.SUNDAY) session = session.minusDays(1);
        return session;
    }
}
