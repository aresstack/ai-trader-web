package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.domain.context.RateQuote;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The daily par yield curve of US government bonds from the US Treasury's own data feed: what the market pays
 * the United States for one month up to thirty years. Public, without a key.
 */
public final class TreasuryYields implements InterestRatesPort {
    public static final String HOST = "home.treasury.gov";
    static final String ADDRESS = "https://" + HOST + "/resource-center/data-chart-center/interest-rates/pages/xml"
            + "?data=daily_treasury_yield_curve&field_tdr_date_value_month=";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");
    /** A month has no page before the yields of its first working day are out; so many days that takes at most. */
    private static final int WITHOUT_PAGE = 7;
    /** Element of the feed, id and name, in the order shown. */
    private static final Map<String, String[]> MATURITIES = new LinkedHashMap<>();

    static {
        MATURITIES.put("BC_1MONTH", new String[] {"UST1M", "US-Staatsanleihen 1 Monat"});
        MATURITIES.put("BC_3MONTH", new String[] {"UST3M", "US-Staatsanleihen 3 Monate"});
        MATURITIES.put("BC_6MONTH", new String[] {"UST6M", "US-Staatsanleihen 6 Monate"});
        MATURITIES.put("BC_1YEAR", new String[] {"UST1Y", "US-Staatsanleihen 1 Jahr"});
        MATURITIES.put("BC_2YEAR", new String[] {"UST2Y", "US-Staatsanleihen 2 Jahre"});
        MATURITIES.put("BC_5YEAR", new String[] {"UST5Y", "US-Staatsanleihen 5 Jahre"});
        MATURITIES.put("BC_10YEAR", new String[] {"UST10Y", "US-Staatsanleihen 10 Jahre"});
        MATURITIES.put("BC_30YEAR", new String[] {"UST30Y", "US-Staatsanleihen 30 Jahre"});
    }

    private final ContextHttp.Transport transport;
    private final Clock clock;

    public TreasuryYields(ContextHttp.Transport transport, Clock clock) {
        this.transport = transport;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override public String provider() {
        return "us-treasury";
    }

    @Override public String label() {
        return "Renditen US-Staatsanleihen (US-Finanzministerium)";
    }

    @Override public List<RateQuote> recent(int days) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        YearMonth month = YearMonth.from(today);
        TreeMap<LocalDate, Map<String, Double>> curves = new TreeMap<>(Comparator.reverseOrder());
        // A month has about 21 published days; the first days of a month need the one before as well.
        for (int back = 0; back < 4 && curves.size() < days; back++) {
            ContextHttp.Response response = ContextHttp.ask(transport,
                    ContextHttp.Request.get(URI.create(ADDRESS + MONTH.format(month.minusMonths(back)))), "Das US-Finanzministerium");
            if (response.status() == 404 && back == 0 && today.getDayOfMonth() <= WITHOUT_PAGE) continue;
            if (response.status() != 200) throw new IllegalStateException("Das US-Finanzministerium antwortet mit Status " + response.status());
            curves.putAll(parse(response.body()));
        }
        if (curves.isEmpty()) throw new IllegalStateException("Das US-Finanzministerium hat keine Renditen geliefert");
        List<RateQuote> result = new ArrayList<>();
        for (Map.Entry<String, String[]> maturity : MATURITIES.entrySet()) {
            int count = 0;
            for (Map.Entry<LocalDate, Map<String, Double>> curve : curves.entrySet()) {
                Double value = curve.getValue().get(maturity.getKey());
                if (value == null) continue;
                result.add(new RateQuote(maturity.getValue()[0], maturity.getValue()[1], "Renditen US-Staatsanleihen",
                        curve.getKey(), value, ""));
                if (++count == days) break;
            }
        }
        return result;
    }

    /** Day by day the values of the feed's elements; a missing element means the Treasury published no value. */
    static Map<LocalDate, Map<String, Double>> parse(String xml) {
        Map<LocalDate, Map<String, Double>> result = new LinkedHashMap<>();
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setNamespaceAware(true);
            document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (Exception unreadable) {
            throw new IllegalStateException("Antwort des US-Finanzministeriums ist nicht lesbar");
        }
        NodeList entries = document.getElementsByTagNameNS("*", "properties");
        for (int index = 0; index < entries.getLength(); index++) {
            LocalDate day = null;
            Map<String, Double> values = new LinkedHashMap<>();
            NodeList children = entries.item(index).getChildNodes();
            for (int child = 0; child < children.getLength(); child++) {
                Node node = children.item(child);
                if (!(node instanceof Element element)) continue;
                String name = element.getLocalName();
                String text = element.getTextContent().strip();
                if (text.isEmpty()) continue;
                try {
                    if (name.equals("NEW_DATE")) day = LocalDate.parse(text.substring(0, 10));
                    else if (name.startsWith("BC_") && !name.endsWith("DISPLAY")) values.put(name, Double.parseDouble(text));
                } catch (RuntimeException unreadable) {
                    // One unreadable value does not cost the day.
                }
            }
            if (day != null && !values.isEmpty()) result.put(day, values);
        }
        return result;
    }
}
