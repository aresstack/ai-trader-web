package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What an exchange-traded fund invests in, the way somebody looks for one: a part of the world, a sector or a topic. Funds of one
 * area are worth comparing with each other even if they follow different indexes.
 */
public enum EtfArea {
    WORLD(Kind.REGIONS, "Welt", "Große Unternehmen aus vielen Ländern, rund zwei Drittel davon aus den USA."),
    USA(Kind.REGIONS, "USA", "Die 500 größten Unternehmen der USA."),
    NASDAQ(Kind.REGIONS, "Nasdaq 100", "Die 100 größten Unternehmen der US-Börse Nasdaq ohne Banken, darunter viele Technologiewerte."),
    EUROPE(Kind.REGIONS, "Europa", "Große Unternehmen aus Europa, auch aus Großbritannien und der Schweiz."),
    EUROZONE(Kind.REGIONS, "Euroraum", "Große Unternehmen aus den Ländern, in denen mit Euro bezahlt wird."),
    GERMANY(Kind.REGIONS, "Deutschland", "Unternehmen aus DAX und MDAX."),
    EMERGING(Kind.REGIONS, "Schwellenländer", "Unternehmen aus Taiwan, China, Indien, Südkorea, Brasilien und weiteren Ländern im Aufbau."),
    JAPAN(Kind.REGIONS, "Japan", "Große Unternehmen aus Japan."),
    CHINA(Kind.REGIONS, "China", "Unternehmen aus China. „China A“ und „CSI 300“ sind Aktien, die auf dem Festland gehandelt werden."),
    INDIA(Kind.REGIONS, "Indien", "Große Unternehmen aus Indien."),
    SMALL(Kind.REGIONS, "Kleine Unternehmen", "Kleinere Unternehmen aus den Industrieländern, sie schwanken stärker als große."),
    TECHNOLOGY(Sector.TECHNOLOGY),
    COMMUNICATION(Sector.COMMUNICATION),
    DISCRETIONARY(Sector.DISCRETIONARY),
    STAPLES(Sector.STAPLES),
    HEALTH(Sector.HEALTH),
    FINANCIALS(Sector.FINANCIALS),
    INDUSTRIALS(Sector.INDUSTRIALS),
    ENERGY(Sector.ENERGY),
    MATERIALS(Sector.MATERIALS),
    UTILITIES(Sector.UTILITIES),
    REAL_ESTATE(Sector.REAL_ESTATE),
    DIVIDENDS(Kind.TOPICS, "Dividenden", "Unternehmen, die viel oder seit Jahren immer mehr ausschütten."),
    SEMICONDUCTORS(Kind.TOPICS, "Halbleiter", "Hersteller von Chips und der Maschinen dafür."),
    AI(Kind.TOPICS, "Künstliche Intelligenz", "Unternehmen, die mit künstlicher Intelligenz Geld verdienen oder die Technik dafür liefern."),
    DEFENCE(Kind.TOPICS, "Rüstung", "Unternehmen aus Rüstung und Luftfahrt."),
    CLEAN_ENERGY(Kind.TOPICS, "Erneuerbare Energien", "Unternehmen aus Wind- und Solarkraft und was dazugehört."),
    URANIUM(Kind.TOPICS, "Kernenergie und Uran", "Uranminen und Unternehmen, die Kernkraftwerke bauen oder beliefern."),
    GOLD(Kind.TOPICS, "Gold", "Mit Goldbarren hinterlegte Wertpapiere. Rechtlich sind es Schuldverschreibungen (ETC) und keine Fonds."),
    MONEY_MARKET(Kind.TOPICS, "Geldmarkt", "Zinsen von Tag zu Tag, fast ohne Schwankungen.");

    /** The three ways to look for a fund. */
    public enum Kind {
        REGIONS("Regionen"), SECTORS("Branchen"), TOPICS("Themen");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public List<EtfArea> areas() {
            return Arrays.stream(EtfArea.values()).filter(area -> area.kind == this).toList();
        }
    }

    private final Kind kind;
    private final String label;
    private final String meaning;
    private final Sector sector;

    EtfArea(Kind kind, String label, String meaning) {
        this(kind, label, meaning, null);
    }

    EtfArea(Sector sector) {
        this(Kind.SECTORS, sector.label(), "Unternehmen der Branche " + sector.label() + ", aus aller Welt oder nur aus den USA oder Europa.", sector);
    }

    EtfArea(Kind kind, String label, String meaning, Sector sector) {
        this.kind = kind;
        this.label = label;
        this.meaning = meaning;
        this.sector = sector;
    }

    public Kind kind() {
        return kind;
    }

    /** What people call it, e.g. "Schwellenländer". */
    public String label() {
        return label;
    }

    /** One sentence for somebody who does not know the word. */
    public String meaning() {
        return meaning;
    }

    /** The sector of the shares inside, for the areas that are one. */
    public Optional<Sector> sector() {
        return Optional.ofNullable(sector);
    }

    public static EtfArea of(Sector sector) {
        return Arrays.stream(values()).filter(area -> area.sector == sector).findFirst().orElseThrow();
    }

    /** By its label or its name, in any case. */
    public static Optional<EtfArea> of(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        String asked = text.strip().toLowerCase(Locale.GERMAN);
        return Arrays.stream(values()).filter(area -> area.label.toLowerCase(Locale.GERMAN).equals(asked)
                || area.name().toLowerCase(Locale.ROOT).equals(asked)).findFirst();
    }
}
