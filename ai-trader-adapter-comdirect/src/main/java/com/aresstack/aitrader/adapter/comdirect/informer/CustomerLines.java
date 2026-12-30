package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.domain.InfoSection;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tells the lines of a customer page that are about the customer from those about the share.
 * Every page behind the login also greets the customer and may show accounts, holdings or
 * messages. None of that belongs in a snapshot, in an advisor's answer or in the log: such lines,
 * rows and tables are left out, and so is every line that carries a name the page greeted with.
 */
final class CustomerLines {
    private static final Pattern PERSONAL = Pattern.compile("zugangsn(ummer|r)|kunden-?n(ummer|r)|konto-?n(ummer|r)|depot-?n(ummer|r)"
            + "|\\biban\\b|\\bbic\\b|letzter? (login|besuch|anmeldung)|zuletzt (angemeldet|besucht)|angemeldet als|abmelden|ausloggen|logout"
            + "|willkommen|\\bguten (morgen|tag|abend)\\b|\\bhallo\\b|\\b(herrn?|frau|familie) \\p{L}|post ?box|posteingang|persönlicher bereich"
            + "|\\bmein(e|en|em|er|es)?\\b|\\bihr(e|en|em|er|es)? (konto|konten|depots?|saldo|guthaben|vermögen|orders?|berater|nachrichten?)\\b"
            + "|\\bsaldo\\b|kontostand|\\bguthaben\\b|verfügungsrahmen|depotwert|depotbestand|einstandskurs|einstandswert|kaufkurs|gewinn/verlust"
            + "|\\bpasswort\\b|\\bphototan\\b|\\bpin\\b", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** An account number is written as one run of digits; amounts of the market carry separators. */
    private static final Pattern ACCOUNT = Pattern.compile("(?<![\\p{L}\\d.,])\\d{7,}(?![\\d.,])|\\b[A-Z]{2}\\d{2}(?: ?\\d{4}){3,}");
    private static final Pattern GREETING = Pattern.compile("(?:\\b(?:herrn?|frau|familie)|willkommen(?: zurück)?|hallo|guten (?:morgen|tag|abend)|angemeldet als|kunde:)[,:!]?\\s+(.{2,60})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Set<String> NO_NAMES = Set.of("herr", "herrn", "frau", "familie", "willkommen", "zurück", "hallo", "guten", "bei",
            "comdirect", "ihre", "ihr", "ihrem", "letzter", "letzte", "login", "anmeldung", "zugangsnummer", "kunde", "kunden", "und", "der",
            "die", "das", "aktie", "aktien", "informer", "depot", "konto", "banking", "trading", "sie", "sind", "angemeldet", "uhr");

    private final Set<String> names = new HashSet<>();

    /** @param page the whole page, header included, because that is where it greets the customer */
    CustomerLines(Element page) {
        for (Element element : page.getAllElements()) {
            String own = element.ownText();
            if (own.length() < 4 || own.length() > 200) continue;
            // The greeting and the name may sit in neighbouring elements of one line.
            String line = own;
            if (element.parent() != null && element.parent().text().length() <= 120) line = element.parent().text();
            Matcher greeting = GREETING.matcher(line);
            while (greeting.find()) {
                for (String word : greeting.group(1).split("[^\\p{L}-]+")) {
                    if (word.length() >= 3 && Character.isUpperCase(word.charAt(0)) && !NO_NAMES.contains(word.toLowerCase(Locale.ROOT))) {
                        names.add(word.toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
    }

    boolean personal(String text) {
        if (text == null || text.isBlank()) return false;
        if (PERSONAL.matcher(text).find() || ACCOUNT.matcher(text).find()) return true;
        if (names.isEmpty()) return false;
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}-]+")) {
            if (names.contains(word)) return true;
        }
        return false;
    }

    /** The table without its personal rows; an empty one when its title or a column is about the customer. */
    InfoSection without(InfoSection section) {
        if (personal(section.title()) || section.columns().stream().anyMatch(this::personal)) {
            return new InfoSection("", List.of(), List.of());
        }
        List<List<String>> rows = new ArrayList<>();
        for (List<String> row : section.rows()) {
            if (row.stream().noneMatch(this::personal)) rows.add(row);
        }
        return rows.size() == section.rows().size() ? section : new InfoSection(section.title(), section.columns(), rows);
    }
}
