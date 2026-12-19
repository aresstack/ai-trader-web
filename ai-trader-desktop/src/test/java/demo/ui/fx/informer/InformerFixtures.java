package demo.ui.fx.informer;

import com.aresstack.aitrader.application.DerivativeFinder;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Informer data for UI tests, shaped like what the readers deliver for a DAX stock, with
 * figures in the provider's German formatting. Ports answer instantly and never touch the
 * network; the store under the test's home directory holds the snapshots the views show.
 */
public final class InformerFixtures {
    public static final String ISIN = "DE0000000001";

    private InformerFixtures() {
    }

    public static SecurityFundamentals fundamentals(Instant at) {
        List<FundamentalFigure> figures = new ArrayList<>();
        figures.add(new FundamentalFigure("KGVe", "", new BigDecimal("25.198"), "", FundamentalFigure.Kind.ESTIMATE, "25,198"));
        figures.add(new FundamentalFigure("DIVe", "", new BigDecimal("1.44"), "%", FundamentalFigure.Kind.ESTIMATE, "1,44 %"));
        figures.add(new FundamentalFigure("Marktkapital.", "", new BigDecimal("211.53"), "Mrd. EUR", FundamentalFigure.Kind.CURRENT, "211,53 Mrd. EUR"));
        figures.add(new FundamentalFigure("Streubesitz", "", new BigDecimal("75.16"), "%", FundamentalFigure.Kind.CURRENT, "75,16 %"));
        String[] years = {"2025", "2024", "2023", "2022", "2021"};
        String[][] rows = {
                {"Umsatz", "36,8 Mrd.", "34,2 Mrd.", "31,2 Mrd.", "30,9 Mrd.", "27,8 Mrd."},
                {"Jahresüberschuss", "7,2 Mrd.", "3,1 Mrd.", "3,6 Mrd.", "2,3 Mrd.", "5,3 Mrd."},
                {"Ergebnisse je Aktie netto", "6,14", "2,68", "5,26", "1,95", "4,46"},
                {"Dividende Stammaktien", "2,50", "2,35", "2,20", "2,05", "1,95"},
                {"Mitarbeiter (Anzahl)", "110.650", "109.121", "107.602", "111.961", "107.415"},
                {"Eigenkapital (wirtschaftliches)", "44,6 Mrd.", "45,4 Mrd.", "43,2 Mrd.", "40,2 Mrd.", "38,9 Mrd."},
                {"Bilanzsumme", "72,7 Mrd.", "76,3 Mrd.", "70,3 Mrd.", "74,4 Mrd.", "71,2 Mrd."},
                {"Eigenkapitalquote", "62,6876", "60,5523", "62,0637", "61,1965", "62,0959"}};
        for (String[] row : rows) {
            for (int i = 0; i < years.length; i++) {
                String raw = row[i + 1];
                BigDecimal value = new BigDecimal(raw.replaceAll("[^0-9,]", "").replace(',', '.'));
                String unit = raw.contains("Mrd.") ? "Mrd. EUR" : row[0].contains("quote") ? "%" : row[0].contains("Anzahl") ? "" : "EUR";
                figures.add(new FundamentalFigure(row[0], years[i], value, unit, FundamentalFigure.Kind.HISTORICAL, raw));
            }
        }
        figures.add(new FundamentalFigure("KGV", "2026e", new BigDecimal("25.2"), "", FundamentalFigure.Kind.ESTIMATE, "25,2"));
        figures.add(new FundamentalFigure("KGV", "2027e", new BigDecimal("21.9"), "", FundamentalFigure.Kind.ESTIMATE, "21,9"));
        figures.add(new FundamentalFigure("KBV", "2026e", new BigDecimal("4.7"), "", FundamentalFigure.Kind.ESTIMATE, "4,7"));
        figures.add(new FundamentalFigure("KUV", "2026e", new BigDecimal("5.4"), "", FundamentalFigure.Kind.ESTIMATE, "5,4"));
        List<DividendRecord> dividends = new ArrayList<>();
        String[][] history = {{"2026", "2,50", ""}, {"2025", "2,35", ""}, {"2024", "2,20", "1,58"}, {"2023", "2,05", "2,13"}, {"2022", "1,95", "1,56"}};
        for (String[] entry : history) {
            dividends.add(new DividendRecord(entry[0], null, new BigDecimal(entry[1].replace(',', '.')), "EUR",
                    entry[2].isEmpty() ? null : new BigDecimal(entry[2].replace(',', '.')), ""));
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("Wertpapiertyp", "Stammaktie");
        attributes.put("Marktsegment", "Geregelter Markt");
        attributes.put("Geschäftsjahr", "31.12.");
        attributes.put("Symbol", "BSP");
        attributes.put("ISIN", ISIN);
        attributes.put("WKN", "000001");
        attributes.put("Kontakt", "Beispiel SE, Musterstraße 1, 12345 Musterstadt");
        attributes.put("Internet", "www.beispiel.example");
        CompanyProfile profile = new CompanyProfile("Beispiel SE", "Die Beispiel SE entwickelt und vertreibt Unternehmenssoftware für "
                + "mittelständische und große Unternehmen in Europa und Nordamerika. Das Unternehmen bietet Lizenzen, Cloud-Abonnements "
                + "und Beratungsleistungen an und beschäftigt Mitarbeiter an zahlreichen Standorten. Quelle: AfU Research GmbH",
                "", "Standardsoftware", "", attributes);
        return new SecurityFundamentals(ISIN, "000001", "Beispiel SE", at, "Comdirect Informer",
                "https://www.comdirect.de/inf/aktien/" + ISIN, DataAvailability.AVAILABLE, true, profile, figures, dividends,
                DataAvailability.AVAILABLE, List.of(new InfoSection("Bilanzprognose · Kennzahlen", List.of("Kennzahl", "2026e", "2027e"),
                        List.of(List.of("EBIT-Marge", "27,4", "28,1"), List.of("Dividendenrendite", "1,4 %", "1,6 %")))), null);
    }

    public static AnalystOpinions analysts(Instant at) {
        AnalystConsensus consensus = new AnalystConsensus(12, 6, 1, 19, new BigDecimal("255.50"), new BigDecimal("300"),
                new BigDecimal("190"), "EUR", LocalDate.of(2026, 12, 18), false);
        List<AnalystRating> ratings = List.of(
                new AnalystRating("Bank A", LocalDate.of(2026, 12, 18), null, "Kaufen", AnalystRating.Recommendation.HOLD, new BigDecimal("280"), "EUR", "Kursziel erhöht"),
                new AnalystRating("Bank B", LocalDate.of(2026, 12, 10), null, "Overweight", null, new BigDecimal("260"), "EUR", ""),
                new AnalystRating("Bank C", LocalDate.of(2026, 12, 2), null, "Neutral", null, new BigDecimal("210"), "EUR", ""),
                new AnalystRating("Bank D", LocalDate.of(2026, 11, 25), null, "Underweight", AnalystRating.Recommendation.HOLD, new BigDecimal("175"), "EUR", ""));
        return new AnalystOpinions(ISIN, "Beispiel SE", at, "Comdirect Informer",
                "https://www.comdirect.de/inf/aktien/detail/analyse/analystenbewertung.html?ISIN=" + ISIN, DataAvailability.AVAILABLE, true,
                consensus, ratings, List.of(), null);
    }

    /** A security information service whose store already holds today's snapshots. */
    public static SecurityInformation securityInformation(Path home) {
        JsonSecurityInfoStore store = new JsonSecurityInfoStore(home.resolve("informer"));
        store.appendFundamentals(fundamentals(Instant.now().minus(Duration.ofHours(2))));
        store.appendAnalysts(analysts(Instant.now().minus(Duration.ofHours(2))));
        SecurityInfoPort port = new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                return fundamentals(Instant.now());
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                return analysts(Instant.now());
            }

            @Override public boolean authenticated() {
                return true;
            }
        };
        return new SecurityInformation(port, store, () -> Duration.ofDays(7));
    }

    public static FinderForm form(FinderKind kind, String productType) {
        List<FinderField> fields = new ArrayList<>();
        fields.add(new FinderField("FORM_NAME", "FORM_NAME", FinderField.Type.HIDDEN, List.of(), "", "", "Fixture"));
        fields.add(new FinderField("PRESELECTION", "Vorauswahl", FinderField.Type.CHOICE, kind == FinderKind.WARRANTS
                ? List.of(new FinderOption("", "alle"), new FinderOption("CALL", "Call"), new FinderOption("PUT", "Put"))
                : List.of(new FinderOption("", "All"), new FinderOption("BULL", "Bull (steigende Kurse)"), new FinderOption("BEAR", "Bear (fallende Kurse)")),
                "", "", ""));
        fields.add(new FinderField("ID_NOTATION_UNDERLYING", "Basiswert", FinderField.Type.UNDERLYING, List.of(), "", "", ""));
        fields.add(new FinderField(kind == FinderKind.WARRANTS ? "STRIKE_ABS" : "KNOCK_OUT_ABS", kind == FinderKind.WARRANTS ? "Basispreis" : "Knock-Out",
                FinderField.Type.RANGE, List.of(), "", "", ""));
        List<FinderOption> maturities = List.of(new FinderOption("Range_NOW", "jetzt"), new FinderOption("Range_3M", "3 Monate"),
                new FinderOption("Range_1Y", "1 Jahr"), new FinderOption("Range_ENDLESS", "endlos"));
        fields.add(new FinderField("DATE_TIME_MATURITY_FROM", "Restlaufzeit von", FinderField.Type.CHOICE, maturities, "", "", "Range_NOW"));
        fields.add(new FinderField("DATE_TIME_MATURITY_TO", "Restlaufzeit bis", FinderField.Type.CHOICE, maturities, "", "", "Range_ENDLESS"));
        fields.add(new FinderField("ID_GROUP_ISSUER", "Emittent", FinderField.Type.CHOICE, List.of(new FinderOption("", "--"),
                new FinderOption("53881", "BNP Paribas"), new FinderOption("53882", "HSBC"), new FinderOption("54101", "Vontobel")), "", "", ""));
        fields.add(new FinderField("ISSUER_ACTION", "Außerbörsliche Aktion", FinderField.Type.FLAG, List.of(), "", "", ""));
        List<FinderOption> comparators = List.of(new FinderOption("gt", ">"), new FinderOption("lt", "<"), new FinderOption("eq", "="));
        fields.add(new FinderField((kind == FinderKind.WARRANTS ? "GEARING" : "GEARING_ASK") + "_VALUE", "Hebel", FinderField.Type.NUMBER, comparators, "", "Mehr Kriterien", "gt"));
        fields.add(new FinderField("SPREAD_ASK_PCT_VALUE", "Spread", FinderField.Type.NUMBER, comparators, "%", "Mehr Kriterien", "lt"));
        if (kind == FinderKind.WARRANTS) {
            fields.add(new FinderField("DELTA_VALUE", "Delta", FinderField.Type.NUMBER, comparators, "", "Mehr Kriterien", "gt"));
            fields.add(new FinderField("IMPLIED_VOLATILITY_VALUE", "Implizite Volatilität", FinderField.Type.NUMBER, comparators, "", "Mehr Kriterien", "gt"));
        }
        List<FinderOption> types = kind == FinderKind.WARRANTS ? List.of() : List.of(new FinderOption("", "Alle Zertifikate"),
                new FinderOption("HEBEL", "Hebel (Knock-Out)"), new FinderOption("DISCOUNT", "Discount"), new FinderOption("BONUS", "Bonus"));
        String resolved = kind == FinderKind.CERTIFICATES && productType.isEmpty() ? "HEBEL" : productType;
        return new FinderForm(kind, resolved, types, fields, Instant.now(), "Comdirect Informer", "https://www.comdirect.de/inf/zertifikate/finder.html");
    }

    public static FinderResultPage results(FinderQuery query) {
        List<String> columns = query.kind() == FinderKind.WARRANTS
                ? List.of("ISIN", "WKN", "Basispreis", "Bez.Verh.", "Fälligkeit", "Geld", "Brief", "Emittent", "Impl. Vola", "Omega", "Spread")
                : List.of("ISIN", "WKN", "Fälligkeit", "Knock Out", "Abstand zum K.O.", "Hebel", "Basispreis", "Spread", "Emittent", "Geld", "Brief");
        List<DerivativeHit> hits = new ArrayList<>();
        String[] issuers = {"BNP Paribas", "HSBC", "Vontobel", "Société Générale"};
        for (int i = 0; i < 20; i++) {
            Map<String, String> cells = new LinkedHashMap<>();
            String wkn = String.format("%s%04d", query.kind() == FinderKind.WARRANTS ? "PM" : "TB", 1000 + i + (query.page() - 1) * 20);
            String isin = "DE000" + wkn + "3";
            cells.put("ISIN", isin);
            cells.put("WKN", wkn);
            if (query.kind() == FinderKind.WARRANTS) {
                cells.put("Basispreis", String.format(java.util.Locale.GERMANY, "%,.2f EUR", 25_000 + i * 250.0));
                cells.put("Bez.Verh.", "100 : 1");
                cells.put("Fälligkeit", "17.12.27");
                cells.put("Geld", String.format(java.util.Locale.GERMANY, "%,.2f", 3.2 - i * 0.12));
                cells.put("Brief", String.format(java.util.Locale.GERMANY, "%,.2f", 3.22 - i * 0.12));
                cells.put("Emittent", issuers[i % issuers.length]);
                cells.put("Impl. Vola", String.format(java.util.Locale.GERMANY, "%,.2f %%", 16.3 + i * 0.1));
                cells.put("Omega", String.format(java.util.Locale.GERMANY, "%,.2f", 15.8 - i * 0.3));
                cells.put("Spread", String.format(java.util.Locale.GERMANY, "%,.2f %%", 0.5 + i * 0.05));
            } else {
                cells.put("Fälligkeit", i % 3 == 0 ? "endlos" : "19.03.27");
                cells.put("Knock Out", String.format(java.util.Locale.GERMANY, "%,.2f EUR", 150 + i * 2.5));
                cells.put("Abstand zum K.O.", String.format(java.util.Locale.GERMANY, "%,.2f %%", 19.5 - i * 0.8));
                cells.put("Hebel", String.format(java.util.Locale.GERMANY, "%,.2f", 5.1 + i * 0.7));
                cells.put("Basispreis", String.format(java.util.Locale.GERMANY, "%,.2f EUR", 150 + i * 2.5));
                cells.put("Spread", String.format(java.util.Locale.GERMANY, "%,.2f %%", 0.8 + i * 0.05));
                cells.put("Emittent", issuers[i % issuers.length]);
                cells.put("Geld", String.format(java.util.Locale.GERMANY, "%,.2f", 3.7 - i * 0.1));
                cells.put("Brief", String.format(java.util.Locale.GERMANY, "%,.2f", 3.72 - i * 0.1));
            }
            hits.add(new DerivativeHit(wkn, isin, "", "https://www.comdirect.de/inf/" + (query.kind() == FinderKind.WARRANTS ? "optionsscheine/" : "zertifikate/") + isin, cells));
        }
        Map<String, String> sortKeys = Map.of("ISIN", "ISIN", "WKN", "NSIN", "Fälligkeit", "DATETIME_MATURITY", "Hebel", "GEARING_ASK", "Basispreis", "STRIKE_ABS");
        String summary = (query.kind() == FinderKind.WARRANTS ? "607 Treffer · Typ: Call | Basiswert: Beispiel SE (Aktuell: 187,36 EUR | 18.12.26 17:50 | Xetra) | Emittent(en): BNP Paribas"
                : "ca. 6.000 Treffer · Ausprägung: Hebel | Vorauswahl: Bull (steigende Kurse) | Basiswert: Beispiel SE Inhaber-Aktien o.N.");
        return new FinderResultPage(query, columns, sortKeys, summary, hits, query.page(), query.kind() == FinderKind.WARRANTS ? 31 : 300,
                query.kind() == FinderKind.WARRANTS ? 607 : 6000, Instant.now(), "Comdirect Informer", "https://www.comdirect.de/inf/optionsscheine/selector/trefferliste.html", null);
    }

    private static final java.util.concurrent.atomic.AtomicInteger SEARCHES = new java.util.concurrent.atomic.AtomicInteger();

    /** How many searches reached the fixture provider. */
    public static int searchCount() {
        return SEARCHES.get();
    }

    public static DerivativeFinder derivativeFinder() {
        return new DerivativeFinder(new DerivativeFinderPort() {
            @Override public FinderForm form(FinderKind kind, String productType) {
                return InformerFixtures.form(kind, productType);
            }

            @Override public FinderResultPage search(FinderQuery query) {
                SEARCHES.incrementAndGet();
                return results(query);
            }

            @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
                return List.of(new FinderOption("163500", "BEISPIEL SE"));
            }
        });
    }
}
