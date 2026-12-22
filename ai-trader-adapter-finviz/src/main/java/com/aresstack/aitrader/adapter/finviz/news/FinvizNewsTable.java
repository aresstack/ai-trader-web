package com.aresstack.aitrader.adapter.finviz.news;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsUrls;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Finviz news list the user copied in the browser. The clipboard's HTML keeps the links to
 * the publishers, which plain text loses. Every link to an article becomes one item; its row gives
 * time, publisher and the ticker symbols Finviz attached. Nothing is fetched here.
 */
public final class FinvizNewsTable {
    public static final String PROVIDER = "finviz";
    private static final Pattern PUBLISHER = Pattern.compile("\\(([^()]{2,60})\\)\\s*$");
    private static final Pattern TICKER_LINK = Pattern.compile("[?&]t=([A-Za-z][A-Za-z0-9.\\-]{0,9})(?:&|$)");

    private FinvizNewsTable() {
    }

    /**
     * @param html    HTML flavour of the clipboard; required
     * @param company symbol the copied list belongs to; null for the general news page
     * @param certain whether that symbol is a confirmed link of the selected instrument
     * @throws IllegalArgumentException with a readable message when nothing usable was copied
     */
    public static List<ExternalNewsItem> read(String html, String company, boolean certain, Instant now) {
        if (html == null || html.isBlank()) {
            throw new IllegalArgumentException("Die Zwischenablage enthält keine Tabelle mit Links. Bitte die Liste im Browser markieren und kopieren.");
        }
        Document document = Jsoup.parse(html);
        Map<String, ExternalNewsItem> items = new LinkedHashMap<>();
        NewsKind kind = NewsKind.NEWS;
        LocalDate carried = null;
        Element lastRow = null;
        FinvizTimes.Stamp stamp = new FinvizTimes.Stamp(null, null);
        for (Element element : document.getAllElements()) {
            String own = element.ownText().strip();
            if (own.equalsIgnoreCase("Blogs")) kind = NewsKind.BLOG;
            else if (own.equalsIgnoreCase("News")) kind = NewsKind.NEWS;
            if (!element.normalName().equals("a")) continue;
            String address = element.attr("href").strip();
            String title = element.text().strip();
            if (!article(address) || title.length() < 8) continue;
            Element row = element.closest("tr");
            if (row == null) row = element.parent();
            if (row != lastRow) {
                String rowText = row.text().replace(title, " ");
                // On the general news page a time without day is today. In a company list the day stands in an
                // earlier row; when that row was not copied, the day stays unknown instead of being guessed.
                java.time.LocalDate fallback = carried != null || company != null ? carried
                        : now.atZone(FinvizTimes.ZONE).toLocalDate();
                stamp = FinvizTimes.read(rowText, fallback, now);
                if (stamp.day() != null) carried = stamp.day();
                lastRow = row;
            }
            String rest = row.text().replace(title, " ").strip();
            Matcher named = PUBLISHER.matcher(rest);
            String publisher = named.find() ? named.group(1).strip() : host(address);
            Set<NewsLink> links = new LinkedHashSet<>();
            if (company != null && !company.isBlank()) links.add(NewsLink.company(company, certain));
            else links.add(NewsLink.market());
            // Symbols Finviz itself attached to the row are its own statement, not a guess of this application.
            for (Element other : row.select("a[href]")) {
                Matcher ticker = TICKER_LINK.matcher(other.attr("href"));
                if (finviz(other.attr("href")) && ticker.find()) {
                    String symbol = ticker.group(1).toUpperCase(Locale.ROOT);
                    if (company == null || !company.equalsIgnoreCase(symbol)) links.add(NewsLink.company(symbol, true));
                }
            }
            String key = NewsUrls.canonical(address);
            if (items.containsKey(key)) continue;
            items.put(key, new ExternalNewsItem(PROVIDER, kind, title, publisher, "en", address, stamp.instant(),
                    stamp.day(), now, new ArrayList<>(links)));
        }
        if (items.isEmpty()) {
            throw new IllegalArgumentException("In der kopierten Auswahl wurden keine Meldungen mit Link gefunden.");
        }
        return List.copyOf(items.values());
    }

    /** Links to publishers and to articles Finviz hosts itself; navigation inside Finviz is skipped. */
    private static boolean article(String address) {
        if (!address.startsWith("http://") && !address.startsWith("https://")) return false;
        if (!finviz(address)) return true;
        try {
            String path = URI.create(address).getPath();
            return path != null && path.startsWith("/news/") && path.length() > "/news/".length();
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static boolean finviz(String address) {
        String host = host(address);
        return host.equals("finviz.com") || host.endsWith(".finviz.com") || (!address.startsWith("http") && !address.isBlank());
    }

    private static String host(String address) {
        try {
            String host = URI.create(address).getHost();
            if (host == null) return "";
            host = host.toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (IllegalArgumentException malformed) {
            return "";
        }
    }
}
