package com.aresstack.aitrader.application.impact;

/**
 * Where a statement of the impact chain was read.
 *
 * @param id    fixed name in the tables
 * @param title publisher and subject
 * @param date  date of the page as far as it states one, "2026-06-07", "2025" or "abgerufen 2026-12-30"
 * @param url   its address
 */
public record Source(String id, String title, String date, String url) {
    /** "IATA: Gewinnprognose der Fluggesellschaften 2026 (07.06.2026)". */
    public String describe() {
        return title + (date.isEmpty() ? "" : " (" + readable(date) + ")");
    }

    private static String readable(String date) {
        StringBuilder text = new StringBuilder();
        for (String word : date.split(" ")) {
            String[] parts = word.split("-");
            if (!text.isEmpty()) text.append(' ');
            text.append(parts.length == 3 ? parts[2] + "." + parts[1] + "." + parts[0]
                    : parts.length == 2 ? parts[1] + "/" + parts[0] : word);
        }
        return text.toString();
    }
}
