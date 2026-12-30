package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.news.HeadlineLanguage;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What to search for to hear more about what a headline tells: a few words a news search understands, as a proposal for
 * whoever wants to follow the matter. In a German headline these are its nouns, which have a capital letter; in another
 * one the names, and long words where there are too few of them.
 */
public final class StoryTopic {
    private static final int MOST = 3, FEW = 2, LONG = 7;

    /** They begin a headline or stand in many of them, and a search for them finds everything. */
    private static final Set<String> SAYS_NOTHING = Set.of(("""
            der die das den dem des ein eine einer eines einem einen kein keine und oder aber auch als bei beim bis für gegen im in ins ist
            mit nach neu neue neuen neuer neues nicht noch nun nur ob ohne seit sich so trotz über um unter vom von vor wann warum was weil
            wegen weiter weitere wenn wer wie wieder wird wo zu zum zur zwei drei vier fünf mehr viele alle erste ersten erster erstes
            letzte großer große gute heute gestern morgen jetzt laut statt während zwischen schon doch hier dort dann damit
            the and for from with after before over under into why what when who how new more says say will has have are its this that than amid
            against about could would should still first last
            prozent punkte euro cent dollar mrd mio milliarde milliarden million millionen tausend uhr tag tage tagen woche wochen monat monate
            monaten jahr jahre jahren quartal halbjahr montag dienstag mittwoch donnerstag freitag samstag sonntag januar februar märz april
            mai juni juli august september oktober november dezember percent billion billions millions monday tuesday wednesday thursday friday
            aktie aktien aktionäre anleger analyst analysten anlage börse börsen börsianer experten kurs kurse kursziel händler handel
            bericht berichte medien zeitung zeitungen kreise insider presse meldung meldungen nachricht nachrichten überblick ausblick
            rückblick analyse kommentar update roundup tagesvorschau pressestimmen thema wochenausblick zusammenfassung schluss
            ag se inc corp plc ltd gmbh kgaa co""").strip().split("\\s+"));

    private StoryTopic() {
    }

    /** @return up to three words of the headline in their order; empty when none of them would narrow a search */
    public static String of(String headline) {
        String text = headline == null ? "" : headline.strip();
        // "Aktien Frankfurt: …" and "Zölle: …": what stands before the colon files the headline, the news stand behind it.
        int colon = text.lastIndexOf(": ");
        String told = colon < 0 ? text : text.substring(colon + 2);
        // Only there a word with a small letter can be a noun.
        boolean foreign = HeadlineLanguage.foreign(text);
        Set<String> words = words(told, foreign);
        if (words.size() < FEW && colon >= 0) {
            words = new LinkedHashSet<>(words(text.substring(0, colon), foreign));
            words.addAll(words(told, foreign));
        }
        return String.join(" ", words.stream().limit(MOST).toList());
    }

    private static Set<String> words(String text, boolean foreign) {
        List<String> all = new ArrayList<>();
        for (String part : text.split("[\\s/]+")) {
            String word = part.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", "").replaceAll("['’]s$", "");
            if (word.length() < 2 || word.chars().anyMatch(Character::isDigit) || SAYS_NOTHING.contains(word.toLowerCase(Locale.ROOT))) continue;
            all.add(word);
        }
        Set<String> named = new LinkedHashSet<>();
        for (String word : all) if (Character.isUpperCase(word.charAt(0))) named.add(word);
        if (named.size() >= FEW || !foreign) return named;
        Set<String> longer = new LinkedHashSet<>();
        for (String word : all) if (named.contains(word) || word.length() >= LONG) longer.add(word);
        return longer;
    }
}
