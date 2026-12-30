package com.aresstack.aitrader.application.today.cards;

import java.util.regex.Pattern;

/** What a headline that is about no single company says about the markets as a whole, the weightiest first. */
enum MarketTopic {
    CENTRAL_BANK(9, "zinsentscheid|leitzins|notenbank|\\bfed\\b|\\bezb\\b|fomc|zinssenkung|zinserhöhung|zinswende|powell|lagarde"),
    ECONOMY(8, "inflation|verbraucherpreise|arbeitsmarkt|arbeitslos|konjunktur|\\bbip\\b|rezession|ifo|\\bzew\\b|einkaufsmanager|wirtschaftswachstum|einzelhandelsums"),
    TRADE(8, "\\bzoll|zölle|handelsstreit|handelskonflikt|handelsabkommen|sanktion|exportverbot|strafzoll"),
    CONFLICT(7, "krieg|angriff|raketen|waffenruhe|nahost|\\biran|\\bisrael|ukraine|taiwan|eskalation"),
    COMMODITY(7, "ölpreis|rohöl|\\bopec|gaspreis|goldpreis|\\bgold\\b"),
    MARKET(6, "aktien (frankfurt|new york|europa|asien|deutschland)|\\bdax\\b|\\bdow\\b|s&p 500|nasdaq|wall street|\\bbörsen?\\b|eurostoxx|euro stoxx"),
    MONEY(5, "\\beuro\\b|\\bdollar|devisen|anleihen|rendite|bitcoin"),
    POLITICS(5, "\\btrump\\b|bundesregierung|bundeskanzler|haushalt|shutdown|\\bwahl(en)?\\b|steuerreform|schuldenbremse");

    /** Lists, previews and products: they point to news and are none. */
    private static final Pattern ROUTINE = Pattern.compile("überblick|tagesvorschau|terminvorschau|wochenvorschau|\\btermine?\\b|index-flash|presseschau|analysten-einstufungen"
            + "|zertifikat|optionsschein|knock-out|hebelprodukt|kolumne|gewinnspiel|musterdepot|stimmrecht|hinweis:"
            + "|chartanalyse|charttechnik|chart-check|tagesausblick|xetra-(start|schluss)|börsentag", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    final int weight;
    private final Pattern words;

    MarketTopic(int weight, String words) {
        this.weight = weight;
        this.words = Pattern.compile(words, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    }

    /** The weightiest topic a headline names; null when it names none or only points to news. */
    static MarketTopic of(String headline) {
        if (ROUTINE.matcher(headline).find()) return null;
        for (MarketTopic topic : values()) if (topic.words.matcher(headline).find()) return topic;
        return null;
    }
}
