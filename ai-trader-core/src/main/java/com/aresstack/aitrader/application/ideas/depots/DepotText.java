package com.aresstack.aitrader.application.ideas.depots;

import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Puts the depots into the words the window and the advisors use. */
public final class DepotText {
    /** What the depots are and how they come about, as the window explains it. */
    public static final String MEANING = "Jeder Berater legt " + euros(AdvisorDepots.START) + " Spielgeld an. Alle sehen dieselben Ideen, und jeder kauft nur, was zu seinem Fach passt: "
            + "höchstens " + DepotReplay.PLACES + " Positionen, jede mit höchstens einem Fünftel des Geldes und so klein, dass am Stopp etwa " + euros(DepotReplay.LOSS)
            + " verloren sind. Gerechnet wird mit den Preisen des Ideenbuchs und den Gebühren des Übungskontos. Eine Order gibt es dafür nie.";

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

    /** "heute gekauft", "gekauft am 3. Februar", "Stopp erreicht nach 9 Handelstagen". */
    public static String standing(DepotTrade trade, LocalDate today) {
        if (!trade.open()) return IdeaText.ended(trade.entry().outcome());
        return trade.bought().equals(today) ? "heute gekauft" : "gekauft am " + IdeaText.day(trade.bought(), today);
    }

    /** A purchase in the words of whoever made it: what was bought, why, and what came of it. */
    public static String tells(DepotTrade trade, LocalDate today) {
        String what = trade.product().isEmpty() ? IdeaText.count(trade.pieces(), "Aktie", "Aktien") : IdeaText.number(trade.pieces(), 0) + " Stück vom " + paper(trade) + ",";
        List<String> words = new ArrayList<>();
        words.add((trade.bought().equals(today) ? "Heute" : "Am " + IdeaText.day(trade.bought(), today)) + " habe ich " + what + " zu " + IdeaText.price(trade.price(), "EUR") + " gekauft.");
        words.add((trade.own() ? "Die Idee war von mir: " : "Mein Grund: ") + sentence(trade.why().text()));
        if (!trade.open()) words.add(standing(trade, today) + (trade.result() > 0 ? ", das brachte mir " : ", das kostete mich ") + euros(Math.abs(trade.result())) + ".");
        else if (trade.day().isAfter(trade.bought())) words.add("Bisher sind das " + gain(trade.result()) + ".");
        return String.join(" ", words);
    }

    private static String sentence(String text) {
        return text.endsWith(".") || text.endsWith("!") || text.endsWith("?") ? text : text + ".";
    }

    /** "Platz 2 von 3", "Gleichauf auf Platz 1"; empty without a purchase and while there is nobody to compare with. */
    public static String place(AdvisorDepots all, AdvisorDepot depot) {
        int place = all.place(depot);
        if (place == 0 || !all.contest()) return "";
        return all.shared(depot) ? "Gleichauf auf Platz " + place : "Platz " + place + " von " + all.size();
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
            default -> few ? "So wenige Verkäufe beweisen noch nichts, in keine Richtung." : ahead ? "Ob das Können war oder Glück, sagt mir erst die nächste schlechte Börsenphase."
                    : "Nach so vielen Verkäufen kann ich mich nicht mehr auf Pech berufen.";
        };
    }
}
