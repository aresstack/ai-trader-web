package com.aresstack.aitrader.adapter.finviz.screener;

import com.aresstack.aitrader.adapter.finviz.shared.FinvizAccess;
import com.aresstack.aitrader.adapter.finviz.shared.FinvizHttp;
import com.aresstack.aitrader.application.research.screener.ScreenerPort;
import com.aresstack.aitrader.domain.research.screener.EarningsDate;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerTable;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Finviz as a screener provider. Two ways lead to a result table:
 *
 * <ul>
 *   <li>direct: one request to the member's screener export (Finviz Elite, "API and Exports"),
 *       which returns the whole result as CSV;</li>
 *   <li>manual: the user opens the profile in the browser and pastes the copied table.</li>
 * </ul>
 *
 * The free website is not fetched by the application. A run reads the screener table only; it
 * never requests pages of single stocks, options or quotes.
 */
public final class FinvizScreener implements ScreenerPort {
    public static final String PROVIDER = "finviz";
    /** The first profile: pullbacks of S&P 500 stocks that are still in a long-term uptrend. */
    public static final String PULLBACK_ID = "finviz-sp500-pullback";
    static final String PULLBACK_LINK = "https://finviz.com/screener/stocks?f=idx_sp500%2Cta_sma200_pa%2Cta_rsi_os40%2Cta_change_d2%2Csh_avgvol_o2000&ft=1&v=161&o=-earningsdate";

    private final Supplier<FinvizAccess> access;
    private final FinvizHttp.Transport transport;
    private final Clock clock;

    public FinvizScreener(Supplier<FinvizAccess> access) {
        this(access, FinvizHttp::get, Clock.systemUTC());
    }

    public FinvizScreener(Supplier<FinvizAccess> access, FinvizHttp.Transport transport, Clock clock) {
        this.access = access;
        this.transport = transport;
        this.clock = clock;
    }

    @Override public String provider() {
        return PROVIDER;
    }

    @Override public String providerName() {
        return "Finviz";
    }

    @Override public List<ScreenerProfile> presets() {
        return List.of(profileFromLink(PULLBACK_ID, "S&P 500 · Rücksetzer", PULLBACK_LINK));
    }

    @Override public ScreenerProfile profileFromLink(String id, String name, String link) {
        FinvizLink parsed = FinvizLink.parse(link);
        if (parsed.filters().isEmpty()) throw new IllegalArgumentException("Der Link enthält keine Filter.");
        return new ScreenerProfile(id, name, PROVIDER, parsed.filters(), parsed.view(), parsed.order());
    }

    @Override public Description describe(ScreenerProfile profile) {
        return new Description(profile.filters().stream().map(FinvizCatalog::filter).toList(), FinvizCatalog.view(profile.view()),
                FinvizCatalog.order(profile.order()), FinvizCatalog.universe(profile.filters()));
    }

    @Override public String link(ScreenerProfile profile) {
        return link(profile.filters(), profile.view(), profile.order()).browserLink();
    }

    @Override public boolean directAccess() {
        return access.get().available();
    }

    @Override public ScreenerTable fetch(ScreenerProfile profile) {
        FinvizAccess current = access.get();
        if (!current.available()) {
            throw new ScreenerException("Kein Finviz-Exportzugang hinterlegt. Bitte die Tabelle im Browser kopieren und einfügen.");
        }
        // One request for the whole result: the export has no pages.
        String separator = current.exportAddress().contains("?") ? "&" : "?";
        URI address = URI.create(current.exportAddress() + separator + link(profile.filters(), profile.view(), profile.order()).query()
                + "&auth=" + java.net.URLEncoder.encode(current.token(), java.nio.charset.StandardCharsets.UTF_8));
        FinvizHttp.Response response;
        try {
            response = transport.get(address);
        } catch (IOException failure) {
            throw new ScreenerException("Finviz ist nicht erreichbar.", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ScreenerException("Der Abruf wurde abgebrochen.", interrupted);
        }
        if (response.status() == 429) throw new ScreenerException("Finviz meldet zu viele Anfragen. Bitte in einigen Sekunden erneut versuchen.");
        if (response.status() == 401 || response.status() == 403) {
            throw new ScreenerException("Finviz lehnt den Exportzugang ab. Bitte Token und Abonnement prüfen.");
        }
        if (response.status() != 200) throw new ScreenerException("Finviz antwortet mit Status " + response.status() + ".");
        String body = response.body() == null ? "" : response.body();
        if (body.stripLeading().toLowerCase(Locale.ROOT).startsWith("<")) {
            throw new ScreenerException("Finviz liefert statt der Tabelle eine Webseite. Bitte Token und Abonnement prüfen.");
        }
        ScreenerTable table = FinvizTable.read(body, ScreenerTable.Access.DIRECT, today());
        // The export delivers every hit at once; a header without rows is a confirmed empty result.
        // A gap in its row numbers still means that rows are missing.
        return new ScreenerTable(table.columns(), table.rows(), table.rows().size(), table.pagesComplete(), table.rows().isEmpty(),
                ScreenerTable.Access.DIRECT, "", table.notes());
    }

    @Override public ScreenerTable read(ScreenerProfile profile, String copiedText) {
        return FinvizTable.read(copiedText, ScreenerTable.Access.MANUAL, today());
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(EarningsDate.US_MARKET));
    }

    private static FinvizLink link(List<String> filters, String view, String order) {
        return new FinvizLink(filters, view, order);
    }
}
