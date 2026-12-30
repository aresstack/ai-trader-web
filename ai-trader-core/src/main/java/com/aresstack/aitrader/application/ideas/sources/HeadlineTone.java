package com.aresstack.aitrader.application.ideas.sources;

import com.aresstack.aitrader.application.pullback.HeadlineRules;

import java.util.regex.Pattern;

/**
 * Whether a German or English headline is good or bad news for the company it is about, judged by the wording of
 * financial news. It says {@link #OPEN} whenever the words do not settle it; the headline itself is always shown.
 */
enum HeadlineTone {
    GOOD, BAD, OPEN;

    private static final Pattern MISSED = words("verfehlt|enttäusch\\w*|unter (den )?erwartungen|schlechter als erwartet|bricht ein|eingebrochen|einbruch|sinkt|sinken|gesunken|schrumpf\\w*|rückgang"
            + "|rote zahlen|verlust\\w*|halbiert|miss(es|ed)?|fall(s|ing)? short|fell short|disappoint\\w*|below (estimates|expectations|consensus)|declin\\w*|drop(s|ped)?|slump\\w*|plung\\w*|wider loss|net loss");
    private static final Pattern GOOD_NEWS = words(
            // results and forecasts
            "(hebt|erhöht|schraubt|setzt).{0,50}(prognose|ausblick|jahresziel|gewinnziel|umsatzziel|ziele|erwartungen).{0,20}|(prognose|ausblick|jahresziele?|dividende).{0,30}(angehoben|erhöht|nach oben)"
            + "|übertrifft|übertroffen|besser als erwartet|über (den )?erwartungen|rekord(gewinn|umsatz|ergebnis|jahr|quartal|auftrag\\w*|absatz)|(gewinn|umsatz|ergebnis).{0,30}(springt|steigt|legt .{0,12}zu|verdoppelt|klettert|wächst)"
            + "|(raises?|raised|lifts?|lifted|boosts?|boosted|hikes?|hiked|ups).{0,50}(guidance|outlook|forecasts?|targets?|view|dividend|expectations)|(guidance|outlook|forecast) (raised|lifted|boosted)"
            + "|beats?|tops?|topped|exceed(s|ed)?|surpass(es|ed)?|above (estimates|expectations|consensus)|better[- ]than[- ]expected|record (revenue|profit|sales|earnings|quarter|results|orders|deliveries)"
            // money back to the shareholders
            + "|aktienrückkauf\\w*|kauft eigene aktien|(hebt|erhöht).{0,20}dividende|sonderdividende|buyback|(share|stock) repurchase|special dividend"
            // analysts
            + "|hochgestuft|stuft .{0,50} hoch\\b|(hebt|erhöht).{0,40}kursziel|kursziel.{0,30}(angehoben|erhöht)|auf .?(kaufen|buy|overweight|outperform|übergewichten)|upgrad(e|es|ed)|initiat\\w+ .{0,40}(buy|overweight|outperform)"
            // business
            + "|(groß|rahmen|milliarden|millionen|folge)auftrag|(erhält|gewinnt|sichert sich|bekommt).{0,40}(auftrag|aufträge|zuschlag|zulassung|genehmigung)|zulassung (erhalten|erteilt)|empfiehlt zulassung"
            + "|wins?\\b.{0,50}(contract|order|deal|award|approval)|awarded .{0,40}contract|(fda|eu|ema) approv(es|al)|approved by|receives .{0,30}approval|(trial|study|studie).{0,40}(success\\w*|meets|met|positive|erfolgreich)");

    private static final Pattern SETTLED = words("einig\\w*|beigelegt|legt .{0,40}bei|freispruch|abgewiesen|eingestellt|gewinnt|settle[sd]?|settlement|dismiss\\w*|wins?|approv\\w*|zulassung (erhalten|erteilt)|erhält .{0,30}zulassung|clears?|cleared");

    private static Pattern words(String pattern) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + pattern + ")(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    static HeadlineTone of(String headline) {
        String text = headline == null ? "" : headline.strip().replaceAll("\\s+", " ");
        if (text.isEmpty()) return OPEN;
        boolean good = GOOD_NEWS.matcher(text).find();
        boolean bad = bad(HeadlineRules.read(text), text);
        // "Beats estimates but cuts outlook" is both; nobody can say from the headline which one weighs more.
        return good == bad ? OPEN : good ? GOOD : BAD;
    }

    private static boolean bad(HeadlineRules.Reading reading, String text) {
        return switch (reading.kind()) {
            // The wording of these kinds is bad news by itself: a cut outlook, new shares, a failed deal, a downgrade.
            case GUIDANCE, CAPITAL, DEAL, DOWNGRADE -> true;
            case LEGAL -> !SETTLED.matcher(text).find();
            case EARNINGS -> MISSED.matcher(text).find();
            default -> false;
        };
    }
}
