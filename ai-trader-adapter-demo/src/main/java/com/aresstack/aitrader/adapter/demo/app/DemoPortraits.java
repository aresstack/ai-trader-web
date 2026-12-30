package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the invented companies of the demo do, in one sentence each, and the industry each belongs to. The industries
 * carry the names of the application's own list of real companies, so similar companies are found the same way.
 */
public final class DemoPortraits {
    /** Symbol, industry, sentence; the sentence leaves the company's name out, it stands above it. */
    private static final String TEXT = """
            ARVX|Software|Verkauft Bürosoftware im Abo und vermietet Rechenleistung aus eigenen Rechenzentren.
            QNDL|Software|Hilft Firmen, ihre Daten auszuwerten und Vorhersagen daraus zu machen.
            NBSC|Software|Betreibt Rechenzentren, in denen andere Firmen ihre Programme laufen lassen.
            LMOD|Halbleiter|Entwickelt Grafikchips für Computerspiele, Rechenzentren und künstliche Intelligenz.
            PXMR|Halbleiter|Entwickelt Prozessoren für Notebooks, Server und Spielkonsolen.
            VTRY|Halbleiter|Baut Chips, die in Elektroautos den Strom steuern, und verdient damit noch kein Geld.
            DTMR|Computer und Geräte|Stellt Festplatten und Speicher her, vor allem für große Rechenzentren.
            KSTN|Netzwerk- und Funktechnik|Liefert Geräte, die Computer in Firmen und Rechenzentren miteinander verbinden.
            CYGR|Software|Schützt die Computer von Firmen im Abo vor Hackern und Schadprogrammen.
            HLVX|Medien und Unterhaltung|Dreht Filme und Serien, betreibt Fernsehsender und einige Freizeitparks.
            STLK|Medien und Unterhaltung|Zeigt Filme und Serien im Abo über das Internet, inzwischen auch mit Werbung.
            TLBK|Telekommunikation|Verkauft Handyverträge und schnelles Internet an Haushalte und Firmen.
            SCTA|Internet|Betreibt soziale Netzwerke und lebt von der Werbung zwischen den Beiträgen.
            EVTH|Online-Handel|Verkauft fast alles über das Internet und vermietet nebenbei Rechenleistung.
            MLWK|Autohersteller|Baut Geländewagen, Pick-ups und seit einigen Jahren Elektroautos.
            CSBR|Wohnungsbau|Baut und verkauft Einfamilienhäuser, vor allem in den wärmeren Bundesstaaten.
            TRHV|Mode und Luxus|Verkauft Wanderschuhe, Jacken und Rucksäcke in eigenen Läden und im Internet.
            GSTR|Restaurants|Betreibt Schnellrestaurants, die meisten davon gehören selbständigen Wirten.
            VYLN|Reisen und Freizeit|Vermittelt im Internet Flüge, Hotels und Ferienwohnungen und bekommt dafür Provision.
            FRNC|Reisen und Freizeit|Betreibt Hotels unter mehreren Namen, von der Raststätte bis zum Luxushotel.
            BRWD|Lebensmittel|Stellt Nudeln, Soßen, Müsli und Tiefkühlgerichte für den Supermarkt her.
            CLDB|Getränke|Stellt Limonaden, Säfte und Mineralwasser her und verkauft sie in aller Welt.
            HSTD|Haushalt und Körperpflege|Stellt Waschmittel, Windeln und Putzmittel her, die fast jeder Haushalt braucht.
            PNTV|Supermärkte|Betreibt große Supermärkte mit günstigen Preisen und liefert auch nach Hause.
            SLKN|Haushalt und Körperpflege|Stellt Cremes, Shampoos und Make-up her, von günstig bis teuer.
            MRDV|Biotechnologie|Forscht an Mitteln gegen Krebs, hat aber noch keines auf dem Markt.
            GNRL|Biotechnologie|Verkauft Gentherapien gegen seltene Krankheiten und forscht an weiteren.
            CRVT|Pharma|Stellt verschreibungspflichtige Arzneien her, vor allem gegen Diabetes und Bluthochdruck.
            SLBX|Medizintechnik|Baut Herzschrittmacher, Insulinpumpen und Geräte für den Operationssaal.
            ORTL|Medizintechnik|Stellt künstliche Hüften und Knie her und Roboter, die beim Einsetzen helfen.
            VTLN|Krankenversicherer|Versichert Beschäftigte und Rentner gegen Krankheit und betreibt eigene Arztpraxen.
            LBRZ|Labore und Auftragsforschung|Untersucht Blutproben für Ärzte und baut Geräte für Labore.
            HVPT|Banken|Größte Bank des Demo-Markts mit Konten, Krediten, Kreditkarten und Beratung von Firmen.
            GRVB|Banken|Bank für Privatkunden und kleine Firmen mit Filialen im ganzen Land.
            LDGW|Zahlungsdienste|Betreibt das Netz, über das Kreditkarten in Läden und im Internet bezahlen.
            PYLT|Zahlungsdienste|Lässt Kunden im Internet und mit dem Handy bezahlen und verdient an jeder Zahlung.
            CNTR|Vermögensverwalter und Börsen|Legt das Geld von Rentenkassen und Privatleuten in Fonds und Immobilien an.
            OKMT|Versicherungen|Versichert Häuser, Autos und Firmen gegen Schäden.
            BRKN|Vermögensverwalter und Börsen|Betreibt Börsen für Aktien, Rohstoffe und Terminkontrakte und verkauft Kursdaten.
            ARLY|Luftfahrt und Rüstung|Baut Passagierflugzeuge und kämpft seit Jahren mit Verlusten in der Fertigung.
            IRQL|Maschinenbau|Baut Traktoren und Mähdrescher und verleiht das Geld zum Kauf gleich mit.
            FRMR|Transport und Logistik|Bringt Pakete und Paletten mit eigenen Lastwagen und Flugzeugen ans Ziel.
            RLBN|Eisenbahn|Fährt Güterzüge auf eigenen Schienen quer durch den Westen des Landes.
            BLDO|Maschinenbau|Baut Bagger, Kräne und Motoren für Baustellen und Minen.
            SCRN|Luftfahrt und Rüstung|Baut Kampfflugzeuge, Raketen und Satelliten, fast nur für Regierungen.
            WSTL|Entsorgung|Holt Müll ab, betreibt Deponien und verkauft, was sich wiederverwerten lässt.
            PTVN|Öl und Gas|Fördert Öl und Gas, verarbeitet beides und betreibt Tankstellen.
            CDRS|Öl und Gas|Sucht und fördert Öl und Gas, vor allem aus Schiefergestein.
            DRLM|Öl-Dienstleister|Bohrt im Auftrag der Ölfirmen und vermietet ihnen Geräte und Fachleute.
            PPST|Öl und Gas|Betreibt Rohrleitungen und Tanklager und bekommt eine Gebühr für jede Durchleitung.
            CMVT|Chemie|Stellt Kunststoffe, Lacke und Klebstoffe für die Industrie her.
            AUVT|Gold und Silber|Fördert Gold in eigenen Minen; der Gewinn hängt stark am Goldpreis.
            STMC|Metalle und Bergbau|Schmilzt Schrott zu Stahl für Autos, Brücken und Häuser.
            PPYR|Verpackung und Papier|Stellt Kartons, Papiertüten und Getränkedosen her.
            GRWL|Versorger|Versorgt mehrere Bundesstaaten mit Strom; die Preise genehmigt die Behörde.
            AQTR|Versorger|Versorgt Städte mit Trinkwasser und reinigt ihr Abwasser.
            SLNT|Erneuerbare Energien|Baut und betreibt Windparks und Solaranlagen und verkauft den Strom.
            OFCT|Immobilien|Vermietet Bürohäuser in großen Städten; ein Teil davon steht leer.
            WRVL|Immobilien|Vermietet Lagerhallen an Online-Händler und Paketdienste.
            TWLY|Immobilien|Vermietet Funkmasten an die Anbieter von Handynetzen.
            DEMO-A|Maschinenbau|Baut Werkzeugmaschinen und Fertigungsstraßen für die Autoindustrie.
            DEMO-US|Halbleiter|Entwickelt Prozessoren für Rechenzentren und lässt sie von anderen fertigen.
            DEMO-B|Software|Schreibt Programme, mit denen Fabriken ihre Maschinen steuern und überwachen.
            DEMO-C|Chemie|Stellt Lacke, Klebstoffe und Zusätze für Kunststoffe her.
            DEMO-D|Versorger|Erzeugt Strom aus Wind, Wasser und Gas und liefert ihn an Haushalte und Firmen.
            DEMO-E|Banken|Bank für Privatkunden und den Mittelstand mit Filialen in ganz Demoland.
            DEMO-F|Pharma|Entwickelt und verkauft Arzneien gegen Asthma und Rheuma.
            DEMO-G|Autohersteller|Baut Mittelklassewagen und Transporter und stellt gerade auf Elektroantrieb um.
            DEMO-H|Einzelhandel|Betreibt Baumärkte und Gartencenter in mehreren Ländern.
            DEMO-I|Versicherungen|Versichert Autos, Häuser und Leben und legt die Beiträge am Kapitalmarkt an.
            DEMO-J|Software|Verkauft Software für Buchhaltung und Lager an mittelgroße Firmen.
            DEMO-K|Transport und Logistik|Fährt Waren mit Lastwagen und Zügen durch Europa und betreibt Lagerhäuser.
            """;

    private record Portrait(String industry, String sentence) {
    }

    private static final Map<String, Portrait> ALL = read();

    private DemoPortraits() {
    }

    private static Map<String, Portrait> read() {
        Map<String, Portrait> portraits = new LinkedHashMap<>();
        TEXT.lines().filter(line -> !line.isBlank()).map(line -> line.split("\\|")).forEach(parts -> portraits.put(parts[0], new Portrait(parts[1], parts[2])));
        return portraits;
    }

    /** What a company does; empty for one nobody described. */
    public static String sentence(DemoCompanies.Company company) {
        Portrait portrait = of(company);
        return portrait == null ? "" : portrait.sentence();
    }

    /** The industry by its name in the application's list of companies; empty for one nobody described. */
    static String industry(DemoCompanies.Company company) {
        Portrait portrait = of(company);
        return portrait == null ? "" : portrait.industry();
    }

    private static Portrait of(DemoCompanies.Company company) {
        Portrait own = ALL.get(company.instrument().id());
        return own != null ? own : ALL.get(company.instrument().symbol());
    }

    /** The demo's companies in the form in which the application keeps the real ones. */
    public static CompanyDirectory directory() {
        List<CompanyDirectory.Entry> entries = new ArrayList<>();
        for (DemoCompanies.Company company : DemoCompanies.everywhere()) {
            Portrait portrait = of(company);
            if (portrait != null) entries.add(new CompanyDirectory.Entry(company.isin(), portrait.industry(), portrait.sentence()));
        }
        return CompanyDirectory.of(entries);
    }
}
