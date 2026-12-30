package demo.ui.fx.setup.report;

import com.aresstack.aitrader.application.workspace.PanelGroup;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.Instrument;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes out of a text what concerns the user alone, before it goes into a problem report: keys and logins, numbers of
 * accounts, the names of the user and of the computer, what the user searched for or said, and amounts of money. Which
 * securities are meant can be left out as well. Each piece leaves a word in square brackets, so that the text stays
 * readable and one sees that something is missing; a security is called "Wertpapier 3" wherever it is mentioned.
 *
 * <p>Rather too much goes than too little: a number long enough for an account is taken for one. Thread-safe.
 */
public final class PersonalData {
    /** What a piece is about, and the word that stands for it. */
    public enum Kind {
        ACCESS("Zugang"), ACCOUNT("Konto"), NUMBER("Nummer"), USER("Benutzer"), COMPUTER("Rechner"), MAIL("E-Mail"),
        ADDRESS("Adresse"), WORDS("Text"), AMOUNT("Betrag"), SECURITY("Wertpapier");

        private final String word;

        Kind(String word) {
            this.word = "[" + word + "]";
        }

        /** What stands in the text instead. */
        String word() {
            return word;
        }
    }

    /**
     * What is known to be personal in the running program.
     *
     * @param accounts   the numbers of the user's depots
     * @param securities those the user holds, watches or looks at
     * @param user       the name the user is signed in with at the computer
     * @param computer   the name of the computer
     * @param home       the user's folder
     * @param limits     how much the user puts into one trade and wants to lose with it at most; a window says so without being about the depot
     */
    public record Known(Collection<String> accounts, Collection<Instrument> securities, String user, String computer, String home, Collection<BigDecimal> limits) {
        public Known {
            accounts = List.copyOf(accounts);
            securities = List.copyOf(securities);
            user = user == null ? "" : user.strip();
            computer = computer == null ? "" : computer.strip();
            home = home == null ? "" : home.strip();
            limits = List.copyOf(limits);
        }

        /** With the names this computer goes by. */
        public static Known here(Collection<String> accounts, Collection<Instrument> securities, Collection<BigDecimal> limits) {
            String computer = System.getenv("COMPUTERNAME");
            return new Known(accounts, securities, System.getProperty("user.name"),
                    computer == null ? System.getenv("HOSTNAME") : computer, System.getProperty("user.home"), limits);
        }
    }

    /** Everything a log must not say. */
    static final Set<Kind> ALL = Set.copyOf(EnumSet.allOf(Kind.class));
    /** What of that is looked for in the words of a window. There a price is no amount of the user's, and quotation marks belong to a label. */
    static final Set<Kind> PRIVATE = Set.of(Kind.ACCESS, Kind.ACCOUNT, Kind.MAIL, Kind.USER, Kind.COMPUTER);
    static final Set<Kind> SECURITIES = Set.of(Kind.SECURITY);

    /** What is left out finds itself in the text again: "[Zugang]", "Wertpapier 3". */
    static final Pattern STAND_IN = Pattern.compile("\\[(?:Zugang|Konto|Nummer|Benutzer|Rechner|E-Mail|Adresse|Text|Betrag)]|" + StandIns.WORD + "\\d+");

    /**
     * One way something personal is written.
     *
     * @param group  the part that goes
     * @param really a second look at that part, for what the pattern alone cannot tell
     */
    private record Rule(Kind kind, Pattern pattern, int group, Predicate<String> really) {
        String clean(String text) {
            Matcher matcher = pattern.matcher(text);
            StringBuilder said = null;
            int copied = 0;
            while (matcher.find()) {
                if (matcher.start(group) < 0 || !really.test(matcher.group(group))) continue;
                if (said == null) said = new StringBuilder(text.length());
                said.append(text, copied, matcher.start(group)).append(kind.word());
                copied = matcher.end(group);
            }
            return said == null ? text : said.append(text, copied, text.length()).toString();
        }
    }

    private static Rule rule(Kind kind, String pattern, int group, Predicate<String> really) {
        return new Rule(kind, Pattern.compile(pattern), group, really);
    }

    private static Rule rule(Kind kind, String pattern, int group) {
        return rule(kind, pattern, group, found -> true);
    }

    /** What a value is not that only says whether there is one. */
    private static final String NO_VALUE = "(?!(?:null|true|false|none|missing|fehlt|leer|yes|no|ja|nein)\\b|\\[)";
    /** 12, 12.34, 1.234,56, 1 234,56 */
    private static final String NUMBER = "([+−-]?(?:\\d{1,3}(?:[ .,'\\u00a0\\u202f]\\d{3})+(?:[.,]\\d+)?|\\d+(?:[.,]\\d+)?))";
    /** Quoted in the log, but the program's own words: the names of its windows and pages. */
    private static final Set<String> OWN_WORDS = ownWords();
    /** Names an account has on many computers and that are ordinary words in a log. */
    private static final Set<String> NOBODY = Set.of("user", "users", "admin", "administrator", "root", "benutzer", "gast", "guest", "home", "test",
            "demo", "desktop", "windows", "local", "java", "default", "public", "aitrader");

    /** In this order: what a rule has replaced the next one does not find any more. */
    private static final List<Rule> RULES = List.of(
            rule(Kind.ACCESS, "://([^\\s/@\"]+)@", 1),
            rule(Kind.ACCESS, "(?i)[\\w.-]*(?:api[_-]?key|access[_-]?key|secret|token|passwor[dt]|passwd|passphrase|kennwort|authorization|credential|"
                    + "signature|jsessionid|session[_-]?id|cookie|zugangsnummer|zugangsdaten|schlüssel)[\\w.-]*[\"']?\\s*[=:]\\s*[\"']?" + NO_VALUE
                    + "((?:(?:bearer|basic) )?[^\\s\"',;&)\\]}]{3,})", 1),
            rule(Kind.ACCESS, "(?i)\\b(?:bearer|basic) ([a-z0-9._~+/=-]{12,})", 1),
            rule(Kind.ACCESS, "(?i)\\b(?:pin|tan|phototan)\\b\\s*[:=]?\\s*(\\d{4,})", 1),
            rule(Kind.ACCESS, "\\b(?:(?:sk|pk|rk|gsk|hf|ghp|gho|ghs|ghu|github_pat|glpat|xox[abprs])[-_][\\w-]{8,}|AIza[\\w-]{16,}|eyJ[\\w-]{8,}(?:\\.[\\w-]+){1,2})", 0),
            rule(Kind.ACCESS, "(?<![\\w-])[\\w-]{20,}(?![\\w-])", 0, PersonalData::random),
            rule(Kind.ACCOUNT, "\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,3})?\\b", 0, PersonalData::iban),
            rule(Kind.ACCOUNT, "(?i)\\b(?:depot|konto|verrechnungskonto|account|kunde|kunden|order|auftrag|auftrags)(?:[- ]?(?:nummer|nr\\.?|number|id))?[ :=#]{1,3}(\\d{5,})\\b", 1),
            rule(Kind.MAIL, "[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)*\\.[A-Za-z]{2,}", 0),
            // What a page was asked for, and what the user typed, said or gave as a name.
            rule(Kind.WORDS, "[?&][\\w.%-]+=(?!\\[)([^&\\s\"'<>)]+)", 1),
            rule(Kind.WORDS, "„([^“”\"\\n]{1,2000})[“”\"]", 1, said -> !OWN_WORDS.contains(said.strip().toLowerCase(Locale.GERMAN))),
            rule(Kind.WORDS, "(?i)\\b(?:suche|search|query|frage|treffer zu|titel|title|name)\\b[^\"\\n]{0,20}\"([^\"\\n]{1,2000})\"", 1),
            rule(Kind.WORDS, "(?i)\\bsuche nach (?!\\[|„)(.+?)(?= beim broker|: |$)", 1),
            rule(Kind.WORDS, "(?i)\\bkeepass[\\w-]*\\s+(?:angelegt|geändert|gelöscht|gelesen|gefunden)\\s*:\\s*(.+)$", 1),
            rule(Kind.WORDS, "(?i)\\bpairing für (.+)$", 1),
            rule(Kind.AMOUNT, "(?<![\\w.,])" + NUMBER + "[ \\u00a0\\u202f]?(?:€|\\$|£|EUR|USD|CHF|GBP|Euro|Dollar|Stück|Stk\\.?)(?![\\p{L}\\d/])", 1),
            rule(Kind.AMOUNT, "(?<![\\p{L}\\d/])(?:€|\\$|£|EUR|USD|CHF|GBP)[ \\u00a0\\u202f]?" + NUMBER + "(?!\\d)", 1),
            // This computer itself says nothing about the user, and 21.0.13.1+2 is a version of Java.
            rule(Kind.ADDRESS, "(?<![\\w.])(?!127\\.|0\\.0\\.0\\.0)((?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d))(?![\\w.]*\\d|\\+\\d)", 1),
            rule(Kind.ADDRESS, "(?i)(?<![\\w:-])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![\\w:-])", 0),
            // Milliseconds since 1970 are a time, not an account.
            rule(Kind.NUMBER, "(?<![\\w.,:/+@-])(?!1[5-9]\\d{11}(?!\\d))(\\d{7,})(?![\\w]|[.,:-]\\d)", 1));

    /** A step of a stack trace names nothing but the program's own parts. */
    private static final Pattern STEP = Pattern.compile("\\s+(?:at [\\w.$/<>@-]+\\(.*\\)|(?:…|\\.\\.\\.) \\d+ more|- locked .*)\\s*");
    private static final Pattern OTHER_HOME = Pattern.compile("(?i)(?<![\\w.])(?:[a-z]:)?[\\\\/]+(?:users|benutzer|home)[\\\\/]+(?!public\\b|default\\b)[^\\\\/\\s:*?\"<>|'„“”),;\\]]+");

    private final Pattern home;
    private final List<Rule> depots = new ArrayList<>();
    private final List<Rule> names = new ArrayList<>();
    private final StandIns securities;
    private final List<Pattern> limits;

    public PersonalData(Known known) {
        home = home(known.home());
        List<String> accounts = new ArrayList<>(known.accounts());
        accounts.removeIf(number -> number == null || number.strip().length() < 4);
        accounts.sort(Comparator.comparingInt(String::length).reversed());
        for (String number : accounts) depots.add(rule(Kind.ACCOUNT, "(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(number.strip()) + "(?![\\p{L}\\p{N}])", 0));
        if (known.computer().length() >= 3) names.add(word(Kind.COMPUTER, known.computer()));
        if (known.user().length() >= 3 && !NOBODY.contains(known.user().toLowerCase(Locale.ROOT))) names.add(word(Kind.USER, known.user()));
        securities = new StandIns(known.securities());
        limits = known.limits().stream().map(PersonalData::euros).toList();
    }

    /** 750 €, 1.750 € or 1750,00 EUR */
    private static Pattern euros(BigDecimal amount) {
        String whole = String.format(Locale.GERMANY, "%,d", amount.toBigInteger()), cents = String.format("%02d", amount.remainder(BigDecimal.ONE).movePointRight(2).intValue());
        return Pattern.compile("(?<![\\d.,])" + whole.replace(".", "\\.?") + (cents.equals("00") ? "(?:,00)?" : "," + cents) + "[ \\u00a0\\u202f]?(?:€|EUR|Euro)");
    }

    private static Rule word(Kind kind, String name) {
        return rule(kind, "(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])", 0);
    }

    /** The user's folder, whichever way its path is written. */
    private static Pattern home(String folder) {
        if (folder.length() < 4) return null;
        StringBuilder pattern = new StringBuilder("(?iu)");
        for (String part : folder.split("[\\\\/]+")) {
            if (part.isEmpty()) continue;
            if (pattern.length() > 5 || folder.startsWith("/") || folder.startsWith("\\")) pattern.append("[\\\\/]+");
            pattern.append("(?:").append(Pattern.quote(part)).append('|').append(Pattern.quote(part.replace(" ", "%20"))).append(')');
        }
        return Pattern.compile(pattern.append("(?![\\p{L}\\p{N}_-])").toString());
    }

    /** The text without everything personal, and without the securities if wanted. */
    public String clean(String text, boolean withoutSecurities) {
        if (withoutSecurities) return clean(text, ALL);
        Set<Kind> kinds = EnumSet.copyOf(ALL);
        kinds.remove(Kind.SECURITY);
        return clean(text, kinds);
    }

    String clean(String text, Set<Kind> kinds) {
        if (text == null || text.isBlank() || STEP.matcher(text).matches()) return text;
        String said = text;
        if (kinds.contains(Kind.USER)) {
            if (home != null) said = home.matcher(said).replaceAll("~");
            said = OTHER_HOME.matcher(said).replaceAll("~");
        }
        // What is known by its name first: a depot is one, whatever its number looks like.
        for (Rule rule : depots) if (kinds.contains(rule.kind())) said = rule.clean(said);
        if (kinds.contains(Kind.SECURITY)) said = securities.instead(said);
        for (Rule rule : RULES) if (kinds.contains(rule.kind())) said = rule.clean(said);
        // The user's name last, it is also part of addresses.
        for (Rule rule : names) if (kinds.contains(rule.kind())) said = rule.clean(said);
        return said;
    }

    /** Whether something of these kinds is in the text. */
    boolean in(String text, Set<Kind> kinds) {
        return text != null && !text.isBlank() && !clean(text, kinds).equals(text);
    }

    /** What a text says beside the names of the user's securities: a warrant has its strike and its last day in its name. */
    String besideNames(String text) {
        return STAND_IN.matcher(securities.known(text)).replaceAll("");
    }

    /** Whether the user has set how much to put into a trade or to lose with it. */
    boolean limited() {
        return !limits.isEmpty();
    }

    /** Whether it names one of these amounts. */
    boolean limit(String text) {
        return text != null && limits.stream().anyMatch(limit -> limit.matcher(text).find());
    }

    /** Whether nobody would have chosen this name: it changes between letters and figures all the time, or is a long row of hexadecimal figures. */
    private static boolean random(String word) {
        String bare = word.replaceAll("[_-]", "");
        if (bare.length() >= 32 && bare.chars().allMatch(c -> Character.digit(c, 16) >= 0)) return true;
        int changes = 0;
        for (int i = 1; i < bare.length(); i++) if (Character.isDigit(bare.charAt(i)) != Character.isDigit(bare.charAt(i - 1))) changes++;
        return changes >= 4 && !word.matches("(?:[A-Za-z]+[-_])*\\d{4}-\\d{2}-\\d{2}.*");
    }

    /** ISO 13616: moved around and read as one number it leaves 1 when divided by 97. */
    private static boolean iban(String written) {
        String number = written.replace(" ", "");
        if (number.length() < 15 || number.length() > 34) return false;
        StringBuilder figures = new StringBuilder();
        for (char c : (number.substring(4) + number.substring(0, 4)).toCharArray()) figures.append(Character.digit(c, 36));
        return new BigInteger(figures.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    private static Set<String> ownWords() {
        Set<String> words = new HashSet<>();
        for (PanelKind kind : PanelKind.values()) words.add(kind.label().toLowerCase(Locale.GERMAN));
        for (PanelGroup group : PanelGroup.values()) words.add(group.label().toLowerCase(Locale.GERMAN));
        for (String page : List.of("Einstellungen", "Anmeldung", "Zugänge", "Mein Handel", "Darstellung", "Sicherung", "Berater", "Allgemein", "Daten", "Hilfe"))
            words.add(page.toLowerCase(Locale.GERMAN));
        return Set.copyOf(words);
    }
}
