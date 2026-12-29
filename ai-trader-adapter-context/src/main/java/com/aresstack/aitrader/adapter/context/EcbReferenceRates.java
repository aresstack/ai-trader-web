package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.ReferenceFxPort;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The euro foreign exchange reference rates of the European Central Bank: one rate per currency and working
 * day, fixed around 14:15 Central European Time and published about two hours later. Public, without a key;
 * the bank states them for information only, so they stand in where no live quote is at hand and never
 * replace one.
 */
public final class EcbReferenceRates implements ReferenceFxPort {
    static final String ADDRESS = "https://" + EcbKeyRates.HOST + "/service/data/EXR/";

    private final ContextHttp.Transport transport;

    public EcbReferenceRates(ContextHttp.Transport transport) {
        this.transport = transport;
    }

    @Override public String label() {
        return "Referenzkurs der EZB";
    }

    @Override public String notice() {
        return "Quelle: Statistik der EZB. Der Referenzkurs wird einmal je Arbeitstag gegen 14:15 Uhr festgestellt.";
    }

    @Override public Rate latest(String base, String quote) {
        String from = base == null ? "" : base.strip().toUpperCase(Locale.ROOT);
        String to = quote == null ? "" : quote.strip().toUpperCase(Locale.ROOT);
        if (!from.equals("EUR") || !to.matches("[A-Z]{3}") || to.equals("EUR")) {
            throw new IllegalStateException("Die EZB veröffentlicht Referenzkurse nur für den Euro gegen eine andere Währung");
        }
        URI address = URI.create(ADDRESS + "D." + to + ".EUR.SP00.A?lastNObservations=3&format=csvdata");
        ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(address), "Die EZB");
        if (response.status() != 200) throw new IllegalStateException("Die EZB antwortet mit Status " + response.status());
        List<String[]> rows = EcbKeyRates.rows(response.body());
        return rows.stream().map(row -> rate(from, to, row)).filter(rate -> rate != null && rate.value().signum() > 0)
                .max(Comparator.comparing(Rate::day))
                .orElseThrow(() -> new IllegalStateException("Die EZB hat keinen Referenzkurs geliefert"));
    }

    private static Rate rate(String base, String quote, String[] row) {
        try {
            return new Rate(base, quote, LocalDate.parse(row[0]), new BigDecimal(row[1]));
        } catch (RuntimeException unreadable) {
            // A day without a fixed rate has an empty value.
            return null;
        }
    }
}
