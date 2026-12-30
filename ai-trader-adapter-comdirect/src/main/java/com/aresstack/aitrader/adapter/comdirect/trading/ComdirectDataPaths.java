package com.aresstack.aitrader.adapter.comdirect.trading;

import com.aresstack.aitrader.domain.trading.Verification;
import com.aresstack.aitrader.domain.trading.data.DataPath;

import java.util.List;

/**
 * How well each live data path is proven. "Live belegt" needs a documented observation in a
 * logged-in session; a decoder that only ever saw a synthetic payload is "nur Fixture"; a path
 * built from analysis of the web client without a recorded answer is "unverifiziert"; a path
 * with no confirmed contract at all is "fehlt". The sources are the documents under
 * {@code docs/analysis} and {@code docs/domain}.
 */
final class ComdirectDataPaths {
    private ComdirectDataPaths() {
    }

    /** @param customerSession whether the Informer currently reads with the login's web session */
    static List<DataPath> all(boolean customerSession) {
        return List.of(
                new DataPath(DataPath.QUOTES, "Kurse (TBMX ticker)", Verification.LIVE_PROVEN,
                        "Lesender Ticker in angemeldeter Sitzung beobachtet: qualityId, last, bid, ask mit eigener Zeit und Größe "
                                + "(docs/analysis/2026-12-15-live-market-data-proof-of-concept.md). Als Qualitätswert wurde nur „realtime“ "
                                + "live gesehen; „delayed“ stammt aus der Client-Analyse."),
                new DataPath(DataPath.BARS, "Kerzenhistorie (TBMX aggregateHistory)", Verification.LIVE_PROVEN,
                        "Aggregatliste in angemeldeter Sitzung gelesen (docs/analysis/2026-12-15-live-history-proof-of-concept.md). Unbelegt: Bedeutung von expectedClosingTime und "
                                + "lastAggregateEndTime, Verhalten des laufenden Abos nach einem Reconnect, Lückenfreiheit "
                                + "(docs/domain/history-live-web.md)."),
                new DataPath(DataPath.ACCOUNT_POSITIONS, "Depotpositionen (TBMX portfolio)", Verification.UNVERIFIED,
                        "Feldnamen und Typen in angemeldeter Sitzung erhoben (docs/analysis/2026-12-16-account-schema-probe.md); "
                                + "Feldwerte und Währung der Einstandskosten sind nicht bestätigt, der Decoder ist nur synthetisch "
                                + "getestet (docs/domain/portfolio.md). Freie Stücke meldet der Broker nicht; sie werden aus Bestand "
                                + "und arbeitenden Verkaufsorders gerechnet."),
                new DataPath(DataPath.ACCOUNT_ORDERS, "Eigene Orders und Ausführungen", Verification.FIXTURE_ONLY,
                        "Nur mit synthetischer Orderantwort getestet; eine nichtleere Antwort des Brokers wurde noch nicht "
                                + "beobachtet. Ausführungen tragen keine Kennung, Doppelte werden über Menge, Preis und Zeit erkannt."),
                new DataPath(DataPath.BROKER_COSTS, "Kostenauskunft (TBMX costs)", Verification.UNVERIFIED,
                        "Anfrage und Antwort aus dem Programmcode des Web-Clients abgelesen "
                                + "(docs/analysis/2026-12-28-order-services-static.md); die Antwort ist noch nicht mit einer "
                                + "echten verglichen. Fehlende Beträge bleiben leer."),
                new DataPath(DataPath.PRODUCT_SHEETS, "Produktstammdaten (Informer-Detailseite)", Verification.UNVERIFIED,
                        "Adresse nach dem Muster der Finder-Trefferlinks (ISIN unter /inf/optionsscheine bzw. /inf/zertifikate); "
                                + "Seitenaufbau und Feldnamen nur mit synthetischer Seite getestet."),
                new DataPath(DataPath.UNDERLYING_LINKS, "Basiswert-Zuordnung", Verification.UNVERIFIED,
                        "Aus Stammdaten des Brokers (Typ) und dem Feld „Basiswert“ des Produktblatts über die Brokersuche; "
                                + "mehrere Treffer bleiben mehrdeutig. Live nicht geprüft."),
                new DataPath(DataPath.FX_RATES, "Wechselkurse", Verification.LIVE_PROVEN,
                        "EUR/USD in angemeldeter Sitzung gelesen (2026-12-29): Suche nach der WKN 965275, Treffer „FX Cross Rate EUR/USD“ "
                                + "am Platz FX. Andere Paare sind unbelegt; für sie und ohne Verbindung gilt der Referenzkurs der EZB "
                                + "(docs/domain/waehrungen.md)."),
                new DataPath(DataPath.PRICE_GRIDS, "Preisraster", Verification.MISSING,
                        "Ordermöglichkeiten des Handelsplatzes (createCaps/tradeExchanges) sind nicht bestätigt; das Raster "
                                + "bleibt unbekannt und Limits werden nicht geprüft."),
                new DataPath(DataPath.FUNDAMENTALS, "Fundamentaldaten (Informer)", Verification.LIVE_PROVEN,
                        "Öffentliche Seiten live gelesen (docs/analysis/2026-12-17-implementation-status.md); Prognose und Analysten "
                                + (customerSession ? "mit der Websitzung der Anmeldung." : "nur mit Websitzung der Anmeldung, derzeit keine.")),
                new DataPath("trading-calendar", "Handelskalender", Verification.UNVERIFIED,
                        "Montag bis Freitag; Handelszeiten und Feiertage als feste Regel nur für Xetra und Frankfurt, "
                                + "sonst Feiertage unbekannt. Keine Quelle im Brokerzugang."),
                new DataPath("reconnect", "Wiederverbindung der Feeds", Verification.FIXTURE_ONLY,
                        "Abbruch, Kennzeichnung als veraltet und erneutes Öffnen der Abos sind mit dem Demo-Adapter getestet; "
                                + "der mehrstündige Live-Test der Sitzung steht aus (docs/architecture/session-recovery.md)."));
    }
}
