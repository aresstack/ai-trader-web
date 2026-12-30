package com.aresstack.aitrader.adapter.comdirect.news;

import com.aresstack.aitrader.application.news.PublicNews.Headline;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One page of the public comdirect "Informer" with headlines on it: the list of a security, of a category or of
 * everything. A row is told by what it says and not by the layout around it: a link to an article and, close to it, the
 * time in the words of the site ("Heute, 06:09 Uhr", "Gestern, 15:20 Uhr", "Mo, 21.12.26 13:45 Uhr").
 *
 * @param headlines  the rows that could be read, in the order of the page
 * @param unread     links to articles whose row could not be read
 * @param next       the page with older headlines; empty on the last one
 * @param list       the list of news the page of a security links to in its tabs; empty on other pages
 * @param notation   the site's number of the quote the page shows; empty when it names none
 * @param categories the categories the page lets one choose from: name to the word for it in an address
 */
record NewsListPage(List<Headline> headlines, int unread, Optional<URI> next, Optional<URI> list, String notation, Map<String, String> categories) {
    private static final Pattern WHEN = Pattern.compile("(?:\\b(heute|gestern)\\b|(?:\\b(?:mo|di|mi|do|fr|sa|so)\\.?,?\\s*)?\\b(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4}|\\d{2}))"
            + "\\s*,?\\s*(?:-\\s*)?(\\d{1,2}):(\\d{2})(?:\\s*uhr\\b)?", Pattern.CASE_INSENSITIVE);
    /** The ways an address names an article, the lasting one first. */
    private static final List<Pattern> ARTICLE = List.of(Pattern.compile("CODE_ARTICLE=([0-9a-fA-F]+)"), Pattern.compile("-([0-9a-f]{12,20})-ntid-\\d+"),
            Pattern.compile("ID_NEWS=(\\d+)"), Pattern.compile("-ntid-(\\d+)"));
    private static final Pattern OFFSET = Pattern.compile("[?&]OFFSET=(\\d{1,5})");
    private static final Pattern CATEGORY = Pattern.compile("[?&]NEWS_CATEGORY=([A-Za-z0-9_]+)");
    private static final Pattern NOTATION = Pattern.compile("ID_NOTATION(?:=|'?\\s*:\\s*\\[?\\s*')(\\d+)");
    /** An address that is followed by a script: {seoLink:{raw:'/inf/…'}}. */
    private static final Pattern SCRIPTED = Pattern.compile("['\"]((?:https://www\\.comdirect\\.de)?/inf/[^'\"]+)['\"]");
    /** The list of news among the tabs of a security; the site's general news stand elsewhere. */
    private static final Pattern NEWS_TAB = Pattern.compile("/inf/(?!news)[a-z-]+/[^?]*news[^?]*");
    /** How far up from its link a row is looked for. */
    private static final int LEVELS = 7;
    /** Views of the site rather than categories. */
    private static final Set<String> VIEWS = Set.of("übersicht", "alle news", "alle", "24 stunden", "24 stunden-news", "auf einen blick");

    NewsListPage {
        headlines = List.copyOf(headlines);
    }

    /**
     * @param address where the page came from; relative links start there
     * @param now     the time "Heute" and "Gestern" are counted from
     */
    static NewsListPage read(String html, URI address, Instant now, ZoneId zone) {
        Document document = Jsoup.parse(html == null ? "" : html, address.toString());
        document.select("script, style, noscript, template, svg, img").remove();
        List<Element> links = new ArrayList<>();
        Map<Element, String> targets = new LinkedHashMap<>();
        for (Element link : document.select("a, [data-plugin*=/inf/]")) {
            String target = target(link);
            if (target.isEmpty()) continue;
            links.add(link);
            targets.put(link, target);
        }
        Map<String, Headline> rows = new LinkedHashMap<>();
        Set<String> missed = new HashSet<>();
        for (Element link : links) {
            String id = article(targets.get(link));
            if (id.isEmpty() || rows.containsKey(id)) continue;
            Headline headline = headline(link, id, targets, address, now, zone);
            if (headline == null) missed.add(id);
            else rows.put(id, headline);
        }
        missed.removeAll(rows.keySet());
        return new NewsListPage(List.copyOf(rows.values()), missed.size(), next(document, targets, address), tab(targets, address), notation(document, targets), categories(document, targets));
    }

    /** Where a link leads: its own address, or the one a script follows. */
    private static String target(Element link) {
        String address = link.attr("href").strip();
        if (!address.isEmpty() && !address.startsWith("#") && !address.toLowerCase(Locale.ROOT).startsWith("javascript:")) return address;
        Matcher scripted = SCRIPTED.matcher(link.attr("data-plugin"));
        return scripted.find() ? scripted.group(1) : "";
    }

    static String article(String address) {
        for (Pattern pattern : ARTICLE) {
            Matcher matcher = pattern.matcher(address);
            if (matcher.find()) return matcher.group(1).toLowerCase(Locale.ROOT);
        }
        return "";
    }

    private static Headline headline(Element link, String id, Map<Element, String> targets, URI address, Instant now, ZoneId zone) {
        Element row = link;
        for (int level = 0; row != null && level < LEVELS; level++, row = row.parent()) {
            if (level > 0 && holdsAnother(row, id, targets)) return null;
            Matcher when = WHEN.matcher(text(row));
            if (!when.find()) continue;
            Instant time = time(when, now, zone);
            String title = title(row, id, targets);
            if (time == null || title.isEmpty()) return null;
            return new Headline(id, title, time, clean(address.resolve(targets.get(link).replace(" ", "%20"))).toString());
        }
        return null;
    }

    private static boolean holdsAnother(Element row, String id, Map<Element, String> targets) {
        for (Element link : row.select("a, [data-plugin]")) {
            String other = targets.containsKey(link) ? article(targets.get(link)) : "";
            if (!other.isEmpty() && !other.equals(id)) return true;
        }
        return false;
    }

    /** The longest text a link to the article carries; a headline the page cut short is not taken, because it would not be found again elsewhere. */
    private static String title(Element row, String id, Map<Element, String> targets) {
        String best = "";
        List<Element> candidates = new ArrayList<>(row.select("a, [data-plugin]"));
        for (Element link : candidates) {
            if (!targets.containsKey(link) || !article(targets.get(link)).equals(id)) continue;
            for (String text : List.of(link.attr("title"), text(link))) {
                String said = WHEN.matcher(text.replace('\u00a0', ' ')).replaceAll("").strip();
                if (!cut(said) && said.length() > best.length()) best = said;
            }
        }
        return best.length() < 4 ? "" : best;
    }

    private static boolean cut(String title) {
        return title.endsWith("..") || title.endsWith("…");
    }

    private static String text(Element element) {
        return element.text().replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
    }

    private static Instant time(Matcher when, Instant now, ZoneId zone) {
        try {
            LocalDate today = now.atZone(zone).toLocalDate();
            LocalDate day;
            if (when.group(1) != null) {
                day = when.group(1).equalsIgnoreCase("heute") ? today : today.minusDays(1);
            } else {
                int year = Integer.parseInt(when.group(4));
                day = LocalDate.of(year < 100 ? 2000 + year : year, Integer.parseInt(when.group(3)), Integer.parseInt(when.group(2)));
            }
            return day.atTime(LocalTime.of(Integer.parseInt(when.group(5)), Integer.parseInt(when.group(6)))).atZone(zone).toInstant();
        } catch (DateTimeException impossible) {
            return null;
        }
    }

    /** The page after this one, as the page itself names it; pages are counted from 0. */
    private static Optional<URI> next(Document document, Map<Element, String> targets, URI address) {
        int here = offset(address.toString());
        Element named = document.selectFirst("link[rel=next][href], a[rel=next][href]");
        if (named != null) return Optional.of(clean(address.resolve(named.attr("href"))));
        String best = null;
        for (String target : targets.values()) {
            int offset = offset(target);
            if (offset > here && article(target).isEmpty() && (best == null || offset < offset(best))) best = target;
        }
        return best == null ? Optional.empty() : Optional.of(clean(address.resolve(best)));
    }

    private static int offset(String address) {
        Matcher offset = OFFSET.matcher(address);
        return offset.find() ? Integer.parseInt(offset.group(1)) : 0;
    }

    private static Optional<URI> tab(Map<Element, String> targets, URI address) {
        for (Map.Entry<Element, String> link : targets.entrySet()) {
            if (!article(link.getValue()).isEmpty()) continue;
            URI target = address.resolve(link.getValue().replace(" ", "%20"));
            if (target.getPath() != null && NEWS_TAB.matcher(target.getPath()).matches() && text(link.getKey()).toLowerCase(Locale.ROOT).startsWith("news")) {
                return Optional.of(clean(target));
            }
        }
        return Optional.empty();
    }

    private static String notation(Document document, Map<Element, String> targets) {
        Element selected = document.selectFirst("select[name=ID_NOTATION] option[selected]");
        if (selected != null && selected.attr("value").strip().matches("\\d+")) return selected.attr("value").strip();
        for (Element tab : document.select("[id$=Tab][data-plugin], [role=tab][data-plugin]")) {
            Matcher number = NOTATION.matcher(tab.attr("data-plugin"));
            if (number.find()) return number.group(1);
        }
        for (Map.Entry<Element, String> link : targets.entrySet()) {
            Matcher number = NOTATION.matcher(link.getValue());
            if (link.getValue().contains("/detail/") && number.find()) return number.group(1);
        }
        return "";
    }

    private static Map<String, String> categories(Document document, Map<Element, String> targets) {
        Map<String, String> categories = new LinkedHashMap<>();
        for (Element option : document.select("select[name*=CATEGORY] option[value]")) add(categories, text(option), option.attr("value"));
        for (Map.Entry<Element, String> link : targets.entrySet()) {
            Matcher category = CATEGORY.matcher(link.getValue());
            if (category.find()) add(categories, text(link.getKey()), category.group(1));
        }
        return categories;
    }

    private static void add(Map<String, String> categories, String name, String value) {
        if (name.isEmpty() || name.length() > 40 || !value.matches("[A-Za-z0-9_]+") || VIEWS.contains(name.toLowerCase(Locale.GERMAN))) return;
        categories.putIfAbsent(name, value);
    }

    /** An address without what belongs to one visit. */
    static URI clean(URI address) {
        String query = address.getRawQuery();
        if (query == null) return address;
        List<String> kept = new ArrayList<>();
        for (String part : query.split("&")) if (!part.isBlank() && !part.startsWith("SID=") && !part.startsWith("CIF_Check=")) kept.add(part);
        String text = address.toString();
        String front = text.substring(0, text.indexOf('?'));
        return URI.create(kept.isEmpty() ? front : front + "?" + String.join("&", kept));
    }
}
