package demo.ui.fx.research.finder;

/** What everybody wants to know about a product, in the same words in the list and in the comparison. */
enum Question {
    TARGET("Ziel erreicht", "Gewinn oder Verlust, wenn die Aktie am Zieltag dein Kursziel erreicht hat, nach Spanne und Gebühren."),
    QUIET("Nichts passiert", "Gewinn oder Verlust, wenn die Aktie am Zieltag noch da steht, wo sie jetzt steht."),
    BAD("Schlechter Fall", "Gewinn oder Verlust, wenn die Aktie zu deinem Stopp läuft und du dort verkaufst. Danach richtet sich die Stückzahl. Ohne Stopp: 10 % in die falsche Richtung."),
    AGAINST_5("5 % dagegen", "Gewinn oder Verlust, wenn die Aktie bis zum Zieltag 5 % in die falsche Richtung läuft."),
    AGAINST_10("10 % dagegen", "Gewinn oder Verlust, wenn die Aktie bis zum Zieltag 10 % in die falsche Richtung läuft."),
    EVEN("Im Plus ab", "Ab diesem Kurs der Aktie bist du am Zieltag im Plus."),
    DAY("Je Tag", "Was ein Tag kostet oder bringt, an dem nichts passiert: der Zeitwert."),
    INVESTED("Einsatz", "Was der Kauf kostet. Die Stückzahl ist so gewählt, dass der schlechte Fall höchstens dein Risiko kostet."),
    COSTS("Kosten", "Was Kaufen und wieder Verkaufen kostet: Spanne und Gebühren."),
    DEAR("Preisurteil", "Ob das Produkt teuer oder günstig ist, gemessen daran, wie stark die Aktie in den letzten zwölf Monaten meist geschwankt hat."),
    BARRIER("Schwelle", "Wie weit der Kurs von der Schwelle weg ist, an der das Produkt endet oder seinen Bonus verliert."),
    LAST("Letzter Tag", "An diesem Tag wird abgerechnet."),
    ISSUER("Emittent", "Der Herausgeber des Produkts.");

    private final String label;
    private final String explanation;

    Question(String label, String explanation) {
        this.label = label;
        this.explanation = explanation;
    }

    String label() {
        return label;
    }

    /** One or two sentences for somebody who does not know the word. */
    String explanation() {
        return explanation;
    }
}
