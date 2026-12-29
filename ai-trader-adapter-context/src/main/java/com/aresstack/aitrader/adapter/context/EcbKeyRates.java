package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.domain.context.RateQuote;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The key interest rates of the European Central Bank from its own data service: the deposit facility rate,
 * which steers the money market of the euro area, and the main refinancing rate. Public, without a key; the
 * reuse policy of the bank's statistics allows free reuse when the source is named.
 */
public final class EcbKeyRates implements InterestRatesPort {
    public static final String HOST = "data-api.ecb.europa.eu";
    /** The rate that counts as the key rate of the euro area. */
    public static final String DEPOSIT = "ECBDFR";
    static final String ADDRESS = "https://" + HOST + "/service/data/FM/";
    /** Series of the service, id and name, in the order shown. */
    private static final Map<String, String[]> SERIES = new LinkedHashMap<>();

    static {
        SERIES.put("D.U2.EUR.4F.KR.DFR.LEV", new String[] {DEPOSIT, "Leitzins der EZB (Einlagesatz)"});
        SERIES.put("D.U2.EUR.4F.KR.MRR_FR.LEV", new String[] {"ECBMRR", "Hauptrefinanzierungssatz der EZB"});
    }

    private final ContextHttp.Transport transport;

    public EcbKeyRates(ContextHttp.Transport transport) {
        this.transport = transport;
    }

    @Override public String provider() {
        return "ecb";
    }

    @Override public String label() {
        return "Leitzinsen des Euroraums (Europäische Zentralbank)";
    }

    @Override public String notice() {
        return "Quelle: Statistik der EZB.";
    }

    @Override public List<RateQuote> recent(int days) {
        List<RateQuote> result = new ArrayList<>();
        for (Map.Entry<String, String[]> series : SERIES.entrySet()) {
            URI address = URI.create(ADDRESS + series.getKey() + "?lastNObservations=" + Math.max(1, days) + "&format=csvdata");
            ContextHttp.Response response = ContextHttp.ask(transport, ContextHttp.Request.get(address), "Die EZB");
            if (response.status() != 200) throw new IllegalStateException("Die EZB antwortet mit Status " + response.status());
            List<RateQuote> rows = parse(response.body(), series.getValue()[0], series.getValue()[1]);
            rows.sort(Comparator.comparing(RateQuote::day).reversed());
            result.addAll(rows.subList(0, Math.min(rows.size(), Math.max(1, days))));
        }
        if (result.isEmpty()) throw new IllegalStateException("Die EZB hat keine Sätze geliefert");
        return result;
    }

    static List<RateQuote> parse(String body, String id, String name) {
        List<RateQuote> result = new ArrayList<>();
        for (String[] row : rows(body)) {
            try {
                result.add(new RateQuote(id, name, "Leitzinsen Euroraum", LocalDate.parse(row[0]), Double.parseDouble(row[1]), ""));
            } catch (RuntimeException unreadable) {
                // A line without a readable day or value is left out.
            }
        }
        return result;
    }

    /**
     * The service answers with a table: one head line naming the columns, then one line per day. Day and
     * value stand before any text column, so a comma inside a quoted text further right does not shift them.
     *
     * @return day and value of every line, as written
     */
    static List<String[]> rows(String body) {
        String[] lines = body.strip().split("\\R");
        List<String> head = Arrays.asList(lines[0].split(","));
        int day = head.indexOf("TIME_PERIOD");
        int value = head.indexOf("OBS_VALUE");
        if (day < 0 || value < 0) throw new IllegalStateException("Antwort der EZB ist nicht lesbar");
        List<String[]> result = new ArrayList<>();
        for (int k = 1; k < lines.length; k++) {
            String[] cells = lines[k].split(",");
            if (cells.length > Math.max(day, value)) result.add(new String[] {cells[day].strip(), cells[value].strip()});
        }
        return result;
    }
}
