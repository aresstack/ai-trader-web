package demo.ui.fx.setup.access;

import com.aresstack.aitrader.adapter.context.FinnhubNews;
import com.aresstack.aitrader.adapter.context.MarketauxNews;
import com.aresstack.aitrader.application.port.AccessKeyVault;
import com.aresstack.aitrader.application.sources.DataSource;
import com.aresstack.aitrader.application.sources.DataSources;
import demo.ui.fx.research.news.ContextSettings;
import demo.ui.fx.research.news.SymbolAssignments;
import demo.ui.fx.research.screener.FinvizAccessSettings;
import demo.ui.fx.research.sources.DemoSources;
import demo.ui.fx.research.sources.SourceCatalog;
import demo.ui.fx.setup.access.Access.Entry;
import demo.ui.fx.setup.access.Access.Offer;
import demo.ui.fx.setup.access.Access.Page;
import demo.ui.fx.ui.KeyPage;

import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** The providers of news and data that need something from the user: a key, a name or an address. */
final class DataAccesses {
    private static final Offer FINNHUB = new Offer(SourceCatalog.FINNHUB.id(), "Finnhub",
            "Nachrichten, Zahlentermine und Analystenmeinungen zu US-Aktien", "kostenlos",
            "Der kostenlose Zugang ist laut Finnhub für die eigene, private Nutzung gedacht und erlaubt 60 Abfragen in der Minute.",
            List.of(key(KeyPage.FINNHUB)));
    private static final Offer MARKETAUX = new Offer(SourceCatalog.MARKETAUX.id(), "Marketaux",
            "Finanznachrichten zu US-Aktien mit gemessener Stimmung", "25 Abfragen am Tag kostenlos, mehr ab 29 $ im Monat",
            "Das Programm zählt die Abfragen des Tages mit und fragt deshalb selten.", List.of(key(KeyPage.MARKETAUX)));
    private static final Offer FINVIZ = new Offer(SourceCatalog.FINVIZ.id(), "Finviz Elite",
            "Schlagzeilen und Treffer des Finviz-Screeners ohne Kopieren", "39,50 $ im Monat",
            "Das persönliche Token steht bei Finviz unter „API and Exports“. Du kannst auch den ganzen Export-Link einfügen. Ohne Elite "
                    + "nimmst du den eigenen Screener des Programms.", List.of(key(KeyPage.FINVIZ)));
    private static final Offer SEC = new Offer(SourceCatalog.SEC.id(), "SEC",
            "Insidergeschäfte und Pflichtmeldungen der US-Unternehmen", "kostenlos",
            "Die US-Börsenaufsicht bittet bei automatischen Abrufen um einen Namen und eine E-Mail-Adresse. Beides geht nur an sec.gov "
                    + "und bleibt sonst auf diesem Rechner.", List.of());
    private static final Offer ARGOS = new Offer(SourceCatalog.ARGOS.id(), "Argos",
            "öffnet für die Berater den Artikel hinter einer Schlagzeile", "eigener Dienst",
            "Die Adresse, unter der dein Argos läuft. Verlangt es eine Anmeldung, gehört das Zugangstoken in den KeePass-Eintrag „Argos“. "
                    + "Bezahlschranken werden nicht umgangen.", List.of());
    private static final String CONTACT = "Name und E-Mail-Adresse";
    private static final String ADDRESS = "http://127.0.0.1:8085/";

    private DataAccesses() {
    }

    private static Page key(KeyPage.Page page) {
        return new Page("Schlüssel bei " + page.provider() + " anlegen", page.address());
    }

    /** @param changed told after every change, so that whoever reads the providers asks again */
    static List<Access> live(DataSources sources, KeePassAccess keePass, AccessKeyVault vault, ContextSettings providers,
                             SymbolAssignments contacts, FinvizAccessSettings finviz, Runnable changed) {
        return List.of(
                keyed(FINNHUB, sources, keePass, vault, FinnhubNews.KEY_ENTRY, FinnhubNews.KEY_LOCATION, providers, changed),
                keyed(MARKETAUX, sources, keePass, vault, MarketauxNews.KEY_ENTRY, MarketauxNews.KEY_LOCATION, providers, changed),
                new SourceAccess(FINVIZ, sources, keePass, Entry.key(pasted -> {
                    ExportLink link = ExportLink.of(pasted);
                    finviz.save(link.address().isEmpty() ? finviz.get().exportAddress() : link.address(), finviz.entry(), link.token());
                    changed.run();
                }), null),
                new SourceAccess(SEC, sources, keePass, Entry.text(CONTACT, contacts::secContact, contact -> {
                    contacts.setSecContact(contact);
                    changed.run();
                }), null),
                new SourceAccess(ARGOS, sources, keePass, Entry.text(ADDRESS, providers::argos, address -> {
                    providers.setArgos(address);
                    changed.run();
                }), null));
    }

    private static Access keyed(Offer offer, DataSources sources, KeePassAccess keePass, AccessKeyVault vault, String entry, String location,
                                ContextSettings providers, Runnable changed) {
        return new SourceAccess(offer, sources, keePass, Entry.key(key -> {
            vault.store(entry, location, key);
            // Whoever enters a key wants the provider to be asked.
            providers.enable(offer.id(), true);
            changed.run();
        }), on -> {
            providers.enable(offer.id(), on);
            changed.run();
        });
    }

    /** The same list over the demo's invented providers: whatever is entered works, and nothing is kept. */
    static List<Access> demo(DataSources sources, KeePassAccess keePass) {
        return List.of(
                new SourceAccess(FINNHUB, sources, keePass, Entry.key(key -> DemoSources.setUp(sources, SourceCatalog.FINNHUB)),
                        demoChoice(sources, SourceCatalog.FINNHUB)),
                new SourceAccess(MARKETAUX, sources, keePass, Entry.key(key -> DemoSources.setUp(sources, SourceCatalog.MARKETAUX)),
                        demoChoice(sources, SourceCatalog.MARKETAUX)),
                new SourceAccess(FINVIZ, sources, keePass, Entry.key(key -> DemoSources.setUp(sources, SourceCatalog.FINVIZ)), null),
                new SourceAccess(SEC, sources, keePass, demoText(CONTACT, "Erika Beispiel, erika@example.org", sources, SourceCatalog.SEC), null),
                new SourceAccess(ARGOS, sources, keePass, demoText(ADDRESS, "", sources, SourceCatalog.ARGOS), null));
    }

    private static Consumer<Boolean> demoChoice(DataSources sources, DataSource source) {
        return on -> {
            if (on) DemoSources.setUp(sources, source);
            else DemoSources.switchOff(sources, source);
        };
    }

    private static Entry demoText(String prompt, String first, DataSources sources, DataSource source) {
        AtomicReference<String> now = new AtomicReference<>(first);
        return Entry.text(prompt, now::get, text -> {
            now.set(text);
            if (!text.isEmpty()) DemoSources.setUp(sources, source);
        });
    }

    /**
     * What was pasted for the export of Finviz: the token alone, or the link Finviz shows with the token in it.
     *
     * @param address the link without its parameters; empty when only the token was pasted
     */
    record ExportLink(String address, String token) {
        private static final String TOKEN = "auth=";

        static ExportLink of(String pasted) {
            if (!pasted.regionMatches(true, 0, "http", 0, 4)) return new ExportLink("", pasted);
            URI link;
            try {
                link = URI.create(pasted);
            } catch (IllegalArgumentException malformed) {
                throw new IllegalStateException("Der Link ist nicht lesbar. Kopiere ihn bei Finviz noch einmal.");
            }
            String query = link.getRawQuery() == null ? "" : link.getRawQuery();
            for (String part : query.split("&")) {
                if (part.startsWith(TOKEN) && part.length() > TOKEN.length()) {
                    return new ExportLink(pasted.substring(0, pasted.indexOf('?')), part.substring(TOKEN.length()));
                }
            }
            throw new IllegalStateException("In diesem Link steht kein Token. Nimm den Export-Link aus „API and Exports“.");
        }
    }
}
