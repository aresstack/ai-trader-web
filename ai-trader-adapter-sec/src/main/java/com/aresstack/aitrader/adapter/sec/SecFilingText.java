package com.aresstack.aitrader.adapter.sec;

import com.aresstack.aitrader.application.context.ArticleReader;
import com.aresstack.aitrader.application.sources.NotCovered;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of a mandatory announcement, read at the SEC itself: the filed document and, because a current
 * report (8-K) usually only points to it, the attached press release (exhibit 99). These are public records;
 * nothing is read anywhere else.
 */
public final class SecFilingText implements ArticleReader {
    private static final Pattern DOCUMENT = Pattern.compile("https://www\\.sec\\.gov/Archives/edgar/data/(\\d+)/(\\d{18})/([^/?#]+)");
    private static final Pattern EXHIBIT = Pattern.compile("(?i).*ex(hibit)?[-_]?99[-_.]?\\d*[^/]*\\.html?");
    static final int MAX_CHARS = 14_000;
    private static final int MAX_EXHIBITS = 2;

    private final SecHttp.Transport transport;
    private final ObjectMapper json = new ObjectMapper();

    public SecFilingText(SecHttp http) {
        this(http::get);
    }

    SecFilingText(SecHttp.Transport transport) {
        this.transport = transport;
    }

    /** Whether the address is a filed document at the SEC, i.e. one this reader takes. */
    public static boolean reads(String url) {
        return url != null && DOCUMENT.matcher(url.strip()).matches();
    }

    @Override public Article read(String url) {
        Matcher address = DOCUMENT.matcher(url == null ? "" : url.strip());
        if (!address.matches()) throw new NotCovered("Das ist keine Adresse eines bei der SEC eingereichten Dokuments");
        String folder = "https://www.sec.gov/Archives/edgar/data/" + address.group(1) + "/" + address.group(2) + "/";
        StringBuilder text = new StringBuilder(cut(plain(SecReports.get(transport, URI.create(url.strip())).body())));
        List<String> notes = new ArrayList<>();
        try {
            int read = 0;
            for (String name : exhibits(SecReports.get(transport, URI.create(folder + "index.json")).body(), address.group(3))) {
                if (read++ == MAX_EXHIBITS) break;
                text.append("\n\n--- Anlage ").append(name).append(" ---\n")
                        .append(cut(plain(SecReports.get(transport, URI.create(folder + name)).body())));
            }
            if (read == 0) notes.add("Keine Pressemitteilung (Anlage 99) beigefügt.");
        } catch (IllegalStateException unavailable) {
            notes.add("Die Anlagen waren nicht lesbar: " + unavailable.getMessage());
        }
        notes.add("Originaldokument der SEC, lange Texte gekürzt.");
        return new Article(url.strip(), "", text.toString(), String.join(" ", notes));
    }

    /** The press releases among the files of a filing, in the order the SEC lists them. */
    List<String> exhibits(String index, String primary) {
        List<String> result = new ArrayList<>();
        try {
            for (JsonNode item : json.readTree(index).path("directory").path("item")) {
                String name = item.path("name").asText("");
                if (!name.equals(primary) && EXHIBIT.matcher(name).matches() && name.matches("[A-Za-z0-9._-]+")) result.add(name);
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Dateiliste der Meldung ist nicht lesbar");
        }
        return result;
    }

    private static String cut(String text) {
        return text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) + "\n[gekürzt]" : text;
    }

    /** The readable text of a filed HTML document: no scripts, no hidden data tags, one line per block. */
    static String plain(String html) {
        String text = html.replaceAll("(?is)<(script|style|head|ix:header)[^>]*>.*?</\\1>", " ")
                .replaceAll("(?i)<br\\s*/?>|</(p|div|tr|li|h[1-6]|table)>", "\n")
                .replaceAll("(?i)</t[dh]>", " ")
                .replaceAll("(?s)<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&#160;", " ").replace("&#xa0;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#8217;", "’").replace("&rsquo;", "’")
                .replace("&#8220;", "“").replace("&#8221;", "”").replace("&ldquo;", "“").replace("&rdquo;", "”")
                .replace("&#8212;", "—").replace("&mdash;", "—").replace("&#8211;", "–").replace("&ndash;", "–").replace('\u00a0', ' ');
        StringBuilder result = new StringBuilder();
        for (String line : text.split("\\R")) {
            String value = line.replaceAll("[ \\t]+", " ").strip();
            if (!value.isEmpty()) result.append(value).append('\n');
        }
        return result.toString().strip();
    }
}
