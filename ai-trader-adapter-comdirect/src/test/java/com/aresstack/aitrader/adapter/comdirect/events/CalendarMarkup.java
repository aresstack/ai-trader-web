package com.aresstack.aitrader.adapter.comdirect.events;

/**
 * Pages of the public calendar for tests. The rows are the markup as it stood on 2026-12-28, reduced to what is read. The filter has the
 * words of the real page; its field names are invented, because the reader must not depend on them.
 */
final class CalendarMarkup {
    private CalendarMarkup() {
    }

    static String company(String day, String id, String shortName, String text) {
        return company(day, id, shortName, text, "Deutschland");
    }

    static String company(String day, String id, String shortName, String text, String country) {
        return "<tr class=\"table__row\"> <td class=\"table__column\"> Do, " + day + " </td> <td class=\"visible-sm\"> Do<br>" + day
                + "<br>" + country + " </td> <th scope=\"row\" class=\"table__column\"> <a tabindex=\"0\" class=\"link\" data-plugin=\"{seoLink:{raw:'/inf/aktien/detail/uebersicht.html?ID_COMPANY="
                + id + "'}}\" title=\"" + shortName + "\"><span class=\"hidden-sm\" title=\"" + shortName + "\">" + shortName + "</span> <span title=\""
                + text + "\">" + text + "</span></a> </th> <td class=\"hidden-sm\">" + text + "</td> <td class=\"hidden-sm\">" + country + "</td> </tr>";
    }

    /** A row without a company: an economic figure or a closed exchange. */
    static String figure(String day, String text) {
        return "<tr class=\"table__row\"> <td> Mo, " + day + " </td> <td> Mo<br>" + day + "<br>-- </td> <th scope=\"row\"> <span title=\"\">--</span>"
                + " <span title=\"" + text + "\">" + text + "</span> </th> <td>" + text + "</td> <td>--</td> </tr>";
    }

    static String page(String path, int offset, int pages, String... rows) {
        StringBuilder html = new StringBuilder("<html><body><table class=\"table\"><thead><tr class=\"table__row\"><th scope=\"col\">Datum</th></tr></thead><tbody>");
        // The price ticker above the list is a table as well; its rows have no row header.
        html.append("<tr><td><a href=\"/inf/indizes/DE0008469008\">DAX</a></td></tr>");
        for (String row : rows) html.append(row);
        html.append("</tbody></table>");
        // As on the real page: the successor in a head link, the earlier pages as script links.
        if (offset + 1 < pages) {
            html.append("<link rel=\"next\" href=\"https://www.comdirect.de/inf/boersentermine/").append(path).append("?OFFSET=").append(offset + 1).append("\" />");
        }
        for (int other = 0; other < offset; other++) {
            html.append("<a data-plugin=\"{seoLink:{raw:'/inf/boersentermine/").append(path).append("?OFFSET=").append(other).append("'}}\">").append(other + 1).append("</a>");
        }
        return html.append("</body></html>").toString();
    }

    static String nothing() {
        return "<html><head><title>Börsenkalender</title></head><body>Keine Börsentermine gefunden. Bitte ändern Sie Ihre Auswahl.</body></html>";
    }

    /** The page with the filter: period, kinds of dates, a company, a country. */
    static String filter() {
        StringBuilder html = new StringBuilder("<html><head><title>Börsenkalender</title></head><body>"
                + "<form action=\"/inf/search/all.html\"><input type=\"text\" name=\"SEARCH_VALUE\" placeholder=\"Name, WKN, ISIN\"></form>"
                + "<form id=\"FORM\" name=\"FORM\" method=\"POST\" action=\"/inf/boersentermine/boersenkalender.html\">"
                + "<input type=\"hidden\" name=\"PRG_T\" value=\"/inf/boersentermine/boersenkalender.html\"><input type=\"hidden\" name=\"FORM_NAME\" value=\"CalendarForm\">"
                + "<div class=\"form-grid__row\"><span class=\"form-label__name\">Zeitraum</span>");
        String[][] spans = {{"D2", "heute und morgen"}, {"W1", "1 Woche"}, {"M1", "1 Monat"}, {"Y1", "1 Jahr"}};
        for (String[] span : spans) {
            html.append("<input type=\"radio\" name=\"SPAN\" id=\"span-").append(span[0]).append("\" value=\"").append(span[0]).append('"').append(span[0].equals("W1") ? " checked" : "")
                    .append("><label for=\"span-").append(span[0]).append("\"><span class=\"radio-button__label-container\"><span class=\"radio-button__label\">").append(span[1]).append("</span></span></label>");
        }
        html.append("<input type=\"text\" name=\"DAY_FROM\" placeholder=\"tt.mm.jjjj\"></div><div class=\"form-grid__row\"><span class=\"form-label__name\">Ereignis</span>");
        String[] kinds = {"Hauptversammlung", "Dividende", "Aufsichtsratssitzungen", "Kapitalmaßnahmen", "Ergebnisberichte", "Neuemission", "Konferenzen", "Börsenfeiertage", "Konjunkturtermine", "Sonstige"};
        for (int index = 0; index < kinds.length; index++) {
            html.append("<input type=\"checkbox\" name=\"KIND\" id=\"kind-").append(index).append("\" value=\"").append(index).append("\" checked><label for=\"kind-").append(index)
                    .append("\"><span class=\"checkbox__label-container\"><span class=\"checkbox__label\">").append(kinds[index])
                    .append("<div class=\"layer-tooltip__container\"><a>Hinweis</a></div></span></span></label>");
        }
        return html.append("</div><div class=\"form-grid__row\"><label for=\"who\" class=\"form-label\"><span class=\"form-label__name\">Unternehmen</span></label>"
                + "<input type=\"text\" id=\"who\" name=\"WHO\" placeholder=\"Name/WKN\"></div>"
                + "<div class=\"form-grid__row\"><label for=\"land\"><span class=\"form-label__name\">Land</span></label><select id=\"land\" name=\"LAND\">"
                + "<option value=\"\">alle</option><option value=\"4\">Deutschland</option><option value=\"15\">USA</option></select></div>"
                + "<button type=\"submit\">Anzeigen</button></form></body></html>").toString();
    }
}
