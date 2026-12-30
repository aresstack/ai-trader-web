package com.aresstack.aitrader.adapter.finviz.calendar;

import java.util.List;

/** Invented calendar pages in the layout the reader expects; no row is taken from the real site. */
final class Pages {
    private Pages() {
    }

    static String page(String view, String body) {
        return "<html><head><script type=\"application/json\" data-other=\"x\">{\"unrelated\":1}</script></head><body>"
                + "<script type=\"application/json\" data-ssr-props=\"ssr-island-1\">{\"view\":\"" + view + "\",\"today\":\"2027-01-18\"," + body + "}</script>"
                + "</body></html>";
    }

    /** @param listed rows the site counts for the day, which may be more than it shows */
    static String earnings(int listed, String... items) {
        return list("earnings", listed, items);
    }

    static String dividends(int listed, String... items) {
        return list("dividends", listed, items);
    }

    private static String list(String view, int listed, String... items) {
        return page(view, "\"" + view + "\":{\"entries\":{\"items\":[" + String.join(",", items) + "],\"page\":1,\"pageSize\":50,\"totalItemsCount\":" + listed
                + ",\"totalPages\":" + (listed + 49) / 50 + "}}");
    }

    static String economic(List<String> items) {
        return page("economic", "\"economic\":{\"entries\":[" + String.join(",", items) + "]}");
    }

    static String report(String ticker, String dateTime, boolean estimate, String epsEstimate, String epsActual) {
        return report(ticker, dateTime, estimate, epsEstimate, epsActual, "null");
    }

    static String report(String ticker, String dateTime, boolean estimate, String epsEstimate, String epsActual, String reaction) {
        return "{\"ticker\":\"" + ticker + "\",\"company\":\"" + ticker + " Test Corp\",\"earningsDate\":\"" + dateTime + "\","
                + "\"isEarningDateEstimate\":" + estimate + ",\"marketCap\":1500.5,\"epsEstimate\":" + epsEstimate + ",\"epsActual\":" + epsActual
                + ",\"salesEstimate\":250.0,\"salesActual\":null,\"oneDayPriceReaction\":" + reaction + ","
                + "\"boxoverData\":{\"ticker\":\"" + ticker + "\",\"country\":\"USA\",\"company\":\"" + ticker + " Test Corp\",\"industry\":\"Testbranche\",\"marketCap\":1500.5}}";
    }

    static String exDay(String ticker, String day, String ordinary, String special) {
        return "{\"ticker\":\"" + ticker + "\",\"company\":\"" + ticker + " Test Corp\",\"exdate\":\"" + day + "\",\"ordinary\":" + ordinary
                + ",\"special\":" + special + ",\"yield\":2.1,\"boxoverData\":{\"ticker\":\"" + ticker + "\",\"industry\":\"Testbranche\",\"marketCap\":800}}";
    }

    static String release(String event, String dateTime, String reference, String actual, String previous, String forecast, boolean allDay) {
        return "{\"event\":\"" + event + "\",\"category\":\"Test\",\"date\":\"" + dateTime + "\",\"reference\":" + quoted(reference)
                + ",\"actual\":" + quoted(actual) + ",\"previous\":" + quoted(previous) + ",\"forecast\":" + quoted(forecast)
                + ",\"teforecast\":null,\"importance\":2,\"allDay\":" + allDay + "}";
    }

    private static String quoted(String text) {
        return text == null ? "null" : "\"" + text + "\"";
    }
}
