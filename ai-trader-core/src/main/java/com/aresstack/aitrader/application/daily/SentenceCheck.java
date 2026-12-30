package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailySentence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lets a sentence a language model wrote into a report only when the program's statements carry it: every number,
 * day, clock time and quotation in it has to stand in a statement about whoever the sentence speaks of, a rise
 * must not be told as a fall, and nobody may turn up the statements do not name. What fails is left out with the
 * reason; it is never corrected, because then the sentence would be the program's guess at what was meant.
 */
final class SentenceCheck {
    /** @param dropped every sentence left out, with the reason in brackets */
    record Result(List<DailySentence> kept, List<String> dropped) {
    }

    private static final Pattern QUOTE = Pattern.compile("[„\"»]([^“”\"«]{12,})[“”\"«]");
    private static final Pattern CITED = Pattern.compile("\\s*\\[((?:[A-Z]\\d{1,2})(?:\\s*[,;+]\\s*[A-Z]\\d{1,2})*)]");
    /** Words that claim a comparison with the past nobody can check against today's statements. */
    private static final Pattern CLAIM = Pattern.compile("rekord|allzeithoch|höchststand|tiefststand|jahreshoch|jahrestief|mehrjahr|historisch|\\bcrash|\\bseit jahren\\b|so (stark|schwach|hoch|tief|niedrig) wie",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern RISE = Pattern.compile("\\b(gewann(en)?|gewonnen|gewinnt|gewinnen|gewinn(e|en)?|zugelegt|zulegen|zulegte|legte(n)? (?:[^,.;]|[.,]\\d)*\\bzu|legt (?:[^,.;]|[.,]\\d)*\\bzu|legen (?:[^,.;]|[.,]\\d)*\\bzu|stieg(en)?|gestiegen|steigt|steigen|anstieg"
            + "|plus|höher|fester|kletter(t|te|ten|n)|geklettert|aufwärts|erholt(e|en)?|sprang(en)?|gesprungen|teurer|verteuert(e|en)?|zog(en)? an|angezogen|aufgewertet|mehr)\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern FALL = Pattern.compile("\\b(verlor(en)?|verliert|verlieren|verlust(e|en)?|nachgegeben|nachgeben|nachgab(en)?|gab(en)? (?:[^,.;]|[.,]\\d)*\\bnach|gibt (?:[^,.;]|[.,]\\d)*\\bnach|geben (?:[^,.;]|[.,]\\d)*\\bnach|fiel(en)?|gefallen|fällt|fallen|minus|tiefer|niedriger"
            + "|schwächer|sank(en)?|gesunken|sinkt|sinken|rutscht(e|en)?|gerutscht|abwärts|rückgang|rückgänge|einbruch|eingebrochen|brach(en)? (?:[^,.;]|[.,]\\d)*\\bein|eingebüßt|büßte(n)? (?:[^,.;]|[.,]\\d)*\\bein|billiger|verbilligt(e|en)?|abgegeben|weniger)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern CLAUSE = Pattern.compile("[,;:–]|\\s(?:und|während|aber|doch|dagegen|jedoch|sondern|wohingegen)\\s");
    private static final Pattern DAY_WORD = Pattern.compile("\\b(heute|gestern|vorgestern|übermorgen|montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag)(?:s|abend|morgen|nachmittag|mittag|früh)?\\b|(?<![Hh]eute |[Gg]estern |[Aa]m |[Jj]eden |[Dd]iesen )\\b(morgen)\\b|^(Morgen)\\b",
            Pattern.UNICODE_CASE);
    private static final Pattern DAY_WORD_CAPITAL = Pattern.compile("\\b(Heute|Gestern|Vorgestern|Übermorgen|Montag|Dienstag|Mittwoch|Donnerstag|Freitag|Samstag|Sonnabend|Sonntag)(?:s|abend|morgen|nachmittag|mittag|früh)?\\b");
    private static final int MOST_EVIDENCE = 6;

    private final List<DailyFact> facts;
    private final Collection<String> strangers;
    private final LocalDate today;
    private final Function<String, Set<String>> countriesNamed;
    private final Set<String> countries = new HashSet<>();
    private final String all;

    /**
     * @param facts          every statement the model was given
     * @param strangers      names of companies and indexes the program knows; one that no statement names must not turn up
     * @param today          the day of the report
     * @param countriesNamed the countries a text names, as ISO codes
     */
    SentenceCheck(List<DailyFact> facts, Collection<String> strangers, LocalDate today, Function<String, Set<String>> countriesNamed) {
        this.facts = List.copyOf(facts);
        this.today = today;
        this.countriesNamed = countriesNamed;
        Set<String> known = new HashSet<>();
        StringBuilder text = new StringBuilder();
        for (DailyFact fact : facts) {
            fact.names().forEach(name -> known.add(name.toLowerCase(Locale.GERMAN)));
            text.append(DailyText.plain(fact.statement())).append(' ').append(String.join(" ", fact.names())).append('\n');
        }
        all = text.toString();
        this.strangers = strangers.stream().filter(name -> name != null && name.length() >= 3 && !known.contains(name.toLowerCase(Locale.GERMAN)))
                .filter(name -> DailyNames.find(all, name) < 0).distinct().toList();
        countries.addAll(countriesNamed.apply(all));
        countries.addAll(Set.of("US", "DE", "EU"));
    }

    /** @param text one part as the model wrote it, statements cited as "[M1]" */
    Result part(String text) {
        List<DailySentence> kept = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        Set<DailyFact> before = new LinkedHashSet<>();
        for (String written : ReportSentences.of(joined(text))) {
            Set<DailyFact> cited = new LinkedHashSet<>();
            Matcher marks = CITED.matcher(written);
            while (marks.find()) for (String id : marks.group(1).split("\\s*[,;+]\\s*")) facts.stream().filter(fact -> fact.id().equals(id)).forEach(cited::add);
            String sentence = clean(CITED.matcher(written).replaceAll(""));
            if (sentence.length() < 3) continue;
            Set<DailyFact> named = named(sentence);
            // "Er steht bei …" goes on about whoever the sentence before spoke of.
            Set<DailyFact> about = new LinkedHashSet<>(named.isEmpty() ? before : named);
            about.addAll(cited);
            String reason = refuse(sentence, about, cited, named);
            if (reason.isEmpty()) {
                kept.add(new DailySentence(DailyText.tied(sentence), evidence(sentence, about, cited)));
                if (!named.isEmpty() || !cited.isEmpty()) before = about;
            } else {
                dropped.add(sentence + " (" + reason + ")");
            }
        }
        return new Result(kept, dropped);
    }

    /** The marks behind a full stop belong to the sentence before: "… 0,6 %. [M1] Der …" */
    private static String joined(String text) {
        return text == null ? "" : text.replaceAll("([.!?])((?:\\s*\\[[A-Z]\\d{1,2}(?:\\s*[,;+]\\s*[A-Z]\\d{1,2})*])+)", "$2$1");
    }

    private static String clean(String text) {
        return text.replaceAll("[*_#`]+", "").replaceAll("^\\s*(?:[-•·]|\\d+[.)])\\s+", "").replaceAll("\\s+([.,;:!?])", "$1").replaceAll("\\s+", " ").strip();
    }

    private Set<DailyFact> named(String sentence) {
        Set<DailyFact> named = new LinkedHashSet<>();
        for (DailyFact fact : facts) if (!fact.names().isEmpty() && DailyNames.find(sentence, fact.names()) >= 0) named.add(fact);
        return named;
    }

    /** Why the sentence cannot stand; empty when it can. */
    private String refuse(String sentence, Set<DailyFact> about, Set<DailyFact> cited, Set<DailyFact> named) {
        // Names are compared letter by letter: "Visa" is a company, "visa" in "Bauvisa" is not.
        for (String stranger : strangers) if (sentence.contains(stranger) && DailyNames.find(sentence, stranger) >= 0) return stranger + " steht in keinem Baustein";
        Matcher claim = CLAIM.matcher(sentence);
        while (claim.find()) if (!all.toLowerCase(Locale.GERMAN).contains(claim.group().toLowerCase(Locale.GERMAN))) return "„" + claim.group() + "“ ist nicht belegt";
        Matcher quote = QUOTE.matcher(sentence);
        while (quote.find()) if (!squeezed(all).contains(squeezed(quote.group(1)))) return "das Zitat steht in keinem Baustein";
        for (String country : countriesNamed.apply(sentence)) if (!countries.contains(country)) return "das Land steht in keinem Baustein";
        String bare = withoutNames(sentence, about);
        List<Figures.Figure> figures = Figures.of(bare);
        // A figure may stand in a statement about nobody in particular, or in one about whoever the sentence names.
        List<DailyFact> open = new ArrayList<>(about);
        if (named.isEmpty() && cited.isEmpty()) facts.stream().filter(fact -> fact.subject().isEmpty()).forEach(open::add);
        for (Figures.Figure figure : figures) {
            List<DailyFact> behind = open.stream().filter(fact -> states(fact, figure)).toList();
            if (behind.isEmpty()) {
                boolean anywhere = facts.stream().anyMatch(fact -> states(fact, figure));
                String shown = bare.substring(figure.begin(), Math.min(figure.end(), bare.length())).strip();
                return anywhere ? shown + " gehört zu etwas anderem" : shown + " steht in keinem Baustein";
            }
            String way = direction(sentence, bare, figure, behind);
            if (!way.isEmpty()) return way;
        }
        return days(sentence, open, !figures.isEmpty());
    }

    /** The names of the subjects are taken out first: the 500 in "S&P 500" is no figure. Their place stays, so positions hold. */
    private static String withoutNames(String sentence, Collection<DailyFact> facts) {
        String text = DailyText.plain(sentence);
        List<String> names = facts.stream().flatMap(fact -> fact.names().stream()).filter(name -> name.matches(".*\\d.*")).distinct()
                .sorted(java.util.Comparator.comparingInt(String::length).reversed()).toList();
        for (String name : names) {
            for (int at = DailyNames.find(text, name); at >= 0; at = DailyNames.find(text, name)) {
                text = text.substring(0, at) + "·".repeat(name.length()) + text.substring(at + name.length());
            }
        }
        return text;
    }

    private boolean states(DailyFact fact, Figures.Figure figure) {
        for (Figures.Figure stated : Figures.of(withoutNames(fact.statement(), List.of(fact)))) if (stated.same(figure)) return true;
        for (Figures.Figure stated : Figures.of(fact.level())) if (stated.same(figure)) return true;
        if (figure.unit() == Figures.Unit.DATE) return fact.day() != null && figure.value().intValue() == fact.day().getMonthValue() * 100 + fact.day().getDayOfMonth();
        if (figure.unit() == Figures.Unit.CLOCK) return fact.time() != null && figure.value().intValue() == fact.time().getHour() * 100 + fact.time().getMinute();
        return false;
    }

    /** Tells a rise from a fall: the words around a move have to fit its sign. */
    private static String direction(String sentence, String bare, Figures.Figure figure, List<DailyFact> behind) {
        if (figure.unit() != Figures.Unit.PERCENT) return "";
        List<Double> changes = behind.stream().filter(fact -> fact.change() != null && Figures.of(DailyText.percent(fact.change())).stream().anyMatch(figure::same))
                .map(DailyFact::change).toList();
        if (changes.isEmpty()) return "";
        boolean up = changes.stream().allMatch(change -> change > 0);
        boolean down = changes.stream().allMatch(change -> change < 0);
        if (!up && !down) return "";
        String wrong = "die Richtung stimmt nicht";
        if (figure.sign() != 0) return (figure.sign() > 0) == up ? "" : wrong;
        String clause = clause(bare, figure);
        boolean rise = RISE.matcher(clause).find();
        boolean fall = FALL.matcher(clause).find();
        if (!rise && !fall) {
            rise = RISE.matcher(sentence).find();
            fall = FALL.matcher(sentence).find();
        }
        return up && fall && !rise || down && rise && !fall ? wrong : "";
    }

    private static String clause(String text, Figures.Figure figure) {
        int begin = 0;
        int end = text.length();
        Matcher cuts = CLAUSE.matcher(text);
        while (cuts.find()) {
            // The comma of a number is none of a sentence.
            if (cuts.group().equals(",") && cuts.end() < text.length() && Character.isDigit(text.charAt(cuts.end()))) continue;
            if (cuts.end() <= figure.begin()) begin = cuts.end();
            else if (cuts.start() >= figure.end()) {
                end = cuts.start();
                break;
            }
        }
        return text.substring(begin, end);
    }

    /** Days the sentence names have to be the days of the statements it speaks of. */
    private String days(String sentence, Collection<DailyFact> about, boolean figures) {
        Set<String> wanted = new LinkedHashSet<>();
        for (Pattern pattern : List.of(DAY_WORD, DAY_WORD_CAPITAL)) {
            Matcher words = pattern.matcher(sentence);
            while (words.find()) {
                for (int group = 1; group <= words.groupCount(); group++) if (words.group(group) != null) wanted.add(words.group(group).toLowerCase(Locale.GERMAN));
            }
        }
        for (String day : wanted) {
            boolean near = day.equals("heute") || day.equals("gestern");
            if (near && !figures) continue;
            Collection<DailyFact> asked = about.isEmpty() ? facts : about;
            if (asked.stream().noneMatch(fact -> speaksOf(fact, day))) return "„" + day + "“ passt zu keinem Baustein";
        }
        return "";
    }

    private boolean speaksOf(DailyFact fact, String day) {
        String statement = DailyText.plain(fact.statement()).toLowerCase(Locale.GERMAN);
        if (statement.matches("(?s).*\\b" + Pattern.quote(day) + ".*")) return true;
        if (fact.day() != null) {
            long ahead = java.time.temporal.ChronoUnit.DAYS.between(today, fact.day());
            // "Am Freitag" is the coming or the last one, not the Friday in six weeks.
            if (Math.abs(ahead) <= 8 && DailyText.weekday(fact.day()).toLowerCase(Locale.GERMAN).equals(day)) return true;
            return switch (day) {
                case "heute" -> ahead == 0;
                case "gestern" -> ahead == -1;
                case "vorgestern" -> ahead == -2;
                case "morgen" -> ahead == 1;
                case "übermorgen" -> ahead == 2;
                default -> false;
            };
        }
        // A statement that names no day speaks of now.
        return day.equals("heute") && !statement.contains("gestern") && !statement.matches("(?s).*\\bam (montag|dienstag|mittwoch|donnerstag|freitag)\\b.*");
    }

    private List<String> evidence(String sentence, Set<DailyFact> about, Set<DailyFact> cited) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        cited.forEach(fact -> ids.add(fact.id()));
        List<Figures.Figure> figures = Figures.of(withoutNames(sentence, about));
        for (DailyFact fact : about) if (figures.stream().anyMatch(figure -> states(fact, figure))) ids.add(fact.id());
        if (ids.isEmpty()) about.forEach(fact -> ids.add(fact.id()));
        return ids.stream().filter(id -> !id.isEmpty()).limit(MOST_EVIDENCE).toList();
    }

    private static String squeezed(String text) {
        return DailyText.plain(text).toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{Nd}]+", " ").strip();
    }
}
