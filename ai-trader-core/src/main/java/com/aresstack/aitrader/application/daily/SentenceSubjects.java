package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whom the words around a figure speak of. A warrant is called after its share, so the two are mixed up easily: the 18,5 %
 * the "Call auf Demo Industrie" lost must not be told as the loss of Demo Industrie, nor the other way round.
 */
final class SentenceSubjects {
    private static final int GERMAN = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;
    /** What a warrant or certificate is called. */
    private static final Pattern PRODUCT = Pattern.compile("(?<!\\w)(?:\\p{L}+-)*(calls?|puts?|turbos?|faktor(?= (?:long|short))|(?:options)?schein(?:e[ns]?|s)?|zertifikat(?:e[ns]?|s)?|aktienanleihen?|hebelprodukt(?:e[ns]?|s)?)(?!\\w)(?: (?:long|short)(?!\\w))?", GERMAN);
    /** Those of its words that fit every kind. */
    private static final Pattern ANY_KIND = Pattern.compile("schein|zertifikat|hebelprodukt", GERMAN);
    private static final Pattern ON = Pattern.compile("^\\s+auf\\s+(?:(?:den|die|das|dein|deine)\\s+)?", GERMAN);
    private static final Pattern SHARE = Pattern.compile("\\b(aktien?|papiere?|basiswert|wertpapier|titel|konzern|unternehmen)\\b", GERMAN);
    /** "Er verlor 18,5 %" goes on about the warrant, never about the share. */
    private static final Pattern HE = Pattern.compile("\\b(er|ihn|ihm)\\b", GERMAN);
    /** What stands between the names of a row: "der S&P 500 und der Nasdaq 100 verloren 0,6 und 1,1 Prozent". */
    private static final Pattern JOINED = Pattern.compile("\\s*(?:,|und|sowie)\\s*(?:(?:der|die|das|den|dem|dein|deine|ihr)\\s+)?", GERMAN);
    /** "Der schwächste deiner Werte" is one of them, not all together. */
    private static final Set<String> GROUPS = Set.of("Werte", "Werten");
    private static final Set<String> ASIA = Set.of("JP", "HK", "CN", "KR", "TW", "IN", "SG");

    /**
     * Somebody the sentence names.
     *
     * @param name the name used; empty for "die Aktie" or "der Schein"
     * @param kind the word for a product, e.g. "Call"; empty for every other security
     */
    private record Mention(int begin, int end, String name, String kind) {
        boolean product() {
            return !kind.isEmpty();
        }
    }

    private final List<DailyFact> facts;
    private final Function<String, Set<String>> countriesNamed;
    private final List<Figures.Figure> figures;
    private final List<Clause> clauses;
    private final String words;
    private final List<Mention> mentions;

    /**
     * @param facts          every statement of the report
     * @param countriesNamed the countries a text names, as ISO codes
     * @param sentence       the sentence with ordinary spaces
     * @param figures        its figures with their places
     */
    SentenceSubjects(List<DailyFact> facts, Function<String, Set<String>> countriesNamed, String sentence, List<Figures.Figure> figures, List<Clause> clauses) {
        this.facts = facts;
        this.countriesNamed = countriesNamed;
        this.figures = figures;
        this.clauses = clauses;
        // The euro of a price is nobody's name.
        StringBuilder text = new StringBuilder(sentence);
        figures.forEach(figure -> blank(text, figure.begin(), Math.min(figure.end(), text.length())));
        words = text.toString();
        mentions = mentions(words, facts);
    }

    /** Whether the figure is what the subject of the statement did itself: its move, or the price it stands at. */
    static boolean own(DailyFact fact, Figures.Figure figure) {
        boolean percent = figure.unit() == Figures.Unit.PERCENT;
        if (moved(fact) && (percent || figure.unit() == Figures.Unit.NONE) && Figures.of(DailyText.percent(fact.change())).stream().anyMatch(figure::same)) return true;
        return !percent && Figures.of(fact.level()).stream().anyMatch(level -> level.unit() != Figures.Unit.PERCENT && level.same(figure));
    }

    static boolean moved(DailyFact fact) {
        return fact.change() != null && Math.abs(fact.change()) >= DailyText.STILL;
    }

    /** Whether the words around the figure speak of the one the statement tells it of. */
    boolean meant(DailyFact fact, Figures.Figure figure) {
        boolean product = product(fact);
        boolean own = own(fact, figure);
        // A statement about a warrant also says what its share has to do; only what the warrant did itself is never the share's.
        if (!own && (product || figure.unit() != Figures.Unit.PERCENT || saidOfProduct(fact, figure))) return true;
        Mention turn = turn(figure);
        if (turn != null) return fits(fact, turn);
        Clause clause = Clause.around(clauses, figure);
        List<Mention> here = in(clause);
        if (here.isEmpty()) {
            Mention before = last(mentions, clause.begin());
            return before == null || fits(fact, before) || !otherHalf(fact, before) || product && HE.matcher(clause.in(words)).find();
        }
        if (here.stream().anyMatch(mention -> fits(fact, mention))) return true;
        return own ? !product && samePlace(fact, clause) : here.stream().noneMatch(mention -> otherHalf(fact, mention));
    }

    /** Those of the statements a piece of the sentence names; null when it names nobody. */
    List<DailyFact> namedIn(Clause clause, List<DailyFact> among) {
        List<Mention> here = in(clause);
        return here.isEmpty() ? null : among.stream().filter(fact -> here.stream().anyMatch(mention -> fits(fact, mention))).toList();
    }

    /** A piece of the sentence without its figures. */
    String words(Clause clause) {
        return clause.in(words);
    }

    private static boolean product(DailyFact fact) {
        return PRODUCT.matcher(fact.subject()).lookingAt();
    }

    private List<Mention> in(Clause clause) {
        return mentions.stream().filter(mention -> clause.holds(mention.begin())).toList();
    }

    private static Mention last(List<Mention> mentions, int before) {
        return mentions.stream().filter(mention -> mention.begin() < before).reduce((first, second) -> second).orElse(null);
    }

    private static boolean called(DailyFact fact, String name) {
        return fact.names().stream().anyMatch(name::equalsIgnoreCase);
    }

    private static boolean fits(DailyFact fact, Mention mention) {
        if (mention.product() != product(fact) || !mention.name().isEmpty() && !called(fact, mention.name())) return false;
        return !mention.product() || ANY_KIND.matcher(mention.kind()).find()
                || fact.subject().toLowerCase(Locale.GERMAN).contains(mention.kind().toLowerCase(Locale.GERMAN).replaceFirst("s$", ""));
    }

    /** Whether the mention is the share of this warrant, or a warrant on this share. */
    private boolean otherHalf(DailyFact fact, Mention mention) {
        if (mention.product() == product(fact)) return false;
        if (!mention.name().isEmpty()) return called(fact, mention.name());
        return product(fact) || facts.stream().anyMatch(each -> product(each) && each.names().stream().anyMatch(name -> called(fact, name)));
    }

    /** Whether a statement about the share tells the figure of the warrant: "…, ist dein Turbo Long wertlos. Es fehlen nur noch 4,8 %." */
    private boolean saidOfProduct(DailyFact fact, Figures.Figure figure) {
        String statement = DailyText.plain(fact.statement());
        List<Mention> named = mentions(statement, facts);
        return Figures.of(statement).stream().filter(figure::same).map(stated -> last(named, stated.begin())).anyMatch(mention -> mention != null && mention.product());
    }

    /** "Das Minus von 0,6 % an der Wall Street" means the American index without naming it. */
    private boolean samePlace(DailyFact fact, Clause clause) {
        StringBuilder text = new StringBuilder(words);
        mentions.forEach(mention -> blank(text, mention.begin(), mention.end()));
        String rest = clause.in(text.toString());
        Set<String> places = new HashSet<>(countriesNamed.apply(rest));
        if (rest.contains("New York")) places.add("US");
        if (rest.contains("Asien") || rest.contains("asiatisch")) places.addAll(ASIA);
        return countriesNamed.apply(String.join(" ", fact.names())).stream().anyMatch(places::contains);
    }

    /** Whose turn a figure is where the names come first and their figures after them; null when the sentence is not built like that. */
    private Mention turn(Figures.Figure figure) {
        List<Figures.Figure> moves = figures.stream().filter(each -> facts.stream().anyMatch(fact -> own(fact, each))).toList();
        if (moves.size() < 2 || !moves.contains(figure) || mentions.stream().anyMatch(mention -> mention.begin() > moves.getFirst().begin())) return null;
        List<Mention> row = new ArrayList<>();
        for (Mention mention : mentions.reversed()) {
            if (!row.isEmpty() && !JOINED.matcher(words.substring(mention.end(), row.getFirst().begin())).matches()) break;
            row.addFirst(mention);
        }
        return row.size() < 2 || moves.size() % row.size() != 0 ? null : row.get(moves.indexOf(figure) % row.size());
    }

    /** Everybody the text names, in its order. The longer name goes first, and "Demo Industrie" in "Call auf Demo Industrie" is no mention of the share. */
    private static List<Mention> mentions(String text, List<DailyFact> facts) {
        List<String> names = facts.stream().flatMap(fact -> fact.names().stream()).filter(name -> !GROUPS.contains(name) && !PRODUCT.matcher(name).find()).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed()).toList();
        List<Mention> found = new ArrayList<>();
        StringBuilder rest = new StringBuilder(text);
        Matcher product = PRODUCT.matcher(text);
        while (product.find()) {
            int end = product.end();
            String name = "";
            Matcher on = ON.matcher(text.substring(end));
            if (on.find()) {
                String behind = text.substring(end + on.end());
                name = names.stream().filter(each -> DailyNames.find(behind, each) == 0).findFirst().orElse("");
                if (!name.isEmpty()) end += on.end() + name.length();
            }
            found.add(new Mention(product.start(), end, name, product.group(1)));
            blank(rest, product.start(), end);
        }
        for (String name : names) {
            for (int at = DailyNames.find(rest.toString(), name); at >= 0; at = DailyNames.find(rest.toString(), name)) {
                found.add(new Mention(at, at + name.length(), name, ""));
                blank(rest, at, at + name.length());
            }
        }
        Matcher share = SHARE.matcher(rest);
        while (share.find()) found.add(new Mention(share.start(), share.end(), "", ""));
        found.sort(Comparator.comparingInt(Mention::begin));
        return found;
    }

    private static void blank(StringBuilder text, int begin, int end) {
        for (int i = begin; i < end; i++) text.setCharAt(i, '·');
    }
}
