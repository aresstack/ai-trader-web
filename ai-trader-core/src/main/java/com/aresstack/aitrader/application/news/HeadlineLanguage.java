package com.aresstack.aitrader.application.news;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Whether a headline is written in German. The sources rarely say so, and what is German already must not cost
 * anything to translate. Judged by small words, the usual words of stock market news and by letters; words both
 * languages know ("was", "die", "will", "plant", "Fed", "Deal") count for neither.
 */
public final class HeadlineLanguage {
    private static final Pattern WORDS = Pattern.compile("[^\\p{L}']+");
    private static final Pattern UMLAUT = Pattern.compile("[äöüßÄÖÜ]");
    private static final Pattern GERMAN_ENDING = Pattern.compile(".{3,}(ung|ungen|keit|heit|schaft|lich|liche|lichen|licher|ische|ischen|ischer|igen|iert|ieren)");
    private static final Pattern ENGLISH_ENDING = Pattern.compile(".{2,}(ing|'s|ly)");
    /** End like English words and stand in German headlines all the same. */
    private static final Set<String> BORROWED = words("holding banking rating trading leasing marketing screening ranking training streaming recycling catering "
            + "timing boeing booking beijing jinping sterling starling");

    private static final String GERMAN = "der das den dem des und für mit von nach bei auf im ein eine einen einem einer eines ist sind wird werden wurde "
            + "haben hatte soll sollen sollte muss müssen kann können könnte darf dürfen dürfte wollen gibt nimmt setzt stellt hält lässt führt holt zeigt "
            + "wie nicht noch auch vor zum zur über unter gegen wegen durch aus sich als nur mehr weniger wieder weiter seit bis ab zwischen trotz ohne "
            + "um zu es sie ihr ihre sein seine wir uns kein keine schon jetzt heute gestern morgen neue neuer neues neuen erste ersten jahr jahre jahren "
            + "monat woche prozent milliarde milliarden millionen aktie aktien aktionäre anleger kurs kurse kursziel börse börsen "
            + "steigt steigen stieg gestiegen fällt fallen fiel sinkt sinken sank gewinnt verliert verlieren legt legen hebt heben senkt senken kürzt erhöht "
            + "bestätigt übernimmt meldet melden planen kauft kaufen verkauft verkaufen startet stoppt baut streicht klagt droht drohen warnt "
            + "warnen rechnet rechnen erwartet erwarten bleibt bleiben kommt geht macht sieht bricht springt klettert rutscht zieht treibt belastet hofft "
            + "steht stehen fordert kündigt einigt prüft schafft verdient schreibt verbucht wächst schrumpft leidet dreht erreicht beendet beginnt endet schließt eröffnet "
            + "zahlen gewinn gewinne umsatz ergebnis prognose streik ausblick quartal halbjahr geschäftsjahr zinsen leitzins notenbank ezb bundesbank zölle "
            + "übernahme auftrag aufträge klage vorstand aufsichtsrat konzern unternehmen handel handelsstart handelsschluss rekordhoch markt märkte ölpreis "
            + "goldpreis dividende analysten hauptversammlung meldung nachbörslich vorbörslich fokus kreise presse studie umfrage einigung regierung präsident "
            + "usa deutschland frankreich europa schwach schwache starke starker deutlich leicht höher niedriger besser schlechter knapp rund kaum";
    private static final String ENGLISH = "the and of to for with after as on from is are its by at amid over into says said than that this what why how who when "
            + "where could would should may might has have had been be being up down out off new more less but not no our your their his her it they we you "
            + "stock stocks share shares market markets price prices earnings revenue sales profit profits loss losses quarter quarterly year years month week "
            + "beat beats miss misses tops raises raise cut cuts rise rises fall falls jump jumps drop drops soar soars slide slides slip slips gain gains "
            + "plunge plunges surge surges climb climbs tumble tumbles rallies record high low higher lower buy sell hold upgrade upgraded downgrade "
            + "downgraded target forecast outlook guidance growth rate rates tariff tariffs trade launches launch announces announce announced reports "
            + "reported results investors investor analysts shareholders company companies billion trillion percent chief names plans expects sees against "
            + "between before under about ahead first second third best worst big bigger strong weak set hit hits near opens close closes "
            + "agrees agree approves approval wins win lawsuit sues sued probe orders maker supply demand oil weighs weigh threatens signals holds unveils "
            + "partnership acquires acquire acquisition offering dividend simulated headline economy economic president court rules talks merger spending "
            + "unchanged survey here there these those some any now next takes take lead leads election vote votes government american "
            + "british french german chinese european japanese russian sanctions strikes attack attacks killed storm earthquake airline airlines lender "
            + "drugmaker carmaker automaker chipmaker retailer giant warns considers seeks faces adds builds begins ends starts posts delays expands invests "
            + "urges calls moves turns looks keeps gets makes gives puts shows leaves returns boost boosts slashes halts suspends bans blocks fined worth "
            + "nearly almost amid because despite during while without within workers customers users billionaire billionaires money tax taxes";
    private static final Map<String, Set<String>> OTHERS = Map.of(
            "fr", words("le la les des du et une dans pour sur avec est sont aux ses leur cette ce qui que après contre plus hausse baisse bourse actions milliards"),
            "es", words("el los las del una con por para sus más tras sube baja bolsa acciones millones según pero como este esta"),
            "it", words("il gli della delle dei degli di che per con una nel nella sul sono dopo più borsa azioni miliardi rialzo ribasso"),
            "nl", words("het een voor aan bij naar zijn niet meer aandelen koers beurs miljard winst omzet stijgt daalt"));

    private static final Set<String> GERMAN_WORDS = words(GERMAN);
    private static final Set<String> ENGLISH_WORDS = words(ENGLISH);

    private HeadlineLanguage() {
    }

    /** The language as ISO 639-1 code; empty when the words do not tell, e.g. for a row of names. */
    public static String of(String text) {
        if (text == null || text.isBlank()) return "";
        Map<String, Integer> points = new HashMap<>();
        if (UMLAUT.matcher(text).find()) points.merge("de", 2, Integer::sum);
        for (String written : WORDS.split(text)) {
            String word = written.toLowerCase(Locale.ROOT);
            if (word.length() < 2) continue;
            if (GERMAN_WORDS.contains(word)) points.merge("de", 1, Integer::sum);
            else if (GERMAN_ENDING.matcher(word).matches() || word.length() >= 16) points.merge("de", 1, Integer::sum);
            if (ENGLISH_WORDS.contains(word)) points.merge("en", 1, Integer::sum);
            else if (!BORROWED.contains(word) && ENGLISH_ENDING.matcher(word).matches()) points.merge("en", 1, Integer::sum);
            OTHERS.forEach((language, words) -> {
                if (words.contains(word)) points.merge(language, 1, Integer::sum);
            });
        }
        String best = "";
        int most = 0;
        boolean tied = false;
        for (Map.Entry<String, Integer> one : points.entrySet()) {
            if (one.getValue() > most) {
                most = one.getValue();
                best = one.getKey();
                tied = false;
            } else if (one.getValue() == most) {
                tied = true;
            }
        }
        if (!tied) return best;
        // Nobody pays for a doubt: with as many German words as others the headline is left as it is.
        return points.getOrDefault("de", 0) == most ? "de" : points.getOrDefault("en", 0) == most ? "en" : best;
    }

    /** True when the headline is certainly written in another language than German. */
    public static boolean foreign(String text) {
        String language = of(text);
        return !language.isEmpty() && !language.equals("de");
    }

    private static Set<String> words(String list) {
        return new HashSet<>(java.util.List.of(list.split("\\s+")));
    }
}
