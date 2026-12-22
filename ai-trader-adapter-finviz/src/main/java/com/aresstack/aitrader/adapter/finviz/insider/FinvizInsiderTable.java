package com.aresstack.aitrader.adapter.finviz.insider;

import com.aresstack.aitrader.adapter.finviz.news.FinvizTimes;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the insider table the user copied from a Finviz page. Columns are found by their heading.
 * The clipboard's HTML keeps the link to the original SEC report; from plain text the lines are
 * read without it. Nothing is fetched here.
 */
public final class FinvizInsiderTable {
    public static final String PROVIDER = "finviz";
    private static final Pattern ACCESSION = Pattern.compile("(\\d{10})-?(\\d{2})-?(\\d{6})");

    private FinvizInsiderTable() {
    }

    /**
     * @param html   HTML flavour of the clipboard; may be null
     * @param text   plain text of the clipboard, cells separated by tabs; used when there is no HTML table
     * @param symbol symbol the table belongs to when it has no ticker column
     * @throws IllegalArgumentException with a readable message when no insider table was copied
     */
    public static List<InsiderTransaction> read(String html, String text, String symbol, Instant now) {
        List<List<String>> rows = new ArrayList<>();
        List<String> links = new ArrayList<>();
        if (html != null && !html.isBlank()) {
            for (Element row : Jsoup.parse(html).select("tr")) {
                List<String> cells = new ArrayList<>();
                String link = "";
                for (Element cell : row.select("> td, > th")) {
                    cells.add(cell.text().strip());
                    for (Element anchor : cell.select("a[href]")) {
                        if (anchor.attr("href").contains("sec.gov")) link = anchor.attr("href").strip();
                    }
                }
                if (!cells.isEmpty()) {
                    rows.add(cells);
                    links.add(link);
                }
            }
        }
        if (rows.isEmpty() && text != null) {
            for (String line : text.split("\\R")) {
                if (line.isBlank()) continue;
                List<String> cells = new ArrayList<>();
                for (String cell : line.split("\t", -1)) cells.add(cell.strip());
                rows.add(cells);
                links.add("");
            }
        }
        int header = -1;
        for (int index = 0; index < rows.size() && header < 0; index++) {
            List<String> lower = lower(rows.get(index));
            if (lower.contains("transaction") && lower.contains("relationship")) header = index;
        }
        if (header < 0) {
            throw new IllegalArgumentException("In der Zwischenablage wurde keine Insider-Tabelle gefunden (Spalten Relationship und Transaction fehlen). Bitte die Tabelle mit Kopfzeile kopieren.");
        }
        List<String> names = lower(rows.get(header));
        int ticker = names.indexOf("ticker"), owner = first(names, "owner", "insider trading"), relation = names.indexOf("relationship");
        int date = names.indexOf("date"), kind = names.indexOf("transaction"), cost = names.indexOf("cost");
        int shares = first(names, "#shares", "shares"), value = first(names, "value ($)", "value"), total = first(names, "#shares total", "shares total");
        int filed = first(names, "sec form 4", "sec form");
        if (owner < 0) throw new IllegalArgumentException("Die Insider-Tabelle hat keine Spalte mit der meldenden Person.");
        List<InsiderTransaction> result = new ArrayList<>();
        Map<String, Integer> lineOf = new HashMap<>();
        for (int index = header + 1; index < rows.size(); index++) {
            List<String> row = rows.get(index);
            if (row.size() < names.size() - 1 || cell(row, owner).isBlank() || cell(row, kind).isBlank()) continue;
            String code = cell(row, kind);
            FinvizTimes.Stamp traded = FinvizTimes.read(cell(row, date), null, now);
            FinvizTimes.Stamp reported = FinvizTimes.read(cell(row, filed), null, now);
            // Without a stated publication time the line counts as public only from the moment it was copied.
            Instant published = reported.instant() != null ? reported.instant() : now;
            String link = links.get(index);
            Matcher accession = ACCESSION.matcher(link);
            String rowSymbol = ticker >= 0 && !cell(row, ticker).isBlank() ? cell(row, ticker) : symbol;
            String filing = accession.find() ? accession.group(1) + "-" + accession.group(2) + "-" + accession.group(3)
                    : "finviz:" + Integer.toHexString((rowSymbol + "|" + cell(row, owner) + "|" + cell(row, date) + "|" + cell(row, filed)).hashCode());
            int line = lineOf.merge(filing, 1, Integer::sum);
            result.add(new InsiderTransaction(filing, line, rowSymbol, cell(row, owner), "", cell(row, relation), type(code),
                    code, number(cell(row, shares)), number(cell(row, cost)), number(cell(row, value)), "USD",
                    number(cell(row, total)), traded.day(), published, link, false, null, false));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Die Insider-Tabelle enthält keine Zeilen.");
        return result;
    }

    /** Wording of the Finviz column "Transaction"; anything else stays open. */
    static InsiderTransactionType type(String wording) {
        return switch (wording.strip().toLowerCase(Locale.ROOT)) {
            case "buy" -> InsiderTransactionType.PURCHASE;
            case "sale" -> InsiderTransactionType.SALE;
            case "proposed sale" -> InsiderTransactionType.PLANNED_SALE;
            case "option exercise" -> InsiderTransactionType.OPTION_EXERCISE;
            default -> InsiderTransactionType.UNKNOWN;
        };
    }

    private static List<String> lower(List<String> cells) {
        return cells.stream().map(cell -> cell.toLowerCase(Locale.ROOT).strip()).toList();
    }

    private static int first(List<String> names, String... candidates) {
        for (String candidate : candidates) {
            int index = names.indexOf(candidate);
            if (index >= 0) return index;
        }
        return -1;
    }

    private static String cell(List<String> row, int index) {
        return index < 0 || index >= row.size() ? "" : row.get(index);
    }

    private static BigDecimal number(String text) {
        String value = text.replace(",", "").replace("$", "").strip();
        if (value.isEmpty()) return null;
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }
}
