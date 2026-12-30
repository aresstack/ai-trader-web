package com.aresstack.aitrader.adapter.finviz.news;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Finviz as an additional news source. Two ways lead to a list:
 *
 * <ul>
 *   <li>direct: one request per list to the member's news export (Finviz Elite, "API and Exports");</li>
 *   <li>manual: the user copies the list in the browser and pastes it, see {@link FinvizNewsTable}.</li>
 * </ul>
 *
 * The free website is not fetched by the application. Without an export token every direct call
 * fails with a hint to the manual way.
 */
public final class FinvizNews implements ExternalNewsPort {
    public static final String MARKET_PAGE = "https://finviz.com/news";
    public static final String COMPANY_PAGE = "https://finviz.com/quote?t=";
    static final String NO_ACCESS = "kein automatischer Abruf ohne Finviz-Exportzugang; Liste im Browser kopieren und einfügen";
    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"), DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm:ss"),
            DateTimeFormatter.ofPattern("MM/dd/yyyy hh:mm:ss a", Locale.US), DateTimeFormatter.ISO_LOCAL_DATE_TIME);

    private final Supplier<FinvizAccess> access;
    private final FinvizHttp.Transport transport;

    public FinvizNews(Supplier<FinvizAccess> access) {
        this(access, FinvizHttp::get);
    }

    public FinvizNews(Supplier<FinvizAccess> access, FinvizHttp.Transport transport) {
        this.access = access;
        this.transport = transport;
    }

    @Override public String provider() {
        return FinvizNewsTable.PROVIDER;
    }

    @Override public String label() {
        return "Finviz";
    }

    @Override public String accessNote() {
        return access.get().available() ? "Abruf über den Finviz-Nachrichtenexport (Elite)"
                : "Ohne Finviz-Exportzugang: Liste im Browser kopieren und hier einfügen";
    }

    @Override public List<ExternalNewsItem> marketNews(Instant now) {
        List<ExternalNewsItem> items = new ArrayList<>(export("v=1", null, NewsKind.NEWS, now));
        items.addAll(export("v=2", null, NewsKind.BLOG, now));
        return items;
    }

    @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
        return export("v=3&t=" + URLEncoder.encode(symbol, StandardCharsets.UTF_8), symbol, NewsKind.NEWS, now);
    }

    private List<ExternalNewsItem> export(String query, String symbol, NewsKind kind, Instant now) {
        FinvizAccess current = access.get();
        if (!current.available()) throw SourceTrouble.waiting(SourceNeed.Kind.KEY, NO_ACCESS);
        String base = current.exportAddress().replace("/export.ashx", "/news_export.ashx");
        URI address = URI.create(base + (base.contains("?") ? "&" : "?") + query + "&auth="
                + URLEncoder.encode(current.token(), StandardCharsets.UTF_8));
        FinvizHttp.Response response;
        try {
            response = transport.get(address);
        } catch (IOException failure) {
            throw new IllegalStateException(Unreached.describe("Finviz", failure));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        }
        if (response.status() == 429) throw new IllegalStateException("Finviz meldet zu viele Anfragen.");
        if (response.status() == 401 || response.status() == 403) {
            throw SourceTrouble.refused(SourceNeed.Kind.KEY, "Finviz lehnt den Exportzugang ab. Bitte Token und Abonnement prüfen.");
        }
        if (response.status() != 200) throw new IllegalStateException("Finviz antwortet mit Status " + response.status() + ".");
        String body = response.body() == null ? "" : response.body();
        if (body.stripLeading().startsWith("<")) {
            throw SourceTrouble.refused(SourceNeed.Kind.KEY, "Finviz liefert statt des Exports eine Webseite. Bitte Token und Abonnement prüfen.");
        }
        return readExport(body, symbol, kind, now);
    }

    /** CSV with a header line; columns are found by name: title, source, date, url and optionally category and ticker. */
    static List<ExternalNewsItem> readExport(String csv, String symbol, NewsKind kind, Instant now) {
        List<List<String>> rows = new ArrayList<>();
        for (String line : csv.split("\\R")) if (!line.isBlank()) rows.add(cells(line));
        if (rows.isEmpty()) return List.of();
        List<String> header = rows.get(0).stream().map(cell -> cell.toLowerCase(Locale.ROOT).strip()).toList();
        int title = header.indexOf("title"), source = header.indexOf("source"), date = header.indexOf("date");
        int url = header.indexOf("url"), category = header.indexOf("category"), ticker = header.indexOf("ticker");
        if (title < 0 || url < 0) throw new IllegalStateException("Der Finviz-Export hat ein unbekanntes Format (Spalten Title und Url fehlen).");
        List<ExternalNewsItem> items = new ArrayList<>();
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() <= Math.max(title, url) || row.get(title).isBlank() || row.get(url).isBlank()) continue;
            Instant published = date >= 0 && date < row.size() ? time(row.get(date)) : null;
            List<NewsLink> links = new ArrayList<>();
            if (symbol != null) links.add(NewsLink.company(symbol, true));
            else links.add(NewsLink.market());
            if (ticker >= 0 && ticker < row.size()) {
                for (String other : row.get(ticker).split("[,; ]+")) {
                    if (!other.isBlank() && !other.equalsIgnoreCase(symbol)) links.add(NewsLink.company(other, true));
                }
            }
            NewsKind rowKind = category >= 0 && category < row.size() && row.get(category).toLowerCase(Locale.ROOT).contains("blog")
                    ? NewsKind.BLOG : kind;
            items.add(new ExternalNewsItem(FinvizNewsTable.PROVIDER, rowKind, row.get(title),
                    source >= 0 && source < row.size() ? row.get(source) : "", "en", row.get(url), published,
                    published == null ? null : published.atZone(FinvizTimes.ZONE).toLocalDate(), now, links));
        }
        return items;
    }

    private static Instant time(String text) {
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDateTime.parse(text.strip(), format).atZone(FinvizTimes.ZONE).toInstant();
            } catch (DateTimeParseException next) {
                // try the next notation
            }
        }
        return null;
    }

    private static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char sign = line.charAt(index);
            if (quoted) {
                if (sign == '"' && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    cell.append('"');
                    index++;
                } else if (sign == '"') quoted = false;
                else cell.append(sign);
            } else if (sign == '"') quoted = true;
            else if (sign == ',') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else cell.append(sign);
        }
        cells.add(cell.toString().strip());
        return cells;
    }
}
