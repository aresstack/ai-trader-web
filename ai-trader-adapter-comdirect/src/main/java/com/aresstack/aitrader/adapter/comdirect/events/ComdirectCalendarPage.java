package com.aresstack.aitrader.adapter.comdirect.events;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One page of the public comdirect "Börsenkalender" as its rows stand in the HTML: day, company (with
 * the company number of its link), the event in the provider's words and the country. Nothing is
 * interpreted here beyond splitting the columns.
 *
 * @param content  whether this is a page of the calendar at all
 * @param title    title of the page, for telling what came instead of the calendar
 * @param rows     rows that could be read
 * @param skipped  rows whose day could not be read
 * @param nextPage whether the page links to a page after itself
 */
record ComdirectCalendarPage(Content content, String title, List<Row> rows, int skipped, boolean nextPage) {
    enum Content {
        DATES,
        /** The calendar says that it has no dates for this choice. */
        NONE,
        /** Neither dates nor that sentence: a notice, a changed page, something else. */
        OTHER
    }

    /**
     * @param companyId comdirect's number of the company, taken from the row's link; empty for rows
     *                  without a company such as economic figures
     * @param company   short name of the company as the link shows it; empty without a company
     * @param text      the event in the provider's words, e.g. "SAP SE: Bericht Geschäftsjahr 2026 (bestätigt)"
     * @param country   country column; empty when the provider shows none
     */
    record Row(LocalDate day, String companyId, String company, String text, String country) {
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Pattern DATE = Pattern.compile("(\\d{2}\\.\\d{2}\\.\\d{4})");
    private static final Pattern COMPANY = Pattern.compile("ID_COMPANY=(\\d+)");
    private static final String NO_DATES = "Keine Börsentermine gefunden";
    private static final Pattern OFFSET = Pattern.compile("OFFSET=(\\d{1,6})");

    /**
     * @param offset the page's own offset (0 for the first page); a link to a higher offset means
     *               there is a page after this one
     */
    static ComdirectCalendarPage read(String html, int offset) {
        Document document = Jsoup.parse(html == null ? "" : html);
        List<Row> rows = new ArrayList<>();
        int skipped = 0;
        for (Element row : document.select("tr:has(th[scope=row])")) {
            List<Element> cells = row.children();
            // Day, the same for narrow screens, company, event, country.
            if (cells.size() < 5) continue;
            Matcher date = DATE.matcher(cells.get(0).text());
            String text = cells.get(3).text().strip();
            if (!date.find() || text.isEmpty()) {
                skipped++;
                continue;
            }
            LocalDate day;
            try {
                day = LocalDate.parse(date.group(1), DAY);
            } catch (DateTimeParseException unreadable) {
                skipped++;
                continue;
            }
            Element link = cells.get(2).selectFirst("a");
            String id = "";
            String name = "";
            if (link != null) {
                // The address stands in data-plugin (script navigation) or in href, depending on the page.
                Matcher company = COMPANY.matcher(link.attr("data-plugin") + " " + link.attr("href"));
                if (company.find()) id = company.group(1);
                name = link.attr("title").strip();
            }
            String country = cells.get(4).text().strip();
            rows.add(new Row(day, id, name, text, country.equals("--") ? "" : country));
        }
        // The page names its successor in the head (rel=next) and links the pages below the list.
        boolean next = false;
        for (Element link : document.select("link[rel=next], a[href*=OFFSET], a[data-plugin*=OFFSET]")) {
            Matcher page = OFFSET.matcher(link.attr("href") + " " + link.attr("data-plugin"));
            while (page.find()) {
                if (Integer.parseInt(page.group(1)) > offset) next = true;
            }
        }
        Content content = !rows.isEmpty() || skipped > 0 ? Content.DATES : document.text().contains(NO_DATES) ? Content.NONE : Content.OTHER;
        return new ComdirectCalendarPage(content, document.title().strip(), rows, skipped, next);
    }
}
