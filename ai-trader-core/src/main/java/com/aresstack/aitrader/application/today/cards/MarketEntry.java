package com.aresstack.aitrader.application.today.cards;

import com.aresstack.aitrader.application.today.MarketSentence.Group;

import java.util.List;
import java.util.Objects;

/**
 * One market the card "Märkte" can show.
 *
 * @param key      names it in what the user chose; never changes
 * @param name     as it is read on the card
 * @param group    what it says about the markets as a whole
 * @param tech     consists mostly of technology shares
 * @param hours    when its price is made
 * @param ids      identifiers of the broker for it, tried in this order; empty for a yield
 * @param early    an indication of the same market outside its hours; empty for none
 * @param rate     id of an interest rate instead of a security, e.g. "UST10Y"; empty for none
 * @param decimals decimals of its price
 * @param unit     what stands behind the price, e.g. "$"; empty for points
 * @param meaning  what it is, in one sentence, for the tooltip
 */
public record MarketEntry(String key, String name, Group group, boolean tech, Hours hours, List<String> ids, List<String> early,
                          String rate, int decimals, String unit, String meaning) {
    public enum Hours { XETRA, NEW_YORK, ASIA, AROUND_THE_CLOCK }

    /** The identifier that stands for the pair of euro and dollar, which no single number names at every broker. */
    static final String EUR_USD = "EUR/USD";

    public MarketEntry {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(name, "name");
        ids = ids == null ? List.of() : List.copyOf(ids);
        early = early == null ? List.of() : List.copyOf(early);
        rate = rate == null ? "" : rate;
        unit = unit == null ? "" : unit;
        meaning = meaning == null ? "" : meaning;
    }

    private static MarketEntry index(String key, String name, Group group, boolean tech, Hours hours, String id, String early, String meaning) {
        return new MarketEntry(key, name, group, tech, hours, List.of(id), early.isEmpty() ? List.of() : List.of(early), "", 2, "", meaning);
    }

    /** What the card shows until the user chooses. */
    public static final List<String> STANDARD = List.of("dax", "mdax", "stoxx50", "sp500", "nasdaq100", "dow", "eurusd", "oil", "gold", "ust10y");

    /** Everything that can be chosen, by the numbers it has in Germany. */
    public static List<MarketEntry> all() {
        return List.of(
                index("dax", "DAX", Group.EUROPE, false, Hours.XETRA, "DE0008469008", "DE000GVEDAX4", "Die 40 größten deutschen Unternehmen."),
                index("mdax", "MDAX", Group.EUROPE, false, Hours.XETRA, "DE0008467416", "", "50 mittelgroße deutsche Unternehmen."),
                index("sdax", "SDAX", Group.EUROPE, false, Hours.XETRA, "DE0009653386", "", "70 kleinere deutsche Unternehmen."),
                index("tecdax", "TecDAX", Group.EUROPE, true, Hours.XETRA, "DE0007203275", "", "30 deutsche Technologieunternehmen."),
                index("stoxx50", "Euro Stoxx 50", Group.EUROPE, false, Hours.XETRA, "EU0009658145", "", "50 große Unternehmen aus dem Euroraum."),
                index("sp500", "S&P 500", Group.USA, false, Hours.NEW_YORK, "US6488151084", "DE000GVESPX0", "500 große US-Unternehmen, das wichtigste Maß für die US-Börsen."),
                index("nasdaq100", "Nasdaq 100", Group.USA, true, Hours.NEW_YORK, "US6311011026", "", "100 große Werte der Börse Nasdaq, vor allem Technologie."),
                index("dow", "Dow Jones", Group.USA, false, Hours.NEW_YORK, "US2605661048", "DE000GVEDJI6", "30 bekannte US-Unternehmen."),
                index("nasdaq", "Nasdaq Composite", Group.OTHER, true, Hours.NEW_YORK, "XC0009694271", "", "Alle Werte der Börse Nasdaq."),
                index("nikkei", "Nikkei 225", Group.OTHER, false, Hours.ASIA, "JP9010C00002", "", "225 große japanische Unternehmen."),
                index("hangseng", "Hang Seng", Group.OTHER, false, Hours.ASIA, "HK0000004322", "", "Große Unternehmen an der Börse Hongkong."),
                index("vdax", "VDAX-New", Group.OTHER, false, Hours.XETRA, "DE000A0DMX99", "",
                        "Wie stark der DAX nach Meinung des Optionsmarkts schwanken wird. Er steigt, wenn die Anleger nervös werden."),
                new MarketEntry("eurusd", "Euro/Dollar", Group.EURO, false, Hours.AROUND_THE_CLOCK, List.of(EUR_USD), List.of(), "", 4, "$",
                        "So viele US-Dollar kostet ein Euro. Steigt der Euro, sind US-Aktien in Euro weniger wert."),
                new MarketEntry("oil", "Öl (Brent)", Group.OIL, false, Hours.AROUND_THE_CLOCK, List.of("XC0009677409", "967740"), List.of(), "", 2, "$",
                        "Ein Fass Nordseeöl der Sorte Brent."),
                new MarketEntry("gold", "Gold", Group.GOLD, false, Hours.AROUND_THE_CLOCK, List.of("XC0009655157", "965515"), List.of(), "", 2, "$",
                        "Eine Feinunze Gold, rund 31 Gramm. Gold ist oft gefragt, wenn Anleger Sicherheit suchen."),
                new MarketEntry("silver", "Silber", Group.OTHER, false, Hours.AROUND_THE_CLOCK, List.of("XC0009653103", "965310"), List.of(), "", 2, "$",
                        "Eine Feinunze Silber, rund 31 Gramm."),
                new MarketEntry("ust10y", "Zinsen USA", Group.RATES, false, Hours.NEW_YORK, List.of(), List.of(), "UST10Y", 2, "%",
                        "Rendite der zehnjährigen US-Staatsanleihe, der wichtigste Zins der Welt. Steigt er, werden Kredite teurer; das drückt vor allem auf Technologiewerte."));
    }
}
