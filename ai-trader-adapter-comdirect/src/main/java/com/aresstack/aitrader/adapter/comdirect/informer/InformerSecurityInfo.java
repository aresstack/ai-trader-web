package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.DividendRecord;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Comdirect Informer reader for one security's profile, fundamentals, dividends and analyst
 * ratings. Public pages are read without any session; the customer-only pages (forecast,
 * analyst ratings) are read with the broker login's web session when there is one and are
 * reported as {@link DataAvailability#LOGIN_REQUIRED} otherwise. Every table the provider shows
 * is kept verbatim as a section, so nothing is lost when a layout is not interpreted.
 */
public final class InformerSecurityInfo implements SecurityInfoPort {
    public static final String SOURCE = "Comdirect Informer";
    static final String BASE = "https://www.comdirect.de";
    private static final System.Logger LOG = System.getLogger("com.aresstack.aitrader.adapter.comdirect.informer");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yy");
    private static final DateTimeFormatter LONG_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final Function<CustomerWebSession, BrowserBridge> browsers;
    private final Supplier<Optional<CustomerWebSession>> sessions;

    /**
     * @param browsers supplies a fresh browser per collection, with the given session's cookies or none for null
     * @param sessions the broker login's current web session, empty when not connected
     */
    public InformerSecurityInfo(Function<CustomerWebSession, BrowserBridge> browsers, Supplier<Optional<CustomerWebSession>> sessions) {
        this.browsers = browsers;
        this.sessions = sessions == null ? Optional::empty : sessions;
    }

    @Override public boolean authenticated() {
        return sessions.get().filter(session -> !session.isEmpty()).isPresent();
    }

    // ── Fundamentals ───────────────────────────────────────────

    @Override public java.util.Optional<Instant> authenticatedSince() {
        return sessions.get().filter(session -> !session.isEmpty() && session.capturedAt() > 0)
                .map(session -> Instant.ofEpochMilli(session.capturedAt()));
    }

    /**
     * The company pages are public, so a customer session is an extra for the forecast, never a
     * condition: when the read with the session does not yield the security's page (login wall,
     * unexpected page), the public pages are read without it and the note says what happened.
     */
    @Override public SecurityFundamentals collectFundamentals(String isin) {
        CustomerWebSession session = sessions.get().filter(candidate -> !candidate.isEmpty()).orElse(null);
        if (session == null) return collectFundamentals(isin, null, new ArrayList<>());
        List<String> trail = new ArrayList<>();
        SecurityFundamentals withSession = collectFundamentals(isin, session, trail);
        if (withSession.availability() == DataAvailability.AVAILABLE) {
            if (withSession.forecast() == DataAvailability.LOGIN_REQUIRED) {
                String note = "Prognose: Der Informer hat die Kundensitzung nicht angenommen. " + diagnosis(session, trail);
                LOG.log(System.Logger.Level.WARNING, "{0}: {1}", isin, note);
                return withNote(withSession, note);
            }
            return withSession;
        }
        String problem = withSession.error() == null ? "unerwartete Seite" : withSession.error();
        String note = "Mit Kundensitzung nicht lesbar (" + problem + "), deshalb öffentlich gelesen. " + diagnosis(session, trail);
        LOG.log(System.Logger.Level.WARNING, "{0}: {1}", isin, note);
        SecurityFundamentals open = collectFundamentals(isin, null, new ArrayList<>());
        if (open.availability() == DataAvailability.AVAILABLE) return withNote(open, note);
        // Neither way worked: report the public outcome, which is what a retry without login would show.
        return open.error() == null ? withNote(open, note) : withNote(open, open.error() + " · " + note);
    }

    private static SecurityFundamentals withNote(SecurityFundamentals snapshot, String note) {
        return new SecurityFundamentals(snapshot.isin(), snapshot.wkn(), snapshot.name(), snapshot.collectedAt(), snapshot.source(),
                snapshot.sourceUrl(), snapshot.availability(), snapshot.authenticated(), snapshot.profile(), snapshot.figures(),
                snapshot.dividends(), snapshot.forecast(), snapshot.sections(), note);
    }

    /**
     * What a failed read with the session looked like, safe to show and log: where each request
     * landed (host and path, never the query) and the session's cookie counts per domain.
     */
    static String diagnosis(CustomerWebSession session, List<String> trail) {
        StringBuilder text = new StringBuilder("Diagnose: ");
        text.append(trail.isEmpty() ? "keine Seite geladen" : String.join("; ", trail));
        if (session != null) {
            text.append(". Sitzung: ").append(session.summary())
                    .append(session.covers("www.comdirect.de") ? ", gilt für www.comdirect.de" : ", gilt NICHT für www.comdirect.de")
                    .append(session.covers("kunde.comdirect.de") ? ", gilt für kunde.comdirect.de" : ", gilt NICHT für kunde.comdirect.de")
                    .append(session.userAgent().isEmpty() ? ", Browserkennung unbekannt" : "");
        }
        return text.append('.').toString();
    }

    /** One navigation for the trail: "requested → landed (login)" without any query. */
    private static Document open(BrowserBridge browser, String url, List<String> trail, boolean[] loginWall) {
        browser.navigate(url);
        String landed = browser.currentUrl();
        Document document = Jsoup.parse(browser.content(), landed);
        boolean wall = InformerHtml.loginWall(landed, document);
        String from = InformerHtml.place(url);
        String to = InformerHtml.place(landed);
        trail.add((from.equals(to) ? from : from + " → " + to) + (wall ? " (Anmeldeseite)" : ""));
        loginWall[0] = wall;
        return document;
    }

    private SecurityFundamentals collectFundamentals(String isin, CustomerWebSession session, List<String> trail) {
        String overviewUrl = BASE + "/inf/aktien/" + isin;
        boolean[] wall = new boolean[1];
        // Stamped with the start: a login that happens while this runs must still count as later than the snapshot.
        Instant started = Instant.now();
        try (BrowserBridge browser = browsers.apply(session)) {
            Document overview = open(browser, overviewUrl, trail, wall);
            if (wall[0]) {
                return failed(isin, overviewUrl, session != null, "Die Seite verlangt eine Anmeldung.");
            }
            Overview summary = overview(overview);
            // Without the master data table the page is not a security's page, whatever its heading says.
            if (summary.master.isEmpty()) {
                return new SecurityFundamentals(isin, "", "", started, SOURCE, overviewUrl, DataAvailability.UNAVAILABLE,
                        session != null, CompanyProfile.empty(), List.of(), List.of(), DataAvailability.UNAVAILABLE, List.of(),
                        "Der Informer kennt dieses Wertpapier nicht.");
            }
            String key = summary.notationId.isEmpty() ? "ISIN=" + isin : "ID_NOTATION=" + summary.notationId;
            List<FundamentalFigure> figures = new ArrayList<>(summary.figures);
            List<InfoSection> sections = new ArrayList<>();
            // Five fiscal years from the company's reports.
            Document balance = open(browser, BASE + "/inf/aktien/detail/analyse/jahresbilanz.html?" + key, trail, wall);
            if (!wall[0]) figures.addAll(yearFigures(balance, FundamentalFigure.Kind.HISTORICAL));
            // Dividend history.
            Document dividendPage = open(browser, BASE + "/inf/aktien/detail/dividenden.html?" + key, trail, wall);
            List<DividendRecord> dividends = wall[0] ? List.of() : dividends(dividendPage);
            // Forecast: customer-only; read with the session, otherwise say so.
            DataAvailability forecast = DataAvailability.LOGIN_REQUIRED;
            if (session != null) {
                Document prognosis = open(browser, BASE + "/inf/aktien/detail/analyse/bilanzprognose.html?" + key, trail, wall);
                if (!wall[0]) {
                    List<FundamentalFigure> estimates = yearFigures(prognosis, FundamentalFigure.Kind.ESTIMATE);
                    figures.addAll(estimates);
                    for (InfoSection section : InformerHtml.sections(prognosis)) {
                        if (looksLikeYearTable(section)) sections.add(new InfoSection("Bilanzprognose · " + section.title(),
                                section.columns(), section.rows()));
                    }
                    forecast = estimates.isEmpty() && sections.isEmpty() ? DataAvailability.UNAVAILABLE : DataAvailability.AVAILABLE;
                    log(isin, List.of(InformerAnalysis.describe(InformerPage.of(browser.currentUrl(), browser.content(), List.of()),
                            estimates.size() + " Schätzungen erkannt")));
                }
            }
            return new SecurityFundamentals(isin, summary.master.getOrDefault("WKN", ""), summary.name, started, SOURCE, overviewUrl,
                    DataAvailability.AVAILABLE, session != null, summary.profile, figures, dividends, forecast, sections, null);
        } catch (RuntimeException failure) {
            return failed(isin, overviewUrl, session != null, message(failure));
        }
    }

    private static SecurityFundamentals failed(String isin, String url, boolean authenticated, String message) {
        return new SecurityFundamentals(isin, "", "", Instant.now(), SOURCE, url, DataAvailability.ERROR, authenticated,
                CompanyProfile.empty(), List.of(), List.of(), DataAvailability.UNAVAILABLE, List.of(), message);
    }

    /** What the overview page yields: name, notation id, master data, profile and the current figures. */
    record Overview(String name, String notationId, Map<String, String> master, CompanyProfile profile, List<FundamentalFigure> figures) { }

    static Overview overview(Document document) {
        Element heading = document.selectFirst("h1");
        String name = heading == null ? "" : InformerHtml.text(heading).replaceAll("\\s+Aktie$", "");
        String notationId = "";
        Element selected = document.selectFirst("select[name=ID_NOTATION] option[selected]");
        if (selected != null) notationId = selected.attr("value").strip();
        if (notationId.isEmpty()) {
            Element tab = document.selectFirst("#overviewTab[data-plugin]");
            if (tab != null) {
                var matcher = java.util.regex.Pattern.compile("'ID_NOTATION':\\['(\\d+)'\\]").matcher(tab.attr("data-plugin"));
                if (matcher.find()) notationId = matcher.group(1);
            }
        }
        Map<String, String> master = InformerHtml.tableUnder(document, "Aktieninformationen").map(InformerHtml::pairs).orElse(new LinkedHashMap<>());
        List<FundamentalFigure> figures = new ArrayList<>();
        // The header table next to the price: KGVe and DIVe are the provider's estimates for the coming year.
        for (Element table : document.select("table.simple-table")) {
            Map<String, String> pairs = InformerHtml.pairs(table);
            if (!pairs.containsKey("KGVe") && !pairs.containsKey("DIVe")) continue;
            pairs.forEach((label, value) -> {
                if (label.equals("KGVe") || label.equals("DIVe")) {
                    figures.add(figure(label, "", value, FundamentalFigure.Kind.ESTIMATE, ""));
                }
            });
            break;
        }
        for (String label : List.of("Marktkapital.", "Streubesitz", "Stücke", "Nennwert")) {
            if (master.containsKey(label)) figures.add(figure(label, "", master.get(label), FundamentalFigure.Kind.CURRENT, ""));
        }
        Map<String, String> attributes = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : master.entrySet()) {
            // Navigation rows and empty placeholders are no facts.
            if (entry.getKey().equals("Branche") || entry.getKey().startsWith("Mehr Informationen") || InformerHtml.placeholder(entry.getValue())) continue;
            attributes.put(entry.getKey(), entry.getValue());
        }
        String description = description(document);
        contact(document).forEach((key, value) -> {
            if (!InformerHtml.placeholder(value) && !value.equals("+")) attributes.putIfAbsent(key, value);
        });
        CompanyProfile profile = new CompanyProfile(name, description, "", master.getOrDefault("Branche", ""), "", attributes);
        return new Overview(name, notationId, master, profile, figures);
    }

    /** The portrait paragraph; the provider credits its research source at its end. */
    private static String description(Document document) {
        for (Element paragraph : document.select("p")) {
            String text = InformerHtml.text(paragraph);
            if (text.contains("Quelle: AfU Research") || (text.length() > 200 && paragraph.closest("[id^=ueber-], .company-profile, #company-profile-ajax-replace") != null)) {
                return text;
            }
        }
        Element portrait = document.selectFirst("h2[id^=ueber-]");
        if (portrait != null) {
            Element cursor = portrait.parent();
            for (int depth = 0; cursor != null && depth < 3; depth++) {
                Element paragraph = cursor.select("p").stream().filter(p -> InformerHtml.text(p).length() > 120).findFirst().orElse(null);
                if (paragraph != null) return InformerHtml.text(paragraph);
                cursor = cursor.parent();
            }
        }
        return "";
    }

    /** Contact facts of the portrait: bold label cell followed by the value cell. */
    private static Map<String, String> contact(Document document) {
        Map<String, String> contact = new LinkedHashMap<>();
        for (Element label : document.select("td > span.text-weight--bold")) {
            String key = InformerHtml.text(label).replaceAll(":$", "");
            if (!List.of("Kontakt", "Telefon", "Fax", "Email", "Internet").contains(key)) continue;
            Element cell = label.parent();
            Element valueCell = cell == null ? null : cell.nextElementSibling();
            if (valueCell != null && !contact.containsKey(key)) {
                String value = valueCell.wholeText().replace(' ', ' ').replaceAll("[ \\t]+", " ").replaceAll("\\s*\\n\\s*", ", ").strip();
                contact.put(key, value.replaceAll("^,|,$", "").strip());
            }
        }
        return contact;
    }

    /**
     * Tables whose header columns are fiscal years: every labelled row becomes one figure per
     * year. The accounting row names the currency; percentage rows are known by their label.
     */
    static List<FundamentalFigure> yearFigures(Document document, FundamentalFigure.Kind defaultKind) {
        List<FundamentalFigure> figures = new ArrayList<>();
        for (Element table : document.select("table")) {
            InfoSection section = InformerHtml.section(table);
            if (!looksLikeYearTable(section)) continue;
            List<String> periods = section.columns().stream().filter(InformerSecurityInfo::period).toList();
            int offset = section.columns().size() - periods.size();
            String currency = "";
            for (List<String> row : section.rows()) {
                if (row.isEmpty() || row.size() <= offset) continue;
                String label = row.get(0);
                if (label.startsWith("Bilanzierung")) {
                    for (int i = offset; i < row.size(); i++) {
                        var matcher = java.util.regex.Pattern.compile("in\\s+([A-Z]{3})").matcher(row.get(i));
                        if (matcher.find()) {
                            currency = matcher.group(1);
                            break;
                        }
                    }
                    continue;
                }
                for (int i = 0; i < periods.size() && offset + i < row.size(); i++) {
                    String period = periods.get(i);
                    FundamentalFigure.Kind kind = period.endsWith("e") ? FundamentalFigure.Kind.ESTIMATE : defaultKind;
                    figures.add(figure(label, period, row.get(offset + i), kind, unitFor(label, currency)));
                }
            }
        }
        return figures;
    }

    private static boolean looksLikeYearTable(InfoSection section) {
        long years = section.columns().stream().filter(InformerSecurityInfo::period).count();
        return years >= 2 && !section.rows().isEmpty();
    }

    private static boolean period(String column) {
        return column.matches("(19|20)\\d{2}e?");
    }

    /** Percent rows are shown without a sign on the provider's balance page; counts have no unit. */
    private static String unitFor(String label, String currency) {
        String lower = label.toLowerCase(Locale.ROOT);
        if (lower.contains("rendite") || lower.contains("quote") || lower.contains("marge") || lower.contains("%")) return "%";
        if (lower.contains("anzahl") || lower.contains("mitarbeiter")) return "";
        return currency;
    }

    /** Build a figure from a cell such as "36,8 Mrd." plus the table's currency. */
    static FundamentalFigure figure(String label, String period, String raw, FundamentalFigure.Kind kind, String currency) {
        String text = raw == null ? "" : raw.replace(' ', ' ').strip();
        Optional<InformerHtml.Figure> parsed = InformerHtml.figure(text);
        if (parsed.isEmpty()) return new FundamentalFigure(label, period, null, currency, kind, text);
        String unit = parsed.get().unit();
        if (unit.isEmpty()) unit = currency;
        else if (!unit.contains("%") && !unit.matches(".*[A-Z]{3}.*") && !currency.isEmpty()) unit = unit + " " + currency;
        return new FundamentalFigure(label, period, parsed.get().value(), unit, kind, text);
    }

    /** The dividend history table: payout year, yield, amount and currency per row. */
    static List<DividendRecord> dividends(Document document) {
        List<DividendRecord> dividends = new ArrayList<>();
        Element table = document.selectFirst("table#historic");
        if (table == null) {
            table = document.select("table").stream()
                    .filter(candidate -> InformerHtml.section(candidate).columns().stream().anyMatch(column -> column.contains("Dividende")))
                    .findFirst().orElse(null);
        }
        if (table == null) return dividends;
        InfoSection section = InformerHtml.section(table);
        int yearColumn = indexOf(section.columns(), "jahr");
        int yieldColumn = indexOf(section.columns(), "rendite");
        int amountColumn = indexOf(section.columns(), "dividende");
        int currencyColumn = indexOf(section.columns(), "währung");
        int dateColumn = indexOf(section.columns(), "datum");
        for (List<String> row : section.rows()) {
            String period = yearColumn >= 0 && yearColumn < row.size() ? row.get(yearColumn) : row.isEmpty() ? "" : row.get(0);
            BigDecimal amount = amountColumn >= 0 && amountColumn < row.size() ? InformerHtml.figure(row.get(amountColumn)).map(InformerHtml.Figure::value).orElse(null) : null;
            BigDecimal yield = yieldColumn >= 0 && yieldColumn < row.size() ? InformerHtml.figure(row.get(yieldColumn)).map(InformerHtml.Figure::value).orElse(null) : null;
            String currency = currencyColumn >= 0 && currencyColumn < row.size() ? row.get(currencyColumn) : "";
            LocalDate date = dateColumn >= 0 && dateColumn < row.size() ? date(row.get(dateColumn)) : null;
            if (period.isEmpty() && amount == null) continue;
            dividends.add(new DividendRecord(period, date, amount, currency, yield, ""));
        }
        return dividends;
    }

    private static int indexOf(List<String> columns, String contains) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).toLowerCase(Locale.ROOT).contains(contains)) return i;
        }
        return -1;
    }

    static LocalDate date(String text) {
        if (text == null) return null;
        String cleaned = text.strip();
        try {
            return LocalDate.parse(cleaned, LONG_DATE);
        } catch (DateTimeParseException longFailed) {
            try {
                return LocalDate.parse(cleaned, SHORT_DATE);
            } catch (DateTimeParseException shortFailed) {
                return null;
            }
        }
    }

    // ── Analysts ───────────────────────────────────────────────

    @Override public AnalystOpinions collectAnalysts(String isin) {
        CustomerWebSession session = sessions.get().filter(candidate -> !candidate.isEmpty()).orElse(null);
        String url = BASE + InformerAnalysis.KNOWN + "?ISIN=" + isin;
        if (session == null) {
            return new AnalystOpinions(isin, "", Instant.now(), SOURCE, url, DataAvailability.LOGIN_REQUIRED, false, null,
                    List.of(), List.of(), null);
        }
        // Stamped with the start: a login that happens while this runs must still count as later than the snapshot.
        Instant started = Instant.now();
        InformerAnalysis analysis = null;
        try (BrowserBridge browser = browsers.apply(session)) {
            analysis = new InformerAnalysis(browser, isin);
            analysis.walk();
            log(isin, analysis.report());
            if (!analysis.accepted()) {
                String note = "Der Informer hat die Kundensitzung nicht angenommen. " + diagnosis(session, analysis.trail());
                LOG.log(System.Logger.Level.WARNING, "{0}: {1}", isin, note);
                return new AnalystOpinions(isin, analysis.name(), started, SOURCE, url, DataAvailability.LOGIN_REQUIRED, true, null,
                        List.of(), List.of(), note);
            }
            String note = null;
            if (analysis.ratings().isEmpty() && analysis.consensus() == null) {
                note = analysis.sections().isEmpty() ? "comdirect zeigt zu dieser Aktie keine Analystenbewertungen."
                        : "Die Seite wurde gelesen, aber keine Bewertung darin erkannt; die Texte und Tabellen stehen wörtlich darunter.";
                LOG.log(System.Logger.Level.WARNING, "{0}: {1} {2}", isin, note, diagnosis(session, analysis.trail()));
            }
            return new AnalystOpinions(isin, analysis.name(), started, SOURCE, analysis.url(),
                    analysis.sections().isEmpty() ? DataAvailability.UNAVAILABLE : DataAvailability.AVAILABLE, true,
                    analysis.consensus(), analysis.ratings(), analysis.sections(), note);
        } catch (RuntimeException failure) {
            List<String> trail = analysis == null ? List.of() : analysis.trail();
            if (analysis != null) log(isin, analysis.report());
            String note = message(failure) + " · " + diagnosis(session, trail);
            LOG.log(System.Logger.Level.WARNING, "{0}: {1}", isin, note);
            return new AnalystOpinions(isin, "", started, SOURCE, url, DataAvailability.ERROR, true, null, List.of(), List.of(), note);
        }
    }

    /** What the customer pages looked like, a line each, so that the next version can read them better. */
    private static void log(String isin, List<String> report) {
        for (String line : report) LOG.log(System.Logger.Level.INFO, "comdirect-Kundenseiten {0}: {1}", isin, line);
    }

    private static String message(RuntimeException failure) {
        return failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage().strip();
    }
}
