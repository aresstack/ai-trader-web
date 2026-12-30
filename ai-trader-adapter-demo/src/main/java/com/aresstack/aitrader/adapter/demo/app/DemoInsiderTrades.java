package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Invented insider reports for the {@link DemoCompanies}: a handful of purchases, sales and one
 * grant per company within the last three months, repeatable for a given day; those of the American
 * companies come from {@link DemoUsInsiders}. Persons and amounts are made up; a symbol that is no
 * demo company has no reports.
 */
public final class DemoInsiderTrades implements InsiderTradesPort {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String[][] PEOPLE = {
            {"Demo, Anna", "Vorstandsvorsitzende"}, {"Beispiel, Bernd", "Finanzvorstand"},
            {"Muster, Carla", "Aufsichtsrätin"}, {"Probe, David", "Vorstand Technik"}};

    private final Clock clock;

    public DemoInsiderTrades(Clock clock) {
        this.clock = clock;
    }

    /** Every demo company is known by its own symbol; anything else has none. */
    public static SymbolLookup symbols() {
        return instrument -> {
            if (instrument == null) return SymbolMatch.none("");
            return DemoCompanies.byInstrumentId(instrument.id())
                    .map(company -> new SymbolMatch(company.instrument().symbol(), true, "Symbol der Demo-Daten"))
                    .orElseGet(() -> SymbolMatch.none("Die Demo-Daten kennen für dieses Wertpapier keine Insidermeldungen."));
        };
    }

    @Override public String provider() {
        return "demo";
    }

    @Override public String label() {
        return "Demo-Daten (frei erfunden)";
    }

    @Override public String accessNote() {
        return "Erfundene Meldungen der Demo-Daten; es wird keine Behörde abgefragt.";
    }

    @Override public List<InsiderTransaction> load(String symbol, Set<String> knownFilingIds) {
        String wanted = symbol == null ? "" : symbol.strip().toUpperCase(Locale.ROOT);
        DemoCompanies.Company company = DemoCompanies.bySymbol(wanted).orElse(null);
        if (company == null) return List.of();
        DemoUsCompanies.Share american = DemoUsCompanies.byIsin(company.isin()).orElse(null);
        if (american != null) return DemoUsInsiders.of(american, clock.instant());
        // The reports of every company lie within the last three months.
        int index = DemoCompanies.everywhere().indexOf(company) % DemoCompanies.all().size();
        LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
        BigDecimal base = new BigDecimal(company.open() == null ? "100.00" : company.open());
        List<InsiderTransaction> lines = new ArrayList<>();
        for (int n = 0; n < 6; n++) {
            String[] person = PEOPLE[Math.floorMod(index + n, PEOPLE.length)];
            InsiderTransactionType type = n == 4 ? InsiderTransactionType.GRANT
                    : Math.floorMod(index + n, 3) == 0 ? InsiderTransactionType.SALE : InsiderTransactionType.PURCHASE;
            String code = type == InsiderTransactionType.GRANT ? "A" : type == InsiderTransactionType.SALE ? "S" : "P";
            LocalDate traded = today.minusDays(4L + n * 13L + index);
            BigDecimal shares = BigDecimal.valueOf(500L * (1 + Math.floorMod(index * 3 + n * 5, 8)));
            BigDecimal price = type == InsiderTransactionType.GRANT ? null
                    : base.multiply(BigDecimal.valueOf(0.94 + 0.02 * Math.floorMod(index + n, 6))).setScale(2, java.math.RoundingMode.HALF_EVEN);
            lines.add(new InsiderTransaction("DEMO-" + wanted + "-" + traded, 1, wanted, person[0], "DEMO-P" + Math.floorMod(index + n, PEOPLE.length),
                    person[1], type, code, shares, price, null, company.instrument().currency(),
                    shares.multiply(BigDecimal.valueOf(6L + n)), traded,
                    traded.plusDays(2).atTime(LocalTime.of(18, 0)).atZone(ZONE).toInstant().isAfter(clock.instant())
                            ? clock.instant() : traded.plusDays(2).atTime(LocalTime.of(18, 0)).atZone(ZONE).toInstant(),
                    "demo://insider/" + wanted + "/" + traded, false, null, false));
        }
        return lines;
    }
}
