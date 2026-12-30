package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.context.ArticleReader;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.sources.SourceNeed;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic answers in the layout the providers document; companies, articles and numbers are invented. */
class ContextSourcesTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final Map<String, ContextHttp.Response> pages = new LinkedHashMap<>();
    private final List<ContextHttp.Request> sent = new ArrayList<>();
    private final ContextHttp.Transport transport = request -> {
        sent.add(request);
        for (Map.Entry<String, ContextHttp.Response> page : pages.entrySet()) {
            if (request.address().toString().startsWith(page.getKey())) return page.getValue();
        }
        return new ContextHttp.Response(404, "");
    };

    private void page(String prefix, String body) {
        pages.put(prefix, new ContextHttp.Response(200, body));
    }

    private static final String MARKETAUX = """
            {"meta":{"found":2,"returned":2,"limit":3,"page":1},"data":[
             {"uuid":"a","title":"Demo Corp cuts outlook","description":"Longer description","snippet":"Demo Corp lowered its forecast for the year",
              "url":"https://news.example.com/a","language":"en","published_at":"2026-12-29T09:30:00.000000Z","source":"news.example.com",
              "entities":[{"symbol":"DEMO","name":"Demo Corp","type":"equity","sentiment_score":-0.61,"match_score":20.1},
                          {"symbol":"DEMO.DE","name":"Demo Corp","type":"equity","sentiment_score":-0.50}]},
             {"uuid":"b","title":"","url":"https://news.example.com/b"}]}
            """;

    @Test void marketauxGivesExcerptToneAndCountsTheDay(@TempDir Path folder) {
        page(MarketauxNews.ADDRESS, MARKETAUX);
        DailyBudget budget = new DailyBudget(folder.resolve("marketaux.properties"), 2, CLOCK);
        MarketauxNews news = new MarketauxNews(transport, () -> Optional.of("secret"), budget);

        List<ExternalNewsItem> items = news.companyNews("demo", NOW);

        assertEquals(1, items.size());
        ExternalNewsItem item = items.get(0);
        assertEquals("Demo Corp cuts outlook", item.title());
        assertEquals(Instant.parse("2026-12-29T09:30:00Z"), item.publishedAt());
        assertTrue(item.summary().startsWith("Demo Corp lowered its forecast"), item.summary());
        assertTrue(item.summary().contains("DEMO -0.61"), item.summary());
        assertEquals(List.of("DEMO"), item.links().stream().map(link -> link.key()).toList());
        assertTrue(sent.get(0).address().toString().contains("symbols=DEMO&filter_entities=true"));
        assertEquals(1, budget.left());

        // The same listing within its interval costs nothing; a new session reads the count from the file.
        news.companyNews("DEMO", NOW.plus(Duration.ofHours(1)));
        assertEquals(1, sent.size());
        assertEquals(1, new DailyBudget(folder.resolve("marketaux.properties"), 2, CLOCK).left());
    }

    @Test void marketauxWithoutKeyIsSwitchedOffAndAsksNothing() {
        MarketauxNews news = new MarketauxNews(transport, Optional::empty, new DailyBudget(null, 25, CLOCK));
        ExternalNewsPort.SwitchedOff off = assertThrows(ExternalNewsPort.SwitchedOff.class, () -> news.marketNews(NOW));
        assertTrue(off.getMessage().contains("Marketaux"));
        assertTrue(sent.isEmpty());
    }

    @Test void marketauxStopsWhenTheDayIsSpentAndNeverNamesTheKey() {
        pages.put(MarketauxNews.ADDRESS, new ContextHttp.Response(402, "{\"error\":{\"code\":\"usage_limit_reached\"}}"));
        DailyBudget budget = new DailyBudget(null, 25, CLOCK);
        MarketauxNews news = new MarketauxNews(transport, () -> Optional.of("secret"), budget);
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> news.marketNews(NOW));
        assertFalse(refused.getMessage().contains("secret"));
        assertEquals(0, budget.left());
        assertThrows(IllegalStateException.class, () -> news.companyNews("DEMO", NOW));
        assertEquals(1, sent.size());
    }

    @Test void gdeltSearchesByCompanyNameAndLeavesTheLinkUnconfirmed() {
        page(GdeltNews.ADDRESS, """
                {"articles":[{"url":"https://paper.example.org/x","url_mobile":"","title":"Demo  shares slide after warning",
                 "seendate":"20261229T081500Z","socialimage":"","domain":"paper.example.org","language":"English","sourcecountry":"United States"}]}
                """);
        GdeltNews news = new GdeltNews(transport, symbol -> Optional.of("DEMO HOLDINGS CORP /DE/"));

        List<ExternalNewsItem> items = news.companyNews("DEMO", NOW);

        assertEquals(1, items.size());
        assertEquals("Demo shares slide after warning", items.get(0).title());
        assertEquals("paper.example.org", items.get(0).publisher());
        assertEquals("en", items.get(0).language());
        assertEquals(Instant.parse("2026-12-29T08:15:00Z"), items.get(0).publishedAt());
        assertFalse(items.get(0).links().get(0).certain());
        assertTrue(sent.get(0).address().getQuery().contains("\"DEMO\" (shares OR stock") || sent.get(0).address().getRawQuery().contains("%22DEMO%22+%28shares+OR+stock"), sent.get(0).address().getQuery());
    }

    @Test void gdeltReportsARefusalInWordsAndAnEmptySearchAsEmpty() {
        GdeltNews news = new GdeltNews(transport, symbol -> Optional.empty());
        page(GdeltNews.ADDRESS, "Please limit requests to one every 5 seconds.");
        assertTrue(assertThrows(IllegalStateException.class, () -> news.marketNews(NOW)).getMessage().contains("limit requests"));
        page(GdeltNews.ADDRESS, "{}");
        assertTrue(news.marketNews(NOW).isEmpty());
        assertTrue(assertThrows(IllegalStateException.class, () -> news.companyNews("XX", NOW)).getMessage().contains("Firmenname"));
    }

    @Test void finnhubSendsTheKeyInAHeader() {
        page(FinnhubNews.BASE + "/company-news", """
                [{"category":"company","datetime":1798531200,"headline":"Demo Corp names new chief","id":1,"image":"",
                  "related":"DEMO","source":"Wire","summary":"The board appointed a successor.","url":"https://wire.example.com/1"}]
                """);
        FinnhubNews news = new FinnhubNews(transport, () -> Optional.of("secret"));

        List<ExternalNewsItem> items = news.companyNews("DEMO", NOW);

        assertEquals("Demo Corp names new chief", items.get(0).title());
        assertEquals("The board appointed a successor.", items.get(0).summary());
        assertEquals(Instant.ofEpochSecond(1798531200), items.get(0).publishedAt());
        assertEquals("secret", sent.get(0).headers().get("X-Finnhub-Token"));
        assertFalse(sent.get(0).address().toString().contains("secret"));
        assertTrue(sent.get(0).address().toString().endsWith("symbol=DEMO&from=2026-12-22&to=2026-12-29"));
    }

    @Test void finnhubFactsLoseOnlyThePartThatIsWithheld() {
        page(FinnhubNews.BASE + "/stock/earnings", """
                [{"actual":1.30,"estimate":1.25,"period":"2026-09-30","quarter":3,"surprise":0.05,"surprisePercent":4.0,"symbol":"DEMO","year":2026}]
                """);
        pages.put(FinnhubNews.BASE + "/stock/recommendation", new ContextHttp.Response(403, "{\"error\":\"You don't have access to this resource.\"}"));
        page(FinnhubNews.BASE + "/calendar/earnings", """
                {"earningsCalendar":[{"date":"2027-02-10","epsEstimate":1.4,"hour":"amc","quarter":4,"symbol":"DEMO","year":2026}]}
                """);
        var parts = new FinnhubFacts(transport, () -> Optional.of("secret"), CLOCK).facts("demo");

        assertEquals(List.of("Quartal bis 2026-09-30: Gewinn je Aktie 1.30, geschätzt 1.25, Abweichung +4.0 %"), parts.get(0).lines());
        assertEquals("gehört nicht zum gebuchten Tarif", parts.get(1).failure());
        assertEquals(List.of("2027-02-10 nach Börsenschluss, geschätzter Gewinn je Aktie 1.40"), parts.get(2).lines());
        assertTrue(sent.stream().noneMatch(request -> request.address().toString().contains("secret")));
        assertThrows(IllegalStateException.class, () -> new FinnhubFacts(transport, Optional::empty, CLOCK).facts("DEMO"));
    }

    @Test void treasuryReadsTheCurveAndGoesBackAMonthForMoreDays() {
        page(TreasuryYields.ADDRESS + "202612", feed(entry("2026-12-28", "4.31", "4.02", "4.65")));
        page(TreasuryYields.ADDRESS + "202611", feed(entry("2026-11-27", "4.40", "4.10", "") + entry("2026-11-30", "4.38", "4.08", "4.70")));
        TreasuryYields yields = new TreasuryYields(transport, CLOCK);

        List<RateQuote> rates = yields.recent(2);

        RateQuote tenYears = rates.stream().filter(rate -> rate.id().equals("UST10Y")).findFirst().orElseThrow();
        assertEquals(LocalDate.parse("2026-12-28"), tenYears.day());
        assertEquals(4.02, tenYears.percent());
        assertEquals(List.of(LocalDate.parse("2026-12-28"), LocalDate.parse("2026-11-30")),
                rates.stream().filter(rate -> rate.id().equals("UST1M")).map(RateQuote::day).toList());
        // The Treasury leaves an element out when it has no value for the day.
        assertEquals(2, rates.stream().filter(rate -> rate.id().equals("UST30Y")).count());
        assertEquals(2, sent.size());
    }

    @Test void aMonthThatHasJustBegunHasNoYieldsYet() {
        page(TreasuryYields.ADDRESS + "202612", feed(entry("2026-12-30", "4.31", "4.02", "") + entry("2026-12-31", "4.33", "4.04", "")));

        List<RateQuote> rates = new TreasuryYields(transport, Clock.fixed(Instant.parse("2027-01-02T10:00:00Z"), ZoneOffset.UTC)).recent(2);
        assertEquals(List.of(LocalDate.parse("2026-12-31"), LocalDate.parse("2026-12-30")),
                rates.stream().filter(rate -> rate.id().equals("UST10Y")).map(RateQuote::day).toList());

        // Later in the month a missing page is trouble, not the turn of the month.
        TreasuryYields late = new TreasuryYields(transport, Clock.fixed(Instant.parse("2027-01-12T10:00:00Z"), ZoneOffset.UTC));
        assertEquals("Das US-Finanzministerium antwortet mit Status 404", assertThrows(IllegalStateException.class, () -> late.recent(2)).getMessage());
    }

    private static String feed(String entries) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><feed xmlns=\"http://www.w3.org/2005/Atom\" "
                + "xmlns:d=\"http://schemas.microsoft.com/ado/2007/08/dataservices\" "
                + "xmlns:m=\"http://schemas.microsoft.com/ado/2007/08/dataservices/metadata\">" + entries + "</feed>";
    }

    private static String entry(String day, String oneMonth, String tenYears, String thirtyYears) {
        return "<entry><content type=\"application/xml\"><m:properties><d:NEW_DATE m:type=\"Edm.DateTime\">" + day
                + "T00:00:00</d:NEW_DATE><d:BC_1MONTH m:type=\"Edm.Double\">" + oneMonth + "</d:BC_1MONTH><d:BC_10YEAR m:type=\"Edm.Double\">"
                + tenYears + "</d:BC_10YEAR>" + (thirtyYears.isEmpty() ? "" : "<d:BC_30YEAR m:type=\"Edm.Double\">" + thirtyYears
                + "</d:BC_30YEAR><d:BC_30YEARDISPLAY m:type=\"Edm.Double\">" + thirtyYears + "</d:BC_30YEARDISPLAY>")
                + "</m:properties></content></entry>";
    }

    @Test void newYorkFedGivesTheFundsRateWithItsTargetRange() {
        page(NewYorkFedRates.ADDRESS, """
                {"refRates":[
                 {"effectiveDate":"2026-12-28","type":"SOFR","percentRate":3.62,"volumeInBillions":2500},
                 {"effectiveDate":"2026-12-28","type":"EFFR","percentRate":3.58,"targetRateFrom":3.5,"targetRateTo":3.75},
                 {"effectiveDate":"2026-12-24","type":"EFFR","percentRate":3.58,"targetRateFrom":3.5,"targetRateTo":3.75},
                 {"effectiveDate":"2026-12-28","type":"OBFR","percentRate":3.57}]}
                """);
        NewYorkFedRates source = new NewYorkFedRates(transport, CLOCK);

        List<RateQuote> rates = source.recent(1);

        assertEquals(List.of("EFFR", "SOFR"), rates.stream().map(RateQuote::id).toList());
        assertEquals("Zielband der Fed 3.50 bis 3.75 %", rates.get(0).note());
        assertEquals(3.62, rates.get(1).percent());
        assertTrue(sent.get(0).address().toString().endsWith("startDate=2026-12-20&endDate=2026-12-29"));
        assertFalse(source.notice().isBlank());
    }

    @Test void ecbGivesItsKeyRatesNewestFirst() {
        page(EcbKeyRates.ADDRESS + "D.U2.EUR.4F.KR.DFR.LEV", """
                KEY,FREQ,REF_AREA,CURRENCY,PROVIDER_FM,INSTRUMENT_FM,PROVIDER_FM_ID,DATA_TYPE_FM,TIME_PERIOD,OBS_VALUE,OBS_STATUS
                FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2026-12-27,2.25,A
                FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,2026-12-28,2,A
                FM.D.U2.EUR.4F.KR.DFR.LEV,D,U2,EUR,4F,KR,DFR,LEV,,,
                """);
        page(EcbKeyRates.ADDRESS + "D.U2.EUR.4F.KR.MRR_FR.LEV", """
                KEY,TIME_PERIOD,OBS_VALUE
                FM.D.U2.EUR.4F.KR.MRR_FR.LEV,2026-12-28,2.15
                """);
        EcbKeyRates source = new EcbKeyRates(transport);

        List<RateQuote> rates = source.recent(1);

        assertEquals(List.of(EcbKeyRates.DEPOSIT, "ECBMRR"), rates.stream().map(RateQuote::id).toList());
        assertEquals(2.0, rates.get(0).percent());
        assertEquals(LocalDate.parse("2026-12-28"), rates.get(0).day());
        assertTrue(sent.get(0).address().toString().endsWith("lastNObservations=1&format=csvdata"));
        assertFalse(source.notice().isBlank());
    }

    @Test void ecbSaysSoWhenTheAnswerIsNoTable() {
        page(EcbKeyRates.ADDRESS, "<html>Wartung</html>");
        assertThrows(IllegalStateException.class, () -> new EcbKeyRates(transport).recent(1));
    }

    @Test void robotsDecideByTheLongestRule() {
        var rules = RobotsRules.parse("""
                User-agent: Googlebot
                Disallow: /
                User-agent: *
                Disallow: /premium/
                Disallow: /*?print=
                Allow: /premium/free/
                Disallow: /export$
                """);
        assertTrue(RobotsRules.allowed(rules, "/news/a.html"));
        assertFalse(RobotsRules.allowed(rules, "/premium/a.html"));
        assertTrue(RobotsRules.allowed(rules, "/premium/free/a.html"));
        assertFalse(RobotsRules.allowed(rules, "/news/a.html?print=1"));
        assertFalse(RobotsRules.allowed(rules, "/export"));
        assertTrue(RobotsRules.allowed(rules, "/exports"));
        // A group for this application replaces the general one.
        assertFalse(RobotsRules.allowed(RobotsRules.parse("User-agent: *\nAllow: /\nUser-agent: AiTrader\nDisallow: /"), "/a"));
    }

    @Test void argosOpensAnOpenPageAndLeavesAnExcludedOneAlone() throws Exception {
        page("https://open.example.com/robots.txt", "User-agent: *\nDisallow: /paid/");
        pages.put("http://127.0.0.1:8085/", new ContextHttp.Response(200, "", Map.of()));
        List<String> methods = new ArrayList<>();
        ContextHttp.Transport argos = request -> {
            if (!request.address().toString().startsWith("http://127.0.0.1")) return transport.send(request);
            sent.add(request);
            String body = request.body();
            String method = body.replaceAll(".*\"method\":\"([^\"]+)\".*", "$1");
            methods.add(method);
            return switch (method) {
                case "initialize" -> new ContextHttp.Response(200, "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"protocolVersion\":\"2025-03-26\"}}",
                        Map.of("mcp-session-id", "s-1"));
                case "tools/list" -> new ContextHttp.Response(200,
                        "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":[{\"name\":\"web_search\"},{\"name\":\"web_open\"}]}}\n\n");
                case "tools/call" -> new ContextHttp.Response(200,
                        "{\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"Demo Corp warns\\nThe company said …\"}]}}");
                default -> new ContextHttp.Response(202, "");
            };
        };
        ArgosArticles reader = new ArgosArticles(argos, () -> "http://127.0.0.1:8085/", () -> Optional.of("token"), new RobotsRules(transport),
                host -> new java.net.InetAddress[] {java.net.InetAddress.getByAddress(host,
                        host.startsWith("inside.") ? new byte[] {(byte) 192, (byte) 168, 1, 10} : new byte[] {93, (byte) 184, (byte) 216, 34})});

        ArticleReader.Article article = reader.read("https://open.example.com/news/demo.html");

        assertTrue(article.text().startsWith("Demo Corp warns"));
        assertEquals(List.of("initialize", "notifications/initialized", "tools/list", "tools/call"), methods);
        ContextHttp.Request call = sent.get(sent.size() - 1);
        assertEquals("Bearer token", call.headers().get("Authorization"));
        assertEquals("s-1", call.headers().get("Mcp-Session-Id"));
        assertTrue(call.body().contains("\"name\":\"web_open\"") && call.body().contains("https://open.example.com/news/demo.html"));

        int before = methods.size();
        assertTrue(assertThrows(IllegalStateException.class, () -> reader.read("https://open.example.com/paid/demo.html"))
                .getMessage().contains("robots.txt"));
        assertEquals(before, methods.size());
        assertThrows(IllegalStateException.class, () -> reader.read("http://open.example.com/a"));
        assertThrows(IllegalStateException.class, () -> reader.read("https://127.0.0.1/a"));
        assertThrows(IllegalStateException.class, () -> reader.read("https://localhost/a"));
        // A name that looks public but leads into the home network: nothing is asked there, not even robots.txt.
        int asked = sent.size();
        assertTrue(assertThrows(IllegalStateException.class, () -> reader.read("https://inside.example.com/a"))
                .getMessage().contains("öffentliche"));
        assertEquals(asked, sent.size());
        assertFalse(ArgosArticles.publicAddress(java.net.InetAddress.getByAddress(new byte[] {100, 64, 0, 1})));
        assertFalse(ArgosArticles.publicAddress(java.net.InetAddress.getByName("fd00::1")));
        assertFalse(ArgosArticles.publicAddress(java.net.InetAddress.getByName("::ffff:10.0.0.1")));
        assertTrue(ArgosArticles.publicAddress(java.net.InetAddress.getByName("2606:4700::1111")));
    }

    /** Whether Argos answers can be found out without opening a page in the user's browser. */
    @Test void argosIsCheckedWithoutOpeningAPage() {
        List<String> methods = new java.util.ArrayList<>();
        int[] status = {200};
        ContextHttp.Transport argos = request -> {
            String method = request.body().replaceAll("(?s).*\"method\":\"([^\"]+)\".*", "$1");
            methods.add(method);
            if (status[0] != 200) return new ContextHttp.Response(status[0], "");
            String answer = method.equals("tools/list")
                    ? "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":[{\"name\":\"web_open\",\"description\":\"opens a page\"}]}}"
                    : "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}";
            return new ContextHttp.Response(200, answer);
        };
        ArgosArticles reader = new ArgosArticles(argos, () -> "http://127.0.0.1:8085/", Optional::empty, new RobotsRules(transport));
        assertTrue(reader.reachable());
        assertFalse(methods.contains("tools/call"), methods.toString());
        status[0] = 401;
        SourceTrouble refused = assertThrows(SourceTrouble.class, reader::reachable);
        assertEquals(SourceNeed.Kind.KEY, refused.help());
        assertTrue(refused.asked());
        SourceTrouble missing = assertThrows(SourceTrouble.class,
                () -> new ArgosArticles(argos, () -> "", Optional::empty, new RobotsRules(transport)).reachable());
        assertEquals(SourceNeed.Kind.SETUP, missing.help());
        assertFalse(missing.asked());
    }

    @Test void argosWithoutAddressSaysWhatIsMissing() {
        ArgosArticles reader = new ArgosArticles(transport, () -> "", Optional::empty, new RobotsRules(transport));
        assertTrue(assertThrows(IllegalStateException.class, () -> reader.read("https://open.example.com/a")).getMessage().contains("Argos"));
        assertTrue(sent.isEmpty());
    }
}
