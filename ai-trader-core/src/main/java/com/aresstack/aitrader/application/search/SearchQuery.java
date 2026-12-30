package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What someone typed into a search field, prepared once for comparing it with many names. */
final class SearchQuery {
    private static final Pattern NAMED_NUMBER = Pattern.compile("(?i)(?:wkn|isin)[\\s:.]*(\\S.*)");
    private static final Pattern WKN = Pattern.compile("(?=.*[0-9])[A-Z0-9]{6}");
    /** In a short text the letters left out matter too much: "Öl" is not the beginning of "Old". */
    private static final int SHORTEST_LOOSE = 5;
    /** Words that say what somebody wants to see of an instrument, not what it is called. */
    private static final Set<String> REQUEST_WORDS = Set.of("aktie", "aktien", "aktienkurs", "index", "kurs", "kurse",
            "chart", "stock", "share", "shares");

    /**
     * One way to read the search text.
     *
     * @param words   its words
     * @param core    its words without a legal form at the end
     * @param compact all letters and digits without blanks
     */
    record Form(List<String> words, List<String> core, String compact, String coreCompact) {
        static Form of(List<String> words) {
            List<String> core = SearchText.queryCore(words);
            return new Form(words, core, String.join("", words), String.join("", core));
        }
    }

    private final String text;
    private final String number;
    private final boolean isin;
    private final List<Form> forms;
    private final List<Form> looseForms;

    private SearchQuery(String text, String number, boolean isin, List<Form> forms, List<Form> looseForms) {
        this.text = text;
        this.number = number;
        this.isin = isin;
        this.forms = forms;
        this.looseForms = looseForms;
    }

    static SearchQuery of(String typed) {
        String text = typed == null ? "" : typed.strip();
        Matcher named = NAMED_NUMBER.matcher(text);
        if (named.matches()) text = named.group(1).strip();
        String joined = text.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        boolean isin = Isin.valid(joined);
        String number = isin || WKN.matcher(text.toUpperCase(Locale.ROOT)).matches() ? joined : "";
        String folded = SearchText.fold(text);
        String loose = folded.length() < SHORTEST_LOOSE ? folded : SearchText.loose(folded);
        return new SearchQuery(isin ? joined : text, number, isin, forms(folded), loose.equals(folded) ? List.of() : forms(loose));
    }

    private static List<Form> forms(String folded) {
        List<String> words = SearchText.words(folded);
        if (words.isEmpty()) return List.of();
        List<Form> forms = new ArrayList<>();
        forms.add(Form.of(words));
        List<String> names = words.stream().filter(word -> !REQUEST_WORDS.contains(word)).toList();
        if (!names.isEmpty() && names.size() < words.size()) forms.add(Form.of(names));
        return List.copyOf(forms);
    }

    /** What the provider is asked for: the text as typed, an ISIN without blanks and in capitals. */
    String text() {
        return text;
    }

    /** The search text without words such as "Aktie"; empty when it has none. */
    String textWithoutRequestWords() {
        return forms.size() < 2 ? "" : String.join(" ", forms.get(1).words());
    }

    boolean isEmpty() {
        return text.isEmpty();
    }

    /** An ISIN, or something of the shape of a WKN; a short name such as "EURO50" has that shape too. */
    boolean mayBeNumber() {
        return !number.isEmpty();
    }

    boolean isIsin() {
        return isin;
    }

    /** The ISIN or possible WKN in capitals; empty for a text. */
    String number() {
        return number;
    }

    /** Whether the typed number is exactly this instrument's ISIN, WKN or provider id. */
    boolean isNumberOf(Instrument instrument) {
        return isNumber(instrument.id()) || isNumber(instrument.isin()) || isNumber(instrument.wkn());
    }

    boolean isNumber(String value) {
        return value != null && !value.isBlank()
                && (value.strip().equalsIgnoreCase(text) || !number.isEmpty() && value.strip().equalsIgnoreCase(number));
    }

    List<Form> forms() {
        return forms;
    }

    /** The same with umlauts read as plain vowels; empty when that makes no difference. */
    List<Form> looseForms() {
        return looseForms.isEmpty() ? forms : looseForms;
    }

    boolean loosened() {
        return !looseForms.isEmpty();
    }
}
