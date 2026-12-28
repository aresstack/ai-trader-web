package com.aresstack.aitrader.application.advisors;

/**
 * An advisor's answer in its two parts: what it says, a few plain sentences that are also read aloud, and the
 * details to read, e.g. tables, sources and a glossary. In the text of a message the details follow a line that
 * consists of three hyphens; an answer without such a line is spoken as a whole.
 *
 * @param spoken  what the advisor says; never empty for a non-empty answer
 * @param details what there is to read besides, as Markdown; empty when there is nothing
 */
public record AdvisorAnswer(String spoken, String details) {
    /** The line that separates the details from what is said. */
    public static final String SEPARATOR = "---";

    public boolean hasDetails() {
        return !details.isEmpty();
    }

    public static AdvisorAnswer of(String text) {
        String all = text == null ? "" : text.strip();
        int line = separatorLine(all);
        if (line < 0) return new AdvisorAnswer(all, "");
        String spoken = all.substring(0, line).strip();
        int after = all.indexOf('\n', line);
        String details = after < 0 ? "" : all.substring(after + 1).strip();
        // An answer that starts with the separator has only details; they are then what the advisor says.
        return spoken.isEmpty() ? new AdvisorAnswer(details, "") : new AdvisorAnswer(spoken, details);
    }

    /**
     * How much of an answer that is still being written may be said by now: everything before the separator,
     * without an end that could still become the separator.
     */
    public static String spokenSoFar(String soFar) {
        if (soFar == null) return "";
        int line = separatorLine(soFar);
        if (line >= 0) return soFar.substring(0, line);
        // The last line may be the beginning of the separator; hold it back until more has arrived.
        int lastLine = soFar.lastIndexOf('\n') + 1;
        String tail = soFar.substring(lastLine).strip();
        boolean maybeSeparator = lastLine > 0 && !tail.isEmpty() && SEPARATOR.startsWith(tail);
        return maybeSeparator ? soFar.substring(0, lastLine) : soFar;
    }

    /** Index of the first line that is the separator, or -1; a table's rule such as {@code |---|} is none. */
    private static int separatorLine(String text) {
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf('\n', start);
            String line = text.substring(start, end < 0 ? text.length() : end).strip();
            // Only a complete line counts: while it is the last one, more hyphens or text may still follow.
            if (line.matches("-{3,}") && end >= 0) return start;
            if (end < 0) break;
            start = end + 1;
        }
        return -1;
    }
}
