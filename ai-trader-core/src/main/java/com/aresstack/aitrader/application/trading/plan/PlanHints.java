package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What a careful friend would say about a plan as it stands: what cannot work first, then what makes it a bad deal.
 * Nothing here forbids anything.
 */
public final class PlanHints {
    /** Nobody reads more than these. */
    public static final int MOST = 3;
    /** Further away from the present price than this an entry is more likely a slip of the comma. */
    private static final double SLIP = 0.5;
    /** Worth less than this part of what it cost, a product counts as worthless. */
    private static final double WORTHLESS = 0.02;
    /** Less to win than this for every euro at risk is a poor deal. */
    private static final double POOR = 1.5;
    /** Fees above this part of the risk are worth a word. */
    private static final double DEAR = 0.2;

    /**
     * @param text  one short sentence
     * @param why   what it means and what could be done about it
     * @param grave whether the plan cannot work like this
     */
    public record Hint(String text, String why, boolean grave) {
    }

    private PlanHints() {
    }

    /**
     * @param coming dates of the company worth a warning, nearest first
     * @return the weightiest first; empty when nothing speaks against the plan or there are no prices yet
     */
    public static List<Hint> of(PlanEditor editor, List<UpcomingEvent> coming) {
        Optional<PlanLevels> prices = editor.prices();
        if (prices.isEmpty()) return List.of();
        PlanBasis basis = editor.basis();
        String share = ProductText.underlying(basis.share());
        List<Hint> found = new ArrayList<>();
        if (editor.until().isBefore(basis.today())) {
            found.add(new Hint("Die Haltedauer ist seit dem " + day(editor.until()) + " vorbei.", "Der Plan hat nicht rechtzeitig funktioniert. Verkaufe, oder gib ihm bewusst mehr Zeit.", true));
        }
        now(found, prices.get(), editor, share);
        Optional<PlanOutlook> outlook = editor.outlook();
        editor.product().ifPresent(product -> outlook.ifPresent(result -> {
            if (product.source() != PlanProduct.Source.SHARE) product(found, product, result, editor.until());
            money(found, product, result, editor.limits());
        }));
        LocalDate until = editor.until();
        // An estimated day right after the plan's end may as well be one before it.
        coming.stream().filter(event -> event.type() == UpcomingEvent.Type.REPORT && (event.estimated() || !event.day().isAfter(until)) && !over(event)).findFirst().ifPresent(event ->
                found.add(new Hint((event.guessed() ? "Voraussichtlich um den " : event.estimated() ? "Voraussichtlich am " : "Am ") + day(event.day()) + " kommen Quartalszahlen.",
                        (event.sentence().isBlank() ? "" : event.sentence() + " ") + "Der Kurs kann dann springen, auch über den Stopp hinweg.", false)));
        // After a split or new shares the price stands on another level, and so would every price of this plan.
        coming.stream().filter(event -> event.type() == UpcomingEvent.Type.CAPITAL && !event.day().isAfter(until)).findFirst().ifPresent(event ->
                found.add(new Hint((event.estimated() ? "Voraussichtlich am " : "Am ") + day(event.day()) + ": " + event.title() + ".",
                        (event.sentence().isBlank() ? "" : event.sentence() + " ") + "Plane Einstieg, Stopp und Ziel danach neu.", false)));
        outlook.ifPresent(result -> deal(found, result));
        near(found, prices.get(), editor, share);
        outlook.ifPresent(result -> fees(found, result));
        editor.product().ifPresent(product -> product.concerns().forEach(concern -> found.add(new Hint(concern, "", false))));
        return found;
    }

    /** The figures are out already and the price has reacted. */
    private static boolean over(UpcomingEvent event) {
        return event.entry().map(entry -> entry.details() instanceof EventDetails.Earnings earnings && earnings.epsActual() != null).orElse(false);
    }

    /** The prices next to where the share stands. */
    private static void now(List<Hint> found, PlanLevels levels, PlanEditor editor, String share) {
        PlanBasis basis = editor.basis();
        if (basis.price() == null) return;
        double price = basis.price().doubleValue(), entry = levels.entry().doubleValue();
        if (Math.abs(entry / price - 1) > SLIP) {
            found.add(new Hint("Der Einstieg liegt weit weg vom Kurs. Stimmt das Komma?", capital(share) + " steht gerade bei " + number(basis.price()) + ".", true));
        } else if (basis.price().compareTo(levels.stop()) <= 0 && waits(editor, levels)) {
            found.add(new Hint("Gekauft wird erst, wenn " + share + " auf " + number(levels.entry()) + " steigt.",
                    capital(share) + " steht gerade bei " + number(basis.price()) + ", noch unter dem Stopp. Bis zum Einstieg ist nichts zu tun.", false));
        } else if (basis.price().compareTo(levels.stop()) <= 0) {
            found.add(new Hint("Der Kurs steht schon unter dem Stopp.", "Der Kauf wäre sofort wieder zu Ende. Plane neue Preise oder warte ab.", true));
        } else if (basis.price().compareTo(levels.target()) >= 0) {
            found.add(new Hint("Der Kurs hat das Ziel schon erreicht.", "Von dieser Bewegung ist nichts mehr übrig. Plane neue Preise oder lass die Idee ziehen.", true));
        }
    }

    /** A plan that buys strength: the price has not been at the entry since the plan was kept, so nothing can have failed yet. */
    private static boolean waits(PlanEditor editor, PlanLevels levels) {
        PlanBasis basis = editor.basis();
        if (levels.entry().compareTo(basis.price()) <= 0) return false;
        Optional<LocalDate> kept = editor.version().map(version -> LocalDate.ofInstant(version.createdAt(), basis.zone()));
        return kept.isEmpty() || basis.candles().stream().filter(day -> !LocalDate.ofInstant(day.time(), basis.zone()).isBefore(kept.get()))
                .noneMatch(day -> day.high().compareTo(levels.entry()) >= 0);
    }

    private static void product(List<Hint> found, PlanProduct product, PlanOutlook outlook, LocalDate until) {
        String name = noun(product);
        product.lastDay().filter(last -> last.isBefore(until)).ifPresent(last -> found.add(new Hint(name + " läuft schon am " + day(last) + " aus.",
                "Du willst bis zum " + day(until) + " halten. Nimm ein Papier, das länger läuft, oder halte kürzer.", true)));
        if (outlook.atStop().doubleValue() <= WORTHLESS * outlook.buy().doubleValue()) {
            found.add(product.knockOut().isPresent()
                    ? new Hint(name + " ist schon wertlos, bevor der Stopp greift.", "Die Knock-out-Schwelle liegt über dem Stopp. Nimm ein Papier mit tieferer Schwelle oder setze den Stopp höher.", true)
                    : new Hint(name + " ist am Stopp fast nichts mehr wert.", "Der Basispreis liegt weit über dem Stopp. Mit einem tieferen Basispreis bleibt beim Stopp mehr übrig.", true));
        }
    }

    private static void money(List<Hint> found, PlanProduct product, PlanOutlook outlook, TraderProfile limits) {
        if (outlook.none()) {
            boolean stake = outlook.buy().compareTo(limits.stakePerTrade().amount()) > 0;
            found.add(stake ? new Hint("Schon ein Stück kostet mehr als dein Einsatz von " + euros(limits.stakePerTrade()) + ".",
                    "Den Einsatz je Kauf stellst du unter „Mein Handel“ ein.", true)
                    : new Hint("Schon ein Stück verliert bis zum Stopp mehr als " + euros(limits.lossPerTrade()) + ".",
                    "Mit einem näheren Stopp oder einem günstigeren Papier passt es wieder.", true));
        } else if (outlook.chance().signum() <= 0) {
            found.add(new Hint("Selbst am Ziel bleibt kein Gewinn.", "Kosten" + (product.source() == PlanProduct.Source.SHARE ? "" : " und Zeitverlust")
                    + " sind größer als das, was die Bewegung bringt.", true));
        }
    }

    private static void deal(List<Hint> found, PlanOutlook outlook) {
        outlook.chancePerRisk().filter(ratio -> ratio > 0 && ratio < POOR).ifPresent(ratio -> found.add(new Hint(
                "Je Euro Risiko winken nur " + String.format(Locale.GERMANY, "%.2f", ratio) + " €.",
                "Üblich ist mindestens das Doppelte des Risikos. Hier müssten von zehn solchen Käufen mindestens " + needed(ratio) + " aufgehen, um nichts zu verlieren.", false)));
    }

    /** How many of ten purchases have to work out so that nothing is lost in the end. */
    private static int needed(double ratio) {
        return (int) Math.min(10, Math.ceil(10 / (1 + ratio) - 1e-9));
    }

    private static void near(List<Hint> found, PlanLevels levels, PlanEditor editor, String share) {
        double usual = editor.marks().usualDay(), distance = levels.entry().subtract(levels.stop()).doubleValue();
        if (usual <= 0 || distance >= usual) return;
        found.add(new Hint("Der Stopp liegt sehr nah am Einstieg.", capital(share) + " bewegt sich an einem gewöhnlichen Tag um "
                + String.format(Locale.GERMANY, "%.1f %%", usual / levels.entry().doubleValue() * 100) + ". So nah löst er leicht aus, auch wenn die Idee stimmt.", false));
    }

    private static void fees(List<Hint> found, PlanOutlook outlook) {
        if (outlook.none() || outlook.risk().signum() <= 0) return;
        double part = outlook.costs().amount().doubleValue() / outlook.risk().amount().doubleValue();
        if (part < DEAR) return;
        found.add(new Hint("Von " + euros(outlook.risk()) + " Risiko sind " + euros(outlook.costs()) + " Gebühren.",
                "Bei kleinen Käufen fallen feste Gebühren stark ins Gewicht. Seltener und dafür größer zu kaufen ist günstiger.", false));
    }

    private static String noun(PlanProduct product) {
        ProductType type = product.terms() == null ? ProductType.UNKNOWN : product.terms().type();
        return product.kind() == TraderProfile.Product.CERTIFICATE && type != ProductType.UNKNOWN ? "Das Zertifikat" : "Der Schein";
    }

    private static String day(LocalDate day) {
        return DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY).format(day);
    }

    private static String number(BigDecimal value) {
        return String.format(Locale.GERMANY, "%,.2f", value);
    }

    private static String euros(Money amount) {
        BigDecimal value = amount.amount();
        return String.format(Locale.GERMANY, value.stripTrailingZeros().scale() <= 0 || value.abs().compareTo(BigDecimal.TEN) >= 0 ? "%,.0f €" : "%,.2f €", value);
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
