package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.domain.FundamentalFigure;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds an answer of the SEC about one invented company: taxonomy, tag, unit and the filed values. */
final class Facts {
    private final Map<String, Map<String, Map<String, List<String>>>> tags = new LinkedHashMap<>();
    private String form = "10-K";
    private int year;
    private String part = "FY";
    private String filed = "";

    /** The report that the values named after it stand in. */
    Facts report(String form, int year, String part, String filed) {
        this.form = form;
        this.year = year;
        this.part = part;
        this.filed = filed;
        return this;
    }

    /** An amount in dollars over a period. */
    Facts sum(String tag, String start, String end, long value) {
        return flow(tag, "USD", start, end, String.valueOf(value), form, year, part, filed);
    }

    /** An amount in dollars per share. */
    Facts each(String tag, String start, String end, String value) {
        return flow(tag, "USD/shares", start, end, value, form, year, part, filed);
    }

    /** An amount in dollars per share that is only named by its day. */
    Facts each(String tag, String day, String value) {
        return at(tag, "USD/shares", day, value, form, year, part, filed);
    }

    /** The average number of shares. */
    Facts shares(String start, String end, long value) {
        return flow("WeightedAverageNumberOfDilutedSharesOutstanding", "shares", start, end, String.valueOf(value), form, year, part, filed);
    }

    /** A sum over a period, e.g. revenue. */
    Facts flow(String tag, String unit, String start, String end, String value, String form, int year, String part, String filed) {
        add(tag, unit, "{\"start\":\"" + start + "\",\"end\":\"" + end + "\",\"val\":" + value + rest(form, year, part, filed));
        return this;
    }

    /** A balance at a day. */
    Facts at(String tag, String unit, String day, String value, String form, int year, String part, String filed) {
        add(tag, unit, "{\"end\":\"" + day + "\",\"val\":" + value + rest(form, year, part, filed));
        return this;
    }

    /** The number of a report filed on that day. */
    static String filing(String form, String filed) {
        return filed + "-" + form;
    }

    private static String rest(String form, int year, String part, String filed) {
        return ",\"accn\":\"" + filing(form, filed) + "\",\"fy\":" + year + ",\"fp\":\"" + part + "\",\"form\":\"" + form + "\",\"filed\":\"" + filed + "\"}";
    }

    private void add(String tag, String unit, String fact) {
        String taxonomy = tag.contains(":") ? tag.substring(0, tag.indexOf(':')) : "us-gaap";
        tags.computeIfAbsent(taxonomy, key -> new LinkedHashMap<>()).computeIfAbsent(tag.substring(tag.indexOf(':') + 1), key -> new LinkedHashMap<>())
                .computeIfAbsent(unit, key -> new ArrayList<>()).add(fact);
    }

    List<FundamentalFigure> figures() {
        return new SecFigures().add(body()).figures();
    }

    String body() {
        StringBuilder text = new StringBuilder("{\"cik\":999001,\"entityName\":\"Demo Test Corp\",\"facts\":{\"srt\":{\"Unread\":{\"units\":{}}}");
        tags.forEach((taxonomy, byTag) -> {
            text.append(",\"").append(taxonomy).append("\":{");
            List<String> parts = new ArrayList<>();
            byTag.forEach((tag, units) -> {
                List<String> byUnit = new ArrayList<>();
                units.forEach((unit, facts) -> byUnit.add("\"" + unit + "\":[" + String.join(",", facts) + "]"));
                parts.add("\"" + tag + "\":{\"label\":\"x\",\"description\":\"y\",\"units\":{" + String.join(",", byUnit) + "}}");
            });
            text.append(String.join(",", parts)).append('}');
        });
        return text.append("}}").toString();
    }
}
