package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.adapter.comdirect.CustomerWebSession;
import com.aresstack.aitrader.domain.AnalystConsensus;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.InfoSection;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** The readers against HTML fixtures shaped like the provider's pages; no network, no browser. */
class InformerSecurityInfoTest {
    private static final CustomerWebSession SESSION = new CustomerWebSession(
            List.of(new CustomerWebSession.Cookie("sid", "secret", ".comdirect.de", "/", -1, true, true)), 0);

    private static FixtureBrowser publicBrowser() {
        return new FixtureBrowser(url -> {
            if (url.contains("/inf/aktien/DE0000000001")) return "overview.html";
            if (url.contains("jahresbilanz.html")) return "jahresbilanz.html";
            if (url.contains("dividenden.html")) return "dividenden.html";
            if (url.contains("bilanzprognose.html") || url.contains("analystenbewertung.html")) return "login:" + url;
            return null;
        }, Map.of());
    }

    private static FixtureBrowser customerBrowser() {
        return new FixtureBrowser(url -> {
            if (url.contains("/inf/aktien/DE0000000001")) return "overview.html";
            if (url.contains("jahresbilanz.html")) return "jahresbilanz.html";
            if (url.contains("dividenden.html")) return "dividenden.html";
            if (url.contains("bilanzprognose.html")) return "kunde-prognose.html";
            if (url.contains("analystenbewertung.html")) return "analysten.html";
            return null;
        }, Map.of());
    }

    @Test void readsProfileMasterDataBalanceAndDividendsFromThePublicPages() {
        FixtureBrowser browser = publicBrowser();
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> browser, Optional::empty);
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, snapshot.availability(), snapshot.error());
        assertEquals("Beispiel SE", snapshot.name());
        assertEquals("000001", snapshot.wkn());
        assertFalse(snapshot.authenticated());
        assertEquals("Standardsoftware", snapshot.profile().branch(), "the full text of a truncated cell comes from its title");
        assertEquals("Stammaktie", snapshot.profile().attributes().get("Wertpapiertyp"));
        assertEquals("Beispiel SE, Musterstraße 1, 12345 Musterstadt", snapshot.profile().attributes().get("Kontakt"));
        assertFalse(snapshot.profile().attributes().containsKey("Fax"), "a bare plus sign is no fax number");
        assertFalse(snapshot.profile().attributes().containsKey("Mehr Informationen"), "navigation rows are no facts");
        assertTrue(snapshot.profile().description().startsWith("Die Beispiel SE entwickelt"));
        assertTrue(snapshot.profile().description().contains("Quelle: AfU Research"), "the provider's own credit stays");
        FundamentalFigure kgv = snapshot.figure("KGVe", "").orElseThrow();
        assertEquals(new BigDecimal("25.198"), kgv.value());
        assertEquals(FundamentalFigure.Kind.ESTIMATE, kgv.kind());
        FundamentalFigure cap = snapshot.figure("Marktkapital.", "").orElseThrow();
        assertEquals(new BigDecimal("211.53"), cap.value());
        assertEquals("Mrd. EUR", cap.unit());
        assertEquals(0, new BigDecimal("211530000000").compareTo(cap.baseValue()), "scale words are multiplied out for analytics");
        assertEquals(List.of("", "2025", "2024", "2023"), snapshot.periods());
        FundamentalFigure revenue = snapshot.figure("Umsatz", "2025").orElseThrow();
        assertEquals(new BigDecimal("36.8"), revenue.value());
        assertEquals("Mrd. EUR", revenue.unit(), "the accounting row names the currency");
        assertEquals(FundamentalFigure.Kind.HISTORICAL, revenue.kind());
        assertEquals(new BigDecimal("-323.0"), snapshot.figure("Zinsergebnis", "2025").orElseThrow().value());
        assertEquals("Mio. EUR", snapshot.figure("Zinsergebnis", "2025").orElseThrow().unit());
        assertEquals("EUR", snapshot.figure("Ergebnisse je Aktie netto", "2025").orElseThrow().unit(), "row labels are trimmed");
        assertNull(snapshot.figure("Sonderdividende", "2025").orElseThrow().value(), "a placeholder stays empty");
        assertEquals("--", snapshot.figure("Sonderdividende", "2025").orElseThrow().rawText());
        assertEquals(new BigDecimal("110650"), snapshot.figure("Mitarbeiter (Anzahl)", "2025").orElseThrow().value());
        assertEquals("", snapshot.figure("Mitarbeiter (Anzahl)", "2025").orElseThrow().unit());
        assertEquals("%", snapshot.figure("Eigenkapitalquote", "2025").orElseThrow().unit());
        assertTrue(snapshot.figure("Bilanzierung (zum 31.12.)", "2025").isEmpty(), "the accounting row is no figure");
        assertEquals(3, snapshot.dividends().size());
        assertEquals("2024", snapshot.dividends().get(2).period());
        assertEquals(new BigDecimal("2.20"), snapshot.dividends().get(2).amount());
        assertEquals(new BigDecimal("1.58"), snapshot.dividends().get(2).yield());
        assertEquals("EUR", snapshot.dividends().get(2).currency());
        assertNull(snapshot.dividends().get(0).yield());
        assertEquals(DataAvailability.LOGIN_REQUIRED, snapshot.forecast(), "no session: the forecast is not even requested");
        assertTrue(browser.visited.stream().noneMatch(url -> url.contains("bilanzprognose")), "customer pages are left alone without a session");
        assertTrue(browser.visited.get(1).contains("ID_NOTATION=163500"), "sub pages use the notation of the overview: " + browser.visited.get(1));
    }

    @Test void readsForecastAndAnalystsWithTheCustomerSession() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> customerBrowser(), () -> Optional.of(SESSION));
        assertTrue(reader.authenticated());
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000001");
        assertTrue(snapshot.authenticated());
        assertEquals(DataAvailability.AVAILABLE, snapshot.forecast());

        FundamentalFigure next = snapshot.figure("Umsatz", "2027e").orElseThrow();
        assertEquals(new BigDecimal("40.10"), next.value());
        assertEquals("Mrd. EUR", next.unit(), "the note below the tables names the currency");
        assertEquals(FundamentalFigure.Kind.ESTIMATE, next.kind());
        assertEquals("Comdirect Informer, Bilanzprognose (FactSet)", next.origin());
        assertEquals("", snapshot.figure("KGV", "2027e").orElseThrow().unit(), "a ratio has no currency");
        assertEquals("%", snapshot.figure("Dividendenrendite", "2027e").orElseThrow().unit());
        assertEquals(new BigDecimal("36.8"), snapshot.figure("Umsatz", "2025").orElseThrow().value(), "what the company reported stands for itself");
        assertEquals(1, snapshot.figures().stream().filter(figure -> figure.label().equals("Umsatz") && figure.period().equals("2025")).count());
        assertTrue(snapshot.figures().stream().noneMatch(figure -> figure.label().contains("*")), "a mark for a footnote is no name");

        InfoSection revisions = snapshot.sections().stream().filter(section -> section.title().equals(SecurityFundamentals.REVISIONS)).findFirst().orElseThrow();
        assertEquals(List.of("Kennzahl", "Aktuell", "vor 1 Monat", "vor 3 Monaten", "vor 1 Jahr"), revisions.columns());
        assertEquals(List.of("Gewinn je Aktie", "6,60", "6,58", "6,40", "6,01"), revisions.rows().get(0));
        assertEquals(3, revisions.rows().size());
        assertEquals(List.of(List.of("Streubesitz", "75,16 %"), List.of("Gründer Familie", "5,11 %")), rows(snapshot, SecurityFundamentals.OWNERS), "the whole name, not the cut one");
        assertEquals(List.of(List.of("Dr. Erika Muster", "Vorstandsvorsitzende"), List.of("Hans Beispiel", "")), rows(snapshot, SecurityFundamentals.MANAGEMENT));
        assertEquals(List.of(List.of("Petra Probe", "Aufsichtsratsvorsitzende")), rows(snapshot, SecurityFundamentals.SUPERVISORS));
        assertEquals(List.of(List.of("Tochter Beispiel GmbH", "89,87 %")), rows(snapshot, SecurityFundamentals.HOLDINGS), "the head among the rows is no holding");
        assertFalse(reader.mayHoldMore(snapshot));
        AnalystOpinions opinions = reader.collectAnalysts("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, opinions.availability(), opinions.error());
        assertTrue(opinions.authenticated());
        assertEquals("Beispiel SE", opinions.name());
        AnalystConsensus provider = opinions.provider().orElseThrow();
        assertFalse(provider.derived());
        assertEquals(12, provider.buy());
        assertEquals(6, provider.hold());
        assertEquals(1, provider.sell());
        assertEquals(19, provider.analystCount());
        assertEquals(new BigDecimal("255.50"), provider.averageTarget());
        assertEquals(new BigDecimal("300.00"), provider.highTarget());
        assertEquals(new BigDecimal("190.00"), provider.lowTarget());
        assertEquals("EUR", provider.currency());
        assertEquals(3, opinions.ratings().size());
        AnalystRating first = opinions.ratings().get(0);
        assertEquals("Bank A", first.house());
        assertEquals(LocalDate.of(2026, 12, 18), first.date());
        assertEquals(AnalystRating.Recommendation.BUY, first.recommendation());
        assertEquals("Kaufen", first.rawRecommendation());
        assertEquals(AnalystRating.Recommendation.HOLD, first.previous());
        assertEquals(new BigDecimal("280.00"), first.targetPrice());
        assertEquals("EUR", first.currency());
        assertEquals(AnalystRating.Recommendation.BUY, opinions.ratings().get(1).recommendation(), "Overweight counts as buy");
        assertNull(opinions.ratings().get(2).targetPrice());
        AnalystConsensus derived = opinions.derived().orElseThrow();
        assertTrue(derived.derived());
        assertEquals(2, derived.buy());
        assertEquals(1, derived.hold());
        assertEquals(new BigDecimal("270.00"), derived.averageTarget());
        assertEquals(2, opinions.sections().size(), "every table of the page stays available verbatim");
    }

    private static List<List<String>> rows(SecurityFundamentals snapshot, String title) {
        return snapshot.sections().stream().filter(section -> section.title().equals(title)).findFirst().orElseThrow().rows();
    }

    @Test void anIndexHasNoFiguresAndThatIsSaid() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> new FixtureBrowser(url -> "customer:kunde-index.html", Map.of()), Optional::empty);
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000009");
        assertEquals(DataAvailability.UNAVAILABLE, snapshot.availability());
        assertEquals("Ein Index hat keine Geschäftszahlen.", snapshot.error());
    }

    @Test void snapshotsOfEarlierVersionsAreReadOnceMore() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> customerBrowser(), () -> Optional.of(SESSION));
        AnalystOpinions unlinked = reader.collectAnalysts("DE0000000001");
        assertTrue(reader.mayHoldMore(unlinked), "ratings without the way to their reports");
        AnalystOpinions linked = new InformerSecurityInfo(session -> new FixtureBrowser(url -> "customer:kunde-analysten-liste.html", Map.of()), () -> Optional.of(SESSION))
                .collectAnalysts("DE0000000001");
        assertFalse(reader.mayHoldMore(linked));
    }

    @Test void expiredSessionIsReportedNotInvented() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> publicBrowser(), () -> Optional.of(SESSION));
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, snapshot.availability());
        assertEquals(DataAvailability.LOGIN_REQUIRED, snapshot.forecast(), "the forecast page redirected to the login");
        AnalystOpinions opinions = reader.collectAnalysts("DE0000000001");
        assertEquals(DataAvailability.LOGIN_REQUIRED, opinions.availability());
        assertNotNull(opinions.error());
        assertTrue(opinions.ratings().isEmpty());
    }

    @Test void customerHostIsNotALoginPage() {
        // Live 2026-12-22: with the session the public address answered from kunde.comdirect.de and was taken for a login.
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> new FixtureBrowser(url -> {
            if (url.contains("/inf/aktien/DE0000000001")) return "customer:overview.html";
            if (url.contains("jahresbilanz.html")) return "customer:jahresbilanz.html";
            if (url.contains("dividenden.html")) return "customer:dividenden.html";
            if (url.contains("bilanzprognose.html")) return "customer:jahresbilanz.html";
            if (url.contains("analystenbewertung.html")) return "customer:analysten.html";
            return null;
        }, Map.of()), () -> Optional.of(SESSION));
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, snapshot.availability(), snapshot.error());
        assertTrue(snapshot.authenticated());
        assertEquals("Beispiel SE", snapshot.name());
        assertEquals(DataAvailability.AVAILABLE, snapshot.forecast());
        assertNull(snapshot.error());
        AnalystOpinions opinions = reader.collectAnalysts("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, opinions.availability(), opinions.error());
        assertEquals(3, opinions.ratings().size());

        assertFalse(InformerHtml.loginRedirect("https://kunde.comdirect.de/inf/aktien/detail/uebersicht.html?ID_NOTATION=1"));
        assertFalse(InformerHtml.loginRedirect("https://www.comdirect.de/inf/aktien/DE0000000001"));
        assertTrue(InformerHtml.loginRedirect("https://kunde.comdirect.de/lp/wt/login?execution=e1s1"));
        assertTrue(InformerHtml.loginRedirect("https://www.comdirect.de/lp/wt/login"));
    }

    @Test void companyDataIsReadPubliclyWhenTheSessionIsNotAccepted() {
        // The session leads to the login for every page; without it the public pages answer.
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> session == null ? publicBrowser()
                : new FixtureBrowser(url -> "login:" + url, Map.of()), () -> Optional.of(SESSION));
        SecurityFundamentals snapshot = reader.collectFundamentals("DE0000000001");
        assertEquals(DataAvailability.AVAILABLE, snapshot.availability(), "profile, balance and dividends need no login");
        assertEquals("Beispiel SE", snapshot.name());
        assertFalse(snapshot.authenticated(), "it says that it was read publicly");
        assertFalse(snapshot.dividends().isEmpty());
        assertEquals(DataAvailability.LOGIN_REQUIRED, snapshot.forecast());
        assertNotNull(snapshot.error());
        assertTrue(snapshot.error().contains("Diagnose"), snapshot.error());
        assertTrue(snapshot.error().contains("kunde.comdirect.de/lp/wt/login (Anmeldeseite)"), snapshot.error());
        assertTrue(snapshot.error().contains("Cookies"), snapshot.error());

        AnalystOpinions opinions = reader.collectAnalysts("DE0000000001");
        assertEquals(DataAvailability.LOGIN_REQUIRED, opinions.availability());
        assertTrue(opinions.error().contains("Diagnose"), opinions.error());
        for (String text : List.of(snapshot.error(), opinions.error())) {
            for (CustomerWebSession.Cookie cookie : SESSION.cookies()) {
                assertFalse(text.contains(cookie.value()), "no cookie value in a diagnosis");
                assertFalse(text.contains(cookie.name()), "no cookie name in a diagnosis");
            }
            assertFalse(text.contains("?"), "no query string in a diagnosis: " + text);
        }
    }

    @Test void unknownSecurityAndFailuresAreHonest() {
        InformerSecurityInfo reader = new InformerSecurityInfo(session -> new FixtureBrowser(url -> null, Map.of()), Optional::empty);
        SecurityFundamentals unknown = reader.collectFundamentals("XX0000000000");
        assertEquals(DataAvailability.UNAVAILABLE, unknown.availability());
        assertTrue(unknown.figures().isEmpty());
        InformerSecurityInfo broken = new InformerSecurityInfo(session -> {
            throw new IllegalStateException("Browser nicht gestartet");
        }, Optional::empty);
        SecurityFundamentals failed = broken.collectFundamentals("DE0000000001");
        assertEquals(DataAvailability.ERROR, failed.availability());
        assertEquals("Browser nicht gestartet", failed.error());
        assertEquals(DataAvailability.LOGIN_REQUIRED, broken.collectAnalysts("DE0000000001").availability(), "no session, no attempt");
    }

    @Test void parsesGermanFiguresAndPlaceholders() {
        assertEquals(new BigDecimal("1234.56"), InformerHtml.figure("1.234,56 EUR").orElseThrow().value());
        assertEquals(new BigDecimal("1234.56"), InformerHtml.figure("1234,56 EUR").orElseThrow().value(), "ungrouped digits are one number");
        assertEquals("EUR", InformerHtml.figure("1234,56 EUR").orElseThrow().unit());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110650").orElseThrow().value());
        assertEquals("", InformerHtml.figure("110650").orElseThrow().unit());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110.650").orElseThrow().value());
        assertEquals("EUR", InformerHtml.figure("1.234,56 EUR").orElseThrow().unit());
        assertEquals(new BigDecimal("-10.62"), InformerHtml.figure("-10,62 %").orElseThrow().value());
        assertEquals("%", InformerHtml.figure("-10,62 %").orElseThrow().unit());
        assertEquals(new BigDecimal("2.23"), InformerHtml.figure("+2,23 %").orElseThrow().value());
        assertEquals("Mrd.", InformerHtml.figure("36,8 Mrd.").orElseThrow().unit());
        assertTrue(InformerHtml.figure("--").isEmpty());
        assertTrue(InformerHtml.figure("").isEmpty());
        assertTrue(InformerHtml.figure("nach IFRS in EUR").isEmpty());
        assertEquals(LocalDate.of(2026, 12, 18), InformerSecurityInfo.date("18.12.26"));
        assertEquals(LocalDate.of(2026, 12, 18), InformerSecurityInfo.date("18.12.2026"));
        assertNull(InformerSecurityInfo.date("endlos"));
    }
}
