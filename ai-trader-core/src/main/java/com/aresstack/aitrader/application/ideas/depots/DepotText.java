package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Puts the depots into the words the window and the advisors use. */
public final class DepotText {
    private DepotText() {
    }

    /** "10.412 €". */
    public static String euros(double amount) {
        return IdeaText.number(amount, 0) + " €";
    }

    /** "+320 €", "−201 €"; an amount that rounds to nothing carries no sign. */
    public static String gain(double amount) {
        long rounded = Math.round(amount);
        return (rounded > 0 ? "+" : rounded < 0 ? "−" : "") + euros(Math.abs(rounded));
    }

    /** What was bought: "Call 40 $, Juni 2026", or "Aktie". */
    public static String paper(DepotTrade trade) {
        return trade.product().map(IdeaText::shortly).orElse("Aktie");
    }

    /** "410 Stück zu 3,21 € am 3. Februar". */
    public static String bought(DepotTrade trade, LocalDate today) {
        return IdeaText.number(trade.pieces(), 0) + " Stück zu " + IdeaText.price(trade.price(), "EUR") + " am " + IdeaText.day(trade.bought(), today);
    }

    /** "3 Positionen, 9 Verkäufe, 5 mit Gewinn". */
    public static String counts(AdvisorDepot depot) {
        if (depot.trades().isEmpty()) return "Noch kein Kauf";
        int sold = depot.trades().size() - depot.open().size();
        return (depot.open().isEmpty() ? "Keine Position" : IdeaText.count(depot.open().size(), "Position", "Positionen"))
                + (sold == 0 ? "" : ", " + IdeaText.count(sold, "Verkauf", "Verkäufe") + ", " + IdeaText.number(depot.gains(), 0) + " mit Gewinn");
    }

    /** What an advisor buys, in its own words. */
    public static String habit(String advisor) {
        return DepotStyle.of(advisor).map(DepotStyle::habit).orElse("");
    }

    /** What an advisor has to say about its own depot: how it stands, what earned and what cost most, and a word of its own. */
    public static String says(AdvisorDepots all, AdvisorDepot mine) {
        if (mine.trades().isEmpty()) return "Ich habe noch nichts gekauft. " + habit(mine.advisor());
        List<String> words = new ArrayList<>();
        int place = all.place(mine);
        boolean moved = !euros(mine.value()).equals(euros(AdvisorDepots.START));
        String money = moved ? "Aus " + euros(AdvisorDepots.START) + " sind " + euros(mine.value()) + " geworden." : "Ich stehe noch bei " + euros(AdvisorDepots.START) + ".";
        words.add((!all.contest() ? "" : place > 1 ? "Ich liege auf Platz " + place + ": " : all.shared(mine) ? "Ich liege gleichauf vorn: " : "Ich liege vorn: ") + money);
        String best = mine.best().map(trade -> trade.security().name() + " (" + gain(trade.result()) + ")").orElse("");
        String worst = mine.worst().map(trade -> trade.security().name() + " (" + gain(trade.result()) + ")").orElse("");
        if (!best.isEmpty()) words.add("Am meisten brachte " + best + (worst.isEmpty() ? "." : ", am meisten kostete " + worst + "."));
        else if (!worst.isEmpty()) words.add("Am meisten kostete " + worst + ".");
        if (all.contest() && (place > 1 || !all.shared(mine))) words.add(aside(mine, place == 1));
        return String.join(" ", words);
    }

    /** What this one would add, being who it is. */
    private static String aside(AdvisorDepot mine, boolean ahead) {
        boolean few = mine.sold().size() < IdeaResults.Line.ENOUGH;
        return switch (mine.advisor()) {
            case Advisor.POLITICS -> ahead ? "Das Blatt kann sich aber wenden, wie in jeder Verhandlung." : "Geduld hat schon manche Verhandlung gedreht.";
            case Advisor.TRADE -> ahead ? "Gefeiert wird erst nach dem Verkauf." : "Verluste gehören dazu, solange der Stopp hält.";
            default -> few ? "So wenige Verkäufe beweisen noch nichts, in keine Richtung." : ahead ? "Nach so vielen Verkäufen ist das mehr als Zufall, hoffe ich."
                    : "Nach so vielen Verkäufen kann ich mich nicht mehr auf Pech berufen.";
        };
    }
}
