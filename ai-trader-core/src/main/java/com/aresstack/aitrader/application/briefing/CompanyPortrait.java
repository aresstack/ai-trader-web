package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.domain.CompanyProfile;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a company does, in one German sentence for someone who has never heard of it. */
public final class CompanyPortrait {
    /** Longer sentences are not read at a glance. */
    private static final int LONGEST = 190;
    /** Words that end with a full stop without ending the sentence. */
    private static final Pattern ABBREVIATION = Pattern.compile(
            "(?iu)(^|[\\s(\"„])(z|b|u|a|d|h|i|v|s|o|m|usw|bzw|ca|etwa|inkl|exkl|mio|mrd|nr|st|dr|prof|co|corp|inc|ltd|sog|vgl|evtl|ggf|gem|ehem|insb|zzgl|abb|jan|feb|aug|sept|okt|nov|dez|\\p{L}|\\d+)$");
    private static final Pattern CREDIT = Pattern.compile("\\s*Quelle:\\s*([^:]{2,80}?)\\s*$");
    private static final List<String> FOUNDING = List.of("wurde ", "gegründet", "hat ihren sitz", "hat seinen sitz", "mit sitz in", "firmensitz", "hauptsitz");

    private CompanyPortrait() {
    }

    /**
     * @param entry   the application's own sentence; null when it does not know the company
     * @param profile the provider's portrait; null when there is none
     * @return the best sentence there is; empty when nobody says what the company does
     */
    public static String of(CompanyDirectory.Entry entry, CompanyProfile profile) {
        if (entry != null && !entry.portrait().isBlank()) return entry.portrait();
        String said = profile == null ? "" : telling(profile.description());
        if (!said.isEmpty() && NewsRanking.german(said)) return said;
        String industry = entry != null && !entry.industry().isBlank() ? entry.industry()
                : profile == null ? "" : !profile.branch().isBlank() ? profile.branch() : profile.sector();
        if (industry.isBlank()) return "";
        return "Firma aus der Branche " + industry.strip() + (industry.strip().endsWith(".") ? "" : ".");
    }

    /** Who wrote the provider's portrait, as the provider credits it at its end, e.g. "AfU Research GmbH"; empty without a credit. */
    static String author(CompanyProfile profile) {
        Matcher credit = CREDIT.matcher(profile == null ? "" : profile.description());
        return credit.find() ? credit.group(1).strip() : "";
    }

    /**
     * The provider's whole portrait without the credit at its end; empty when there is none in German, or when it says
     * no more than what already stands above it.
     *
     * @param above the sentence of {@link #of}
     */
    static String whole(CompanyProfile profile, String above) {
        String said = CREDIT.matcher(profile == null ? "" : profile.description()).replaceFirst("").replaceAll("\\s+", " ").strip();
        if (said.isEmpty() || !NewsRanking.german(said) || above.contains(said)) return "";
        // The same sentence twice below each other would be a mistake; what follows it stays.
        return said.startsWith(above) ? said.substring(above.length()).strip() : said;
    }

    /**
     * The first sentence of a longer portrait that says what the company does: a sentence about when it was
     * founded and where it sits is passed over as long as another one follows.
     */
    static String telling(String description) {
        List<String> sentences = sentences(description);
        for (String sentence : sentences) {
            String lower = sentence.toLowerCase(java.util.Locale.ROOT);
            if (FOUNDING.stream().noneMatch(lower::contains)) return shortened(sentence);
        }
        return sentences.isEmpty() ? "" : shortened(sentences.getFirst());
    }

    static List<String> sentences(String text) {
        if (text == null || text.isBlank()) return List.of();
        String plain = text.replaceAll("\\s+", " ").strip();
        List<String> sentences = new java.util.ArrayList<>();
        int from = 0;
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            if (c != '.' && c != '!' && c != '?') continue;
            boolean last = i == plain.length() - 1;
            if (!last && plain.charAt(i + 1) != ' ') continue;
            if (!last && c == '.' && ABBREVIATION.matcher(plain.substring(from, i)).find()) continue;
            if (!last && i + 2 < plain.length() && Character.isLowerCase(plain.charAt(i + 2))) continue;
            sentences.add(plain.substring(from, i + 1).strip());
            from = i + 1;
        }
        if (from < plain.length() && !plain.substring(from).isBlank()) sentences.add(plain.substring(from).strip());
        return sentences;
    }

    /** Cut at the last comma or word that still fits; a sentence that fits stays whole. */
    private static String shortened(String sentence) {
        if (sentence.length() <= LONGEST) return sentence;
        int comma = sentence.lastIndexOf(", ", LONGEST);
        if (comma > LONGEST / 2) return sentence.substring(0, comma) + ".";
        int space = sentence.lastIndexOf(' ', LONGEST - 1);
        return sentence.substring(0, space < 1 ? LONGEST : space) + " …";
    }
}
