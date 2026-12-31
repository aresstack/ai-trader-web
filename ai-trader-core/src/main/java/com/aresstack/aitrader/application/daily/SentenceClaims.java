package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a sentence claims beside the amount of its figures: which way it went, on which day, and whether something was
 * expected or came. A rate that came down to 4,12 % has not risen to it, and what is expected has not been reported yet.
 * Every method answers with the reason why the statements do not carry the claim, and with nothing when they do.
 */
final class SentenceClaims {
    private static final int GERMAN = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;
    private static final Pattern RISE = Pattern.compile("\\b(gewann(en)?|gewonnen|gewinnt|gewinnen|gewinn(e|en)?|zugelegt|zulegen|zulegte(n)?|legte(n)? (?:[^,.;]|[.,]\\d)*\\bzu|legt (?:[^,.;]|[.,]\\d)*\\bzu|legen (?:[^,.;]|[.,]\\d)*\\bzu|stieg(en)?|gestiegen|steigt|steigen|anstieg"
            + "|plus|höher|fester|kletter(t|te|ten|n)|geklettert|aufwärts|erholt(e|en)?|sprang(en)?|gesprungen|teurer|verteuert(e|en)?|zog(en)? an|angezogen|aufgewertet|mehr)\\b", GERMAN);
    private static final Pattern FALL = Pattern.compile("\\b(verlor(en)?|verliert|verlieren|verlust(e|en)?|nachgegeben|nachgeben|nachgab(en)?|gab(en)? (?:[^,.;]|[.,]\\d)*\\bnach|gibt (?:[^,.;]|[.,]\\d)*\\bnach|geben (?:[^,.;]|[.,]\\d)*\\bnach|fiel(en)?|gefallen|fällt|fallen|minus|tiefer|niedriger"
            + "|schwächer|sank(en)?|gesunken|sinkt|sinken|rutscht(e|en)?|gerutscht|abwärts|rückgang|rückgänge|einbruch|eingebrochen|brach(en)? (?:[^,.;]|[.,]\\d)*\\bein|eingebüßt|büßte(n)? (?:[^,.;]|[.,]\\d)*\\bein|billiger|verbilligt(e|en)?|abgegeben|weniger)\\b", GERMAN);
    /** Of these words the ones that compare with something else than the past, and nouns, which may speak of another time. */
    private static final Pattern NO_MOVE = Pattern.compile("\\b(mehr|weniger|gewinn(e|en)?|verlust(e|en)?|rückgang|rückgänge|anstieg|einbruch)\\b", GERMAN);
    private static final Pattern DENIED = Pattern.compile("\\b(nicht|kein(e[mnrs]?)?|kaum|weder|statt|ohne)\\b", GERMAN);
    /** What may, should or must come has not happened. */
    private static final Pattern OPEN = Pattern.compile("\\b(wenn|falls|ob|sobald|solange|damit|muss|müss\\w*|kann|könn\\w*|soll\\w*|dürf\\w*|würde\\w*|wird|werden|erwart\\w*|getippt|gerechnet|rechne\\w*)\\b", GERMAN);
    /** A hint in the outlook is as sure of its direction as a move. */
    private static final Pattern HINT = Pattern.compile("\\bim (?:Plus|Minus)\\b");

    private static final Set<Figures.Unit> AMOUNTS = Set.of(Figures.Unit.PERCENT, Figures.Unit.EURO, Figures.Unit.DOLLAR, Figures.Unit.MONEY, Figures.Unit.POINTS);
    /** Where a move ends: "auf 4,12 %", "auf rund 181 €". */
    private static final Pattern REACHED = Pattern.compile("\\bauf\\s+(?:\\p{L}+\\s+)?$", GERMAN);
    /** Where it began; the stop of an idea lies on that side as well. */
    private static final Pattern BEGAN = Pattern.compile("\\b(?:nach|von|zuletzt|davor|zuvor|letzten Mal waren es|Stopp bei)\\s*$", GERMAN);
    private static final Pattern LIMIT = Pattern.compile("\\b(?:auf|unter|über|bis)\\s+(?:\\p{L}+\\s+)?$", GERMAN);
    private static final Pattern WORTHLESS = Pattern.compile("\\b(?:wertlos|verfällt|verfallen)\\b", GERMAN);
    private static final Pattern ENDS = Pattern.compile("\\b(?:wertlos|verfällt|verfallen|knock-out)\\b", GERMAN);

    private static final Pattern AS_EXPECTED = Pattern.compile("\\bwie (?:\\w+ ){0,3}erwartet\\b|\\berwartungsgemäß\\b|\\bim Rahmen der Erwartung(?:en)?\\b", GERMAN);
    private static final Pattern CAME_SO = Pattern.compile("\\bwie erwartet\\b|\\bso kam es\\b", GERMAN);
    /** Compares with what was expected without saying what that was. */
    private static final Pattern AGAINST = Pattern.compile("\\b(?:als|wie) (?:\\w+ ){0,3}erwartet\\b|\\berwartungsgemäß\\b", GERMAN);
    private static final Pattern EXPECTED = Pattern.compile("\\berwartet\\w*|\\berwarten\\b|\\bErwartung(?:en)? (?:von|lieg\\w*|lag(?:en)?)\\b|\\brechne[nt]\\w* mit\\b|\\bprognostiziert\\w*|\\bPrognosen? (?:von|lieg\\w*|lag(?:en)?)\\b|\\bdürften?\\b", GERMAN);
    private static final Pattern LAST_TIME = Pattern.compile("\\b(?:zuletzt|letzten Mal|zuvor|davor|vorher|Vormonat|vor einer Woche)\\b", GERMAN);
    private static final Pattern CAME = Pattern.compile("\\b(?:kam(?:en)?|gekommen|gemeldet|meldet(?:e|en)?|verdient(?:e|en)?|ausgefallen)\\b", GERMAN);
    /** "Demo Industrie hat heute 4,2 % verloren": the day right in front of a move is its day. */
    private static final Pattern DAY = Pattern.compile("\\b(heute|gestern|vorgestern)(?:\\s+(?!nach\\b|trotz\\b|abend\\b)\\p{L}+){0,2}\\s*$", GERMAN);

    private static final String WRONG_WAY = "die Richtung stimmt nicht";

    /** What a sentence says of a figure: that it is awaited, that it is the one of the last time, that it came. */
    private enum Stage {NOTHING, EXPECTED, LAST_TIME, CAME}

    private final String sentence;
    private final List<Figures.Figure> figures;
    private final List<Clause> clauses;
    private final SentenceSubjects subjects;

    /** @param sentence the sentence with ordinary spaces and with the names that hold a number blanked out */
    SentenceClaims(String sentence, List<Figures.Figure> figures, List<Clause> clauses, SentenceSubjects subjects) {
        this.sentence = sentence;
        this.figures = figures;
        this.clauses = clauses;
        this.subjects = subjects;
    }

    /** @param behind the statements the figure stands in */
    String wrong(Figures.Figure figure, List<DailyFact> behind) {
        String wrong = direction(figure, behind);
        if (wrong.isEmpty()) wrong = worthless(figure, behind);
        return wrong.isEmpty() ? stage(figure, behind) : wrong;
    }

    /**
     * What can be wrong without any figure.
     *
     * @param about the statements about whoever the sentence speaks of
     * @param cited those of them it names as its evidence
     */
    String wrong(Collection<DailyFact> about, Collection<DailyFact> cited) {
        for (Clause clause : clauses) if (against(clause, List.copyOf(about), List.copyOf(cited))) return WRONG_WAY;
        Matcher claim = AS_EXPECTED.matcher(sentence);
        if (!claim.find() || DENIED.matcher(sentence.substring(0, claim.start())).find()) return "";
        return about.stream().anyMatch(fact -> CAME_SO.matcher(DailyText.plain(fact.statement())).find()) ? "" : "dass es wie erwartet kam, steht in keinem Baustein";
    }

    /** The day the sentence puts a move on, e.g. "heute"; empty when no day stands in front of it. */
    String day(Figures.Figure figure, List<DailyFact> behind) {
        if (behind.stream().noneMatch(fact -> SentenceSubjects.own(fact, figure))) return "";
        Matcher day = DAY.matcher(sentence.substring(Clause.around(clauses, figure).begin(), figure.begin()));
        return day.find() ? day.group(1).toLowerCase(Locale.GERMAN) : "";
    }

    /** Tells a rise from a fall: the words around a move have to fit its sign, and those before "auf 4,12 %" what it was before. */
    private String direction(Figures.Figure figure, List<DailyFact> behind) {
        int near = way(Clause.around(clauses, figure).in(sentence));
        if (near != 0 && (AMOUNTS.contains(figure.unit()) || figure.unit() == Figures.Unit.NONE) && REACHED.matcher(sentence.substring(0, figure.begin())).find()) {
            List<Integer> ways = behind.stream().map(fact -> reached(fact, figure)).toList();
            return ways.contains(near) ? "" : ways.contains(-near) ? WRONG_WAY : "ob es mehr oder weniger wurde, steht in keinem Baustein";
        }
        if (figure.unit() != Figures.Unit.PERCENT) return "";
        List<Integer> moves = behind.stream().filter(fact -> SentenceSubjects.own(fact, figure)).map(SentenceClaims::move).toList();
        int told = figure.sign() != 0 ? figure.sign() : near != 0 || moves.isEmpty() ? near : way(sentence);
        List<Integer> ways = moves.isEmpty() ? behind.stream().flatMap(fact -> pieces(fact, figure).stream()).map(SentenceClaims::way).toList() : moves;
        return told != 0 && ways.contains(-told) && !ways.contains(told) ? WRONG_WAY : "";
    }

    /** Whether a piece without a move in percent tells the wrong way: "Der DAX legte zu" on a day he lost. */
    private boolean against(Clause clause, List<DailyFact> about, List<DailyFact> cited) {
        if (figures.stream().anyMatch(figure -> figure.unit() == Figures.Unit.PERCENT && clause.holds(figure.begin()))) return false;
        String words = subjects.words(clause);
        int told = way(NO_MOVE.matcher(words).replaceAll("·"));
        // What the euro loses, the dollar gains.
        if (told == 0 || DENIED.matcher(words).find() || words.contains("Dollar")) return false;
        List<DailyFact> named = subjects.namedIn(clause, about);
        List<DailyFact> meant = named == null ? cited : named.stream().anyMatch(cited::contains) ? named.stream().filter(cited::contains).toList() : named;
        // A hint for the day ahead says nothing about the one that has passed.
        boolean hints = meant.stream().noneMatch(SentenceSubjects::moved);
        boolean open = OPEN.matcher(words).find();
        boolean against = false;
        for (DailyFact fact : meant) {
            if (!hints && !SentenceSubjects.moved(fact) && !cited.contains(fact)) continue;
            int way = move(fact);
            if (way == told || way == 0 && hasBoth(fact)) return false;
            against |= way == -told && (SentenceSubjects.moved(fact) ? !open : HINT.matcher(DailyText.plain(fact.statement())).find());
        }
        return against;
    }

    /** A price at which a warrant ends must be told as such by a statement: no other mark makes it worthless. */
    private String worthless(Figures.Figure figure, List<DailyFact> behind) {
        if (!AMOUNTS.contains(figure.unit()) || figure.unit() == Figures.Unit.PERCENT || !WORTHLESS.matcher(sentence).find() || !LIMIT.matcher(sentence.substring(0, figure.begin())).find()) return "";
        return behind.stream().anyMatch(fact -> ENDS.matcher(fact.statement()).find()) ? "" : "dass dort etwas wertlos wird, steht in keinem Baustein";
    }

    private String stage(Figures.Figure figure, List<DailyFact> behind) {
        Stage told = AMOUNTS.contains(figure.unit()) ? stage(around(sentence, figures, clauses, figure)) : Stage.NOTHING;
        if (told == Stage.NOTHING) return "";
        List<Stage> stated = behind.stream().flatMap(fact -> stages(fact, figure).stream()).toList();
        if (stated.contains(Stage.NOTHING) || stated.contains(told) || told == Stage.LAST_TIME && stated.contains(Stage.CAME)) return "";
        return told == Stage.EXPECTED ? "das war nicht die Erwartung" : told == Stage.CAME ? "das ist nicht gemeldet" : "das war nicht das letzte Mal";
    }

    /** What a statement says of a figure. It can be there twice: the rate expected is often the one of the last time. */
    private static List<Stage> stages(DailyFact fact, Figures.Figure figure) {
        String statement = DailyText.plain(fact.statement());
        // What came as expected is both.
        if (CAME_SO.matcher(statement).find()) return List.of(Stage.NOTHING);
        List<Figures.Figure> stated = Figures.of(statement);
        List<Clause> pieces = Clause.of(statement, stated);
        List<Stage> stages = stated.stream().filter(figure::same).map(same -> stage(around(statement, stated, pieces, same)))
                .map(stage -> stage == Stage.NOTHING && EXPECTED.matcher(statement).find() ? Stage.CAME : stage).toList();
        return stages.isEmpty() ? List.of(Stage.NOTHING) : stages;
    }

    private static Stage stage(String words) {
        String text = AGAINST.matcher(words).replaceAll(" ");
        return EXPECTED.matcher(text).find() ? Stage.EXPECTED : LAST_TIME.matcher(text).find() ? Stage.LAST_TIME : CAME.matcher(text).find() ? Stage.CAME : Stage.NOTHING;
    }

    /** The words that lead to a figure from the one before it on, and those behind it when none follows in its piece. */
    private static String around(String text, List<Figures.Figure> figures, List<Clause> clauses, Figures.Figure figure) {
        Clause clause = Clause.around(clauses, figure);
        int from = figures.stream().filter(each -> each.end() <= figure.begin()).mapToInt(Figures.Figure::end).max().orElse(0);
        boolean last = figures.stream().noneMatch(each -> each.begin() >= figure.end() && clause.holds(each.begin()));
        return text.substring(Math.max(from, clause.begin()), figure.begin()) + " · " + (last && figure.end() < clause.end() ? text.substring(figure.end(), clause.end()) : "");
    }

    /** Which way a statement says a figure was reached: 1 up, -1 down, 0 when it does not say. */
    private static int reached(DailyFact fact, Figures.Figure figure) {
        if (figure.unit() != Figures.Unit.PERCENT && SentenceSubjects.moved(fact)) return move(fact);
        for (String each : ReportSentences.of(DailyText.plain(fact.statement()))) {
            List<Figures.Figure> stated = Figures.of(each);
            Figures.Figure same = stated.stream().filter(figure::same).findFirst().orElse(null);
            if (same == null) continue;
            for (Figures.Figure other : stated) {
                if (other != same && other.unit() == same.unit() && BEGAN.matcher(each.substring(0, other.begin())).find()) return Integer.signum(same.value().compareTo(other.value()));
            }
            return way(NO_MOVE.matcher(each).replaceAll("·"));
        }
        return 0;
    }

    /** The pieces of a statement a figure stands in. */
    private static List<String> pieces(DailyFact fact, Figures.Figure figure) {
        String statement = DailyText.plain(fact.statement());
        List<Figures.Figure> stated = Figures.of(statement);
        return stated.stream().filter(figure::same).map(same -> Clause.around(Clause.of(statement, stated), same).in(statement)).toList();
    }

    /** Which way the subject of a statement went, by its figures or else by its words. */
    private static int move(DailyFact fact) {
        return SentenceSubjects.moved(fact) ? fact.change() > 0 ? 1 : -1 : way(NO_MOVE.matcher(DailyText.plain(fact.statement())).replaceAll("·"));
    }

    private static boolean hasBoth(DailyFact fact) {
        String text = DailyText.plain(fact.statement());
        return RISE.matcher(text).find() && FALL.matcher(text).find();
    }

    /** 1 for words of a rise, -1 for those of a fall, 0 for none or both. */
    private static int way(String text) {
        boolean rise = RISE.matcher(text).find();
        return rise == FALL.matcher(text).find() ? 0 : rise ? 1 : -1;
    }
}
