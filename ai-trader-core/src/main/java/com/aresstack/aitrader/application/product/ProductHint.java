package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.ProductText;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One thing to tell the user about products they hold, in plain German.
 *
 * @param id       names the occasion
 * @param products what it is about, at least one
 * @param title    one short line
 * @param text     the rest in whole sentences
 * @param spoken   the same for the ear
 */
public record ProductHint(String id, Topic topic, List<ProductLink> products, String title, String text, String spoken) {
    public enum Topic {
        /** The last day comes nearer. */
        EXPIRY,
        /** A day without movement costs more than the user wants to lose. */
        DECAY,
        /** The company behind the product reports before its last day. */
        REPORT,
        /** The issuer makes no price, so the product cannot be sold. */
        QUOTES
    }

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    public ProductHint {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(topic, "topic");
        products = List.copyOf(products);
        if (products.isEmpty()) throw new IllegalArgumentException("Ein Hinweis handelt von einem Papier.");
    }

    static ProductHint expiry(String id, List<OwnProduct> ending) {
        if (ending.size() == 1) {
            OwnProduct one = ending.getFirst();
            long days = one.situation().daysLeft().orElse(0);
            String title = days == 0 ? "Heute letzter Tag: " : "Noch " + days(days) + ": ";
            return new ProductHint(id, Topic.EXPIRY, List.of(one.link()), title + one.title(), ProductText.sentence(one.situation()),
                    "Dein " + ProductText.title(one.link()) + " läuft " + (days == 0 ? "heute" : days == 1 ? "morgen" : "in " + days + " Tagen") + " aus.");
        }
        String title = ending.size() + " " + nouns(ending) + " laufen bald aus";
        return new ProductHint(id, Topic.EXPIRY, links(ending), title, lines(ending, one -> {
            long days = one.situation().daysLeft().orElse(0);
            return days == 0 ? "heute letzter Tag" : "noch " + days(days);
        }), title + ".");
    }

    static ProductHint decay(String id, List<OwnProduct> melting) {
        if (melting.size() == 1) {
            OwnProduct one = melting.getFirst();
            return new ProductHint(id, Topic.DECAY, List.of(one.link()), "Zeitwert schmilzt: " + one.title(),
                    "Jeder Tag ohne Bewegung kostet dich etwa " + perDay(one.situation()) + " vom Wert. " + capital(ProductText.product(one.link())) + " läuft noch "
                            + days(one.situation().daysLeft().orElse(0)) + ".",
                    "Bei deinem " + ProductText.title(one.link()) + " schmilzt der Zeitwert jetzt schnell.");
        }
        String title = "Bei " + melting.size() + " " + nouns(melting) + "n schmilzt der Zeitwert";
        return new ProductHint(id, Topic.DECAY, links(melting), title, lines(melting, one -> perDay(one.situation()) + " vom Wert am Tag"), title + ".");
    }

    /** What the usual move after the figures of a company does to every product on it; of a single one also what it takes. */
    static ProductHint report(String id, String company, UpcomingEvent report, List<OwnProduct> concerned) {
        long days = ChronoUnit.DAYS.between(concerned.getFirst().situation().today(), report.day());
        String title = report.title() + (report.guessed() ? " voraussichtlich " + EventPhrases.around(report.day(), concerned.getFirst().situation().today()) + ": "
                : days <= 0 ? " heute: " : days == 1 ? " morgen: " : " in " + days + " Tagen: ") + company;
        List<String> lines = new ArrayList<>(List.of(report.sentence()));
        concerned.forEach(one -> report.outcome(one.situation()).ifPresent(outcome -> {
            lines.add(one.line(outcome.amounts()));
            if (concerned.size() == 1 && !outcome.sentence().isEmpty()) lines.add(outcome.sentence());
        }));
        return new ProductHint(id, Topic.REPORT, links(concerned), title, String.join("\n", lines), company + ": " + report.sentence());
    }

    static ProductHint quotes(String id, ProductLink link, String depot, Listing venue, Instant since) {
        return new ProductHint(id, Topic.QUOTES, List.of(link), "Kein Geldkurs: " + ProductText.title(link) + (depot.isEmpty() ? "" : " (" + depot + ")"),
                "Seit " + TIME.format(since.atZone(ZONE)) + " Uhr gibt es bei " + venue.venue() + " keinen Geldkurs. Verkaufen geht dort gerade nicht.",
                "Für " + (ProductText.product(link).startsWith("das") ? "dein " : "deinen ") + ProductText.title(link) + " gibt es gerade keinen Geldkurs.");
    }

    // ── Words ───────────────────────────────────────────────────

    /** "12,40 €, das sind 1,6 %". */
    private static String perDay(ProductSituation situation) {
        String share = situation.lossPerDayShare().map(part -> ProductText.percent(part.doubleValue())).orElse("");
        return situation.lossPerDay().map(loss -> ProductText.about(loss) + ", das sind " + share).orElse(share);
    }

    private static String days(long days) {
        return days == 1 ? "1 Tag" : AlertText.number(BigDecimal.valueOf(days)) + " Tage";
    }

    private static List<ProductLink> links(List<OwnProduct> all) {
        return all.stream().map(OwnProduct::link).toList();
    }

    private static String lines(List<OwnProduct> all, Function<OwnProduct, String> what) {
        return all.stream().map(one -> one.line(what.apply(one))).collect(Collectors.joining("\n"));
    }

    private static String nouns(List<OwnProduct> all) {
        List<String> kinds = all.stream().map(one -> ProductText.product(one.link())).distinct().toList();
        return kinds.size() > 1 ? "Papiere" : kinds.getFirst().equals("der Schein") ? "Scheine" : "Zertifikate";
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
