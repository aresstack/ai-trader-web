package com.aresstack.aitrader.application.company;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of a news agency taken apart: what it says about the share, and what it has to add by law.
 *
 * @param text       the report without the place and agency in front and the writers' marks behind it
 * @param disclosure when the study appeared and where conflicts of interest are listed; empty when there is none
 */
public record AgencyText(String text, String disclosure) {
    /** "MUSTERSTADT (Agentur) - ": the place stands in capitals. */
    private static final Pattern PLACE = Pattern.compile("^\\p{Lu}[\\p{Lu}ß /.,&-]{1,40}\\([^)]{2,40}\\)\\s*[-–—]+\\s*");
    private static final Pattern NOTICE = Pattern.compile("(?:Veröffentlichung der Original-?Studie|Erstmalige Weitergabe der Original-?Studie|Hinweis:\\s*Informationen zur Offenlegungspflicht"
            + "|Original-?Studie:)");
    /** "/ab/cd" behind the last sentence. */
    private static final Pattern MARKS = Pattern.compile("(?:\\s*/\\s?\\p{Ll}{2,4})+\\s*$");
    private static final Pattern RULE = Pattern.compile("\\s*-{3,}\\s*$");

    public static AgencyText of(List<String> paragraphs) {
        String all = String.join("\n", paragraphs).replace('\u00a0', ' ').strip();
        Matcher notice = NOTICE.matcher(all);
        String text = all;
        String disclosure = "";
        if (notice.find()) {
            text = all.substring(0, notice.start()).strip();
            disclosure = all.substring(notice.start()).replaceAll("\\s+", " ").strip();
        }
        text = RULE.matcher(text).replaceFirst("");
        text = MARKS.matcher(text).replaceFirst("");
        return new AgencyText(PLACE.matcher(text).replaceFirst("").strip(), disclosure);
    }
}
