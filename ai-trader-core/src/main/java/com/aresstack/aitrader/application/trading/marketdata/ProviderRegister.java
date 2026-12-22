package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess;
import com.aresstack.aitrader.domain.trading.marketdata.ProviderAccess.Verdict;

import java.time.LocalDate;
import java.util.List;

/**
 * The providers considered as price sources and what their published terms say about reading
 * them with a program. Only what is cleared is fetched; the rest is listed so the gap is visible.
 * Re-read the terms before changing a verdict; they are not legal advice.
 */
public final class ProviderRegister {
    private static final LocalDate CHECKED = LocalDate.of(2026, 12, 22);

    private ProviderRegister() {
    }

    public static List<ProviderAccess> all() {
        return List.of(
                new ProviderAccess("comdirect", "comdirect Web-ProTrader und Informer", Verdict.IN_USE,
                        "Kurse aller Handelsplätze kommen über die eigene angemeldete Sitzung; welche davon in Echtzeit "
                                + "freigeschaltet sind, wird je Handelsplatz am gelieferten Kurs abgelesen.",
                        "", CHECKED, "Handelsplatzkurse, Produktblatt und Wechselkurs über die bestehende Datenversorgung."),
                new ProviderAccess("morgan-stanley", "Morgan Stanley Zertifikate (Emittentenseite)", Verdict.NOT_CLEARED,
                        "Die Nutzungsbedingungen nennen keinen automatisierten Abruf, verlangen aber für das Kopieren oder "
                                + "Weitergeben von Inhalten die vorherige schriftliche Zustimmung; Kurse dort sind indikativ und "
                                + "können verzögert sein.",
                        "https://zertifikate.morganstanley.com/nutzungsbedingungen", CHECKED,
                        "Kein Abruf der Emittentenseite. Die Basiswertindikation wird nur gelesen, wenn das Produktblatt der "
                                + "eigenen Datenversorgung sie enthält. Ein Adapter kann nach schriftlicher Zustimmung ergänzt werden."),
                new ProviderAccess("tradegate", "Tradegate (Website)", Verdict.FORBIDDEN,
                        "Die Nutzungsbedingungen der Website untersagen automatisierte oder computergenerierte Zugriffe "
                                + "ausdrücklich und ebenso das Speichern oder Weitergeben der Kurse.",
                        "https://www.tradegatebsx.com/nutzungsbedingung.php", CHECKED,
                        "Kein Abruf der Website. Tradegate-Kurse kommen als Handelsplatz über die Brokersitzung."),
                new ProviderAccess("lang-schwarz", "Lang & Schwarz (Website)", Verdict.NOT_CLEARED,
                        "Die Bedingungen erlauben Kopien nur für persönliche, private, nicht kommerzielle Zwecke und sagen "
                                + "nichts zum automatisierten Abruf.",
                        "https://www.ls-tc.de", CHECKED,
                        "Kein Abruf der Website. Kurse dieses Handelsplatzes kommen, soweit geliefert, über die Brokersitzung."),
                new ProviderAccess("finviz", "Finviz", Verdict.ELSEWHERE,
                        "Gehört zum Screener-Modul; dessen Werte können als verzögerte Fremdquelle eingehängt werden.",
                        "", CHECKED, "Hier kein eigener Abruf."));
    }
}
