package com.aresstack.aitrader.application.depot;

import com.aresstack.aitrader.domain.product.ProductSituation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

/**
 * What can go wrong in a depot, in a few plain sentences: what a falling market costs, where too much money sits in one
 * place, and what ends soon. Fixed rules; how each was worked out stands beside it.
 */
public final class DepotRisk {
    /** How far the market falls in the question, in percent. Such weeks come several times a year. */
    static final int FALL = 5;
    private static final double MUCH_IN_ONE = 25, MUCH_IN_INDUSTRY = 30, MUCH_LEVERAGED = 20;
    private static final int SOON = 30;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);

    public enum Kind { MARKET, ONE, INDUSTRY, LEVERAGED, ENDING }

    /**
     * @param sentence e.g. "Fällt der DAX um 5 %, verlierst du etwa 320 €."
     * @param how      how it was worked out, and what is left out
     * @param lesson   id of the lesson of the trading school about it
     */
    public record Statement(Kind kind, String sentence, String how, String lesson) {
    }

    private DepotRisk() {
    }

    /** The most important first; empty for an empty depot. */
    public static List<Statement> of(List<DepotPart> parts, LocalDate today) {
        List<DepotPart> valued = parts.stream().filter(part -> part.value() != null && part.value() > 0).toList();
        List<Statement> found = new ArrayList<>();
        if (valued.isEmpty()) return found;
        market(valued, today, found);
        ending(parts, today, found);
        places(valued, found);
        return found;
    }

    // ── A falling market ────────────────────────────────────────

    private static void market(List<DepotPart> parts, LocalDate today, List<Statement> found) {
        double lost = 0;
        int guessed = 0;
        List<String> lines = new ArrayList<>(), left = new ArrayList<>();
        List<String> indexes = parts.stream().map(DepotRisk::index).filter(name -> !name.isEmpty()).distinct().toList();
        for (DepotPart part : parts) {
            double beta = part.index() ? 1 : part.beta() == null ? 1 : part.beta().beta();
            OptionalDouble change = change(part, -FALL * beta / 100, today);
            if (change.isEmpty()) {
                left.add(part.name());
                continue;
            }
            if (!part.index() && part.beta() == null) guessed++;
            lost -= change.getAsDouble();
            lines.add(part.name() + ": " + euros(change.getAsDouble()));
        }
        if (lines.isEmpty()) return;
        String market = indexes.size() == 1 && guessed == 0 ? "Fällt der " + indexes.getFirst() : "Fallen die Aktienmärkte";
        String sentence = Math.abs(lost) < 0.5 ? market + " um " + FALL + " %, ändert sich dein Depot kaum."
                : market + " um " + FALL + " %, " + (lost > 0 ? "verlierst" : "gewinnst") + " du etwa " + round(Math.abs(lost)) + ".";
        String how = String.join("\n", lines) + "\nGerechnet damit, wie stark jeder Wert im letzten Jahr mit seinem Index geschwankt hat. In einem Absturz fallen oft alle stärker."
                + (guessed == 0 ? "" : "\nFür " + (guessed == 1 ? "einen Wert" : guessed + " Werte") + " ist das nicht bekannt, dort gilt: genau wie der Index.")
                + (left.isEmpty() ? "" : "\nNicht enthalten: " + String.join(", ", left) + ".");
        found.add(new Statement(Kind.MARKET, sentence, how, "risiko/wie-viel-darf-es-kosten"));
    }

    private static String index(DepotPart part) {
        return part.index() ? part.behind() : part.beta() == null ? "" : part.beta().index();
    }

    /** What the holding gains or loses when what is behind it moves by a fraction; empty for a product nobody can value now. */
    private static OptionalDouble change(DepotPart part, double move, LocalDate today) {
        if (part.plain()) return OptionalDouble.of(part.value() * move);
        ProductSituation situation = part.situation();
        if (situation == null) return OptionalDouble.empty();
        BigDecimal now = situation.underlying().orElse(null);
        if (now == null) return OptionalDouble.empty();
        BigDecimal before = situation.priceAt(now, today).orElse(null);
        BigDecimal after = situation.priceAt(now.multiply(BigDecimal.valueOf(1 + move), MathContext.DECIMAL64), today).orElse(null);
        if (before == null || after == null || before.signum() <= 0) return OptionalDouble.empty();
        return OptionalDouble.of(part.value() * (after.doubleValue() / before.doubleValue() - 1));
    }

    // ── What ends ───────────────────────────────────────────────

    private static void ending(List<DepotPart> parts, LocalDate today, List<Statement> found) {
        List<DepotPart> soon = parts.stream().filter(part -> part.lastDay() != null && !part.lastDay().isBefore(today) && !part.lastDay().isAfter(today.plusDays(SOON)))
                .sorted(Comparator.comparing(DepotPart::lastDay)).toList();
        if (soon.isEmpty()) return;
        DepotPart first = soon.getFirst();
        String when = in(ChronoUnit.DAYS.between(today, first.lastDay()));
        String sentence = soon.size() == 1 ? first.name() + " läuft " + when + " aus." : count(soon.size()) + " Papiere laufen bald aus, das erste " + when + ".";
        found.add(new Statement(Kind.ENDING, sentence, soon.stream().map(part -> part.name() + ": letzter Tag " + DAY.format(part.lastDay())).collect(Collectors.joining("\n"))
                + "\nKurz vor dem Ende verliert ein Schein jeden Tag mehr an Wert, auch wenn sich der Basiswert nicht bewegt.", "derivate/zeitwert"));
    }

    private static String in(long days) {
        return days == 0 ? "heute" : days == 1 ? "morgen" : days < 14 ? "in " + days + " Tagen" : "in " + (days == 14 ? "zwei" : days <= 24 ? "drei" : "vier") + " Wochen";
    }

    private static String count(int number) {
        return switch (number) {
            case 2 -> "Zwei";
            case 3 -> "Drei";
            case 4 -> "Vier";
            default -> String.valueOf(number);
        };
    }

    // ── Too much in one place ───────────────────────────────────

    private static void places(List<DepotPart> parts, List<Statement> found) {
        List<DepotSplit.Group> behind = DepotSplit.by(DepotSplit.Aspect.BEHIND, parts);
        DepotSplit.Group one = behind.getFirst();
        boolean single = one.share() >= MUCH_IN_ONE;
        if (single) {
            found.add(new Statement(Kind.ONE, one.share() > 99.5 ? "Dein ganzes Depot hängt an " + one.name() + "." : share(one.share()) + " deines Depots hängt an " + one.name() + ".",
                    one.name() + ": " + round(one.value()) + " von " + round(DepotSplit.total(parts)) + (one.holdings() > 1 ? ", verteilt auf " + one.holdings() + " Papiere" : "")
                            + ".\nEine einzige schlechte Nachricht trifft dann das ganze Depot.", "risiko/klumpen-erkennen"));
        }
        DepotSplit.by(DepotSplit.Aspect.INDUSTRY, parts).stream().filter(group -> !group.name().equals("Nicht bekannt") && !group.name().equals("Ganze Märkte"))
                .findFirst().filter(group -> group.share() >= MUCH_IN_INDUSTRY).ifPresent(group -> {
                    List<DepotPart> members = parts.stream().filter(part -> !part.index() && group.name().equals(part.industry())).toList();
                    // One company alone has been named already.
                    if (single && members.stream().map(DepotPart::behindKey).distinct().count() == 1) return;
                    found.add(new Statement(Kind.INDUSTRY, share(group.share()) + " steckt in der Branche " + group.name() + ".",
                            members.stream().map(part -> part.name() + ": " + round(part.value())).collect(Collectors.joining("\n"))
                                    + "\nAktien einer Branche fallen oft am selben Tag. Scheine zählen zur Branche ihrer Aktie.", "risiko/klumpen-erkennen"));
                });
        double leveraged = parts.stream().filter(DepotPart::leveraged).mapToDouble(DepotPart::value).sum(), share = leveraged / DepotSplit.total(parts) * 100;
        if (share >= MUCH_LEVERAGED) {
            found.add(new Statement(Kind.LEVERAGED, share(share) + " steckt in Papieren, die wertlos werden können.",
                    "Optionsscheine und Knock-outs: zusammen " + round(leveraged) + ".\nLäuft es falsch, ist dieses Geld ganz weg, bei einer Aktie passiert das fast nie.", "derivate/produkt-waehlen"));
        }
    }

    // ── Words ───────────────────────────────────────────────────

    /** A share as one says it, e.g. "Ein Drittel". */
    static String share(double percent) {
        if (percent > 99.5) return "Alles";
        if (percent >= 73 && percent <= 77) return "Drei Viertel";
        if (percent >= 64.5 && percent <= 68.5) return "Zwei Drittel";
        if (percent >= 48 && percent <= 52) return "Die Hälfte";
        if (percent >= 31.5 && percent <= 35) return "Ein Drittel";
        if (percent >= 24 && percent <= 26.5) return "Ein Viertel";
        return Math.round(percent) + " %";
    }

    /** An estimate has no cents, and with thousands no single euros either. */
    static String round(double euros) {
        BigDecimal value = BigDecimal.valueOf(euros);
        int digits = euros >= 10_000 ? -2 : euros >= 100 ? -1 : 0;
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(value.setScale(digits, RoundingMode.HALF_UP)) + " €";
    }

    private static String euros(double change) {
        return (change < 0 ? "−" : "+") + round(Math.abs(change));
    }
}
