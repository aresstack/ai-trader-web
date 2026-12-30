package com.aresstack.aitrader.adapter.comdirect.news;

import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.sources.Unreached;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Headlines from the public news pages of comdirect: the list of a security, which goes back for years, and the lists of
 * the site's categories. No login and no broker session; the pages are the ones every visitor of the Informer sees, and
 * only title, time and address of an article are taken.
 *
 * <p>comdirect's terms of use allow retrieving and storing the pages for private, non-commercial use as long as other
 * visitors are not impaired (checked 2026-12-28), and its robots.txt leaves the news lists open (checked 2026-12-30). So
 * the pages are read sparingly:
 * <ul>
 *   <li>one request at a time with a pause in between;</li>
 *   <li>the list of a security only when the user looks at that security, one page at a time;</li>
 *   <li>the lists of the categories in turn, the quick ones every {@link #QUICK}, the others every {@link #SLOW};</li>
 *   <li>a refusal by the site (403, 429) stops every request for {@link #BACK_OFF};</li>
 *   <li>an address its robots.txt excludes is never opened, also when a page links to it.</li>
 * </ul>
 */
public final class ComdirectNews implements PublicNews {
    static final String SITE = "https://www.comdirect.de";
    static final String LIST = SITE + "/inf/news/allenews.html";
    static final Duration PAUSE = Duration.ofSeconds(2);
    static final Duration BACK_OFF = Duration.ofMinutes(30);
    /** How often the list of everything, a category that matters at once and any other category are read. */
    static final Duration EVERYTHING = Duration.ofMinutes(10), QUICK = Duration.ofMinutes(20), SLOW = Duration.ofHours(3);
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** What robots.txt excludes among the addresses these pages link to. */
    private static final Pattern EXCLUDED = Pattern.compile("/inf/search/.*|/inf/aktien/(aktiensignale|research)/.*|/inf/[^?]*/detail/popup/.*|/inf/.*chartvergleich.*"
            + "|/inf/[^?]*/(trefferliste|musterdepot).*|/inf/.*\\?.*(BRANCHEN_FILTER|SORT|SEARCH_VALUE|SEARCH_REDIRECT|CONTENT_INTEGRATION_LINK)=.*|.*\\?.*cid=.*|.*snippet.*|.*\\.pdf");
    /** The one category whose word is known without the page that names them all. */
    private static final Map<String, String> KNOWN = Map.of("Top News", "TOP_NEWS_DPA");
    private static final List<String> MATTERS_AT_ONCE = List.of("top news", "adhoc", "ad hoc", "ad-hoc");
    private static final System.Logger LOG = System.getLogger(ComdirectNews.class.getName());

    /** One GET request that follows redirects. */
    public interface Transport {
        Response get(URI address) throws IOException, InterruptedException;
    }

    /** @param address the address the answer finally came from, after redirects */
    public record Response(int status, String body, URI address) {
    }

    /** Waits between two requests; replaced in tests. */
    public interface Pause {
        void await(Duration time) throws InterruptedException;
    }

    private final Transport transport;
    private final Clock clock;
    private final Path stateFile;
    private final Pause pause;
    private final Properties state = new Properties();
    private final Map<String, URI> further = new HashMap<>();
    private Instant refusedUntil;
    private Instant requestedAt;
    private boolean told;

    /** Reads the public pages over the network. */
    public ComdirectNews(Clock clock, Path stateFile) {
        this(overTheNetwork(), clock, stateFile, time -> Thread.sleep(time.toMillis()));
    }

    /** @param stateFile where the addresses found and the times of the last readings are kept; null keeps nothing */
    public ComdirectNews(Transport transport, Clock clock, Path stateFile, Pause pause) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.stateFile = stateFile;
        this.pause = pause == null ? time -> { } : pause;
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try (InputStream in = Files.newInputStream(stateFile)) {
                state.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                state.clear();
            }
        }
    }

    // --- One security ----------------------------------------------------------------------------

    @Override public synchronized Page about(String isin, Kind kind, int page) {
        if (page > 0) {
            URI address = further.get(isin);
            return address == null ? new Page(List.of(), false) : page(isin, read(address));
        }
        String known = state.getProperty("list|" + isin);
        if (known != null) {
            Optional<NewsListPage> list = readIfThere(URI.create(known));
            if (list.isPresent()) return page(isin, list.get());
            state.remove("list|" + isin);
        }
        String folder = SITE + "/inf/" + folder(kind) + "/";
        Optional<NewsListPage> security = readIfThere(URI.create(folder + isin));
        if (security.isEmpty()) return new Page(List.of(), false);
        // The page of a security shows a few headlines itself; its tab "News" leads to all of them.
        URI address = security.get().list().filter(ComdirectNews::allowed)
                .orElseGet(() -> URI.create(folder + "detail/news.html?" + (security.get().notation().isEmpty() ? "ISIN=" + isin : "ID_NOTATION=" + security.get().notation())));
        Optional<NewsListPage> list = readIfThere(address);
        if (list.isEmpty() || list.get().headlines().isEmpty()) {
            LOG.log(System.Logger.Level.WARNING, "comdirect-Nachrichtenseiten: keine Liste unter " + address.getPath() + (security.get().list().isPresent() ? "" : " (Adresse vermutet, kein Reiter gefunden)")
                    + ", die Seite des Wertes zeigt " + security.get().headlines().size() + " Meldungen");
            return page(isin, security.get());
        }
        state.setProperty("list|" + isin, address.toString());
        save();
        return page(isin, list.get());
    }

    private Page page(String isin, NewsListPage read) {
        URI next = read.next().filter(ComdirectNews::allowed).orElse(null);
        if (next == null || read.headlines().isEmpty()) further.remove(isin);
        else further.put(isin, next);
        return new Page(read.headlines(), further.containsKey(isin));
    }

    private static String folder(Kind kind) {
        return switch (kind) {
            case SHARE -> "aktien";
            case INDEX -> "indizes";
            case FUND -> "etfs";
        };
    }

    // --- Categories ------------------------------------------------------------------------------

    @Override public synchronized Optional<Listing> next(boolean everything) {
        Instant now = clock.instant();
        if (refusedUntil != null && now.isBefore(refusedUntil)) return Optional.empty();
        Map<String, String> categories = categories();
        // The page of everything also names the categories, so it is read once in any case.
        if (everything && due("", now) || state.getProperty("read|") == null) {
            NewsListPage list = read(URI.create(LIST));
            list.categories().forEach((name, word) -> state.setProperty("category|" + name, word));
            done("", now);
            return Optional.of(new Listing("", list.headlines()));
        }
        String longest = categories.keySet().stream().filter(name -> due(name, now)).max(java.util.Comparator.comparingDouble(name -> waited(name, now))).orElse(null);
        if (longest == null) return Optional.empty();
        done(longest, now);
        // The newest headlines of a year: a quiet category has none of today.
        return Optional.of(new Listing(longest, read(URI.create(LIST + "?NEWS_CATEGORY=" + categories.get(longest) + "&RANGE=1Y")).headlines()));
    }

    private Map<String, String> categories() {
        Map<String, String> categories = new LinkedHashMap<>(KNOWN);
        for (String key : state.stringPropertyNames()) if (key.startsWith("category|")) categories.put(key.substring("category|".length()), state.getProperty(key));
        return categories;
    }

    private static Duration rhythm(String category) {
        return category.isEmpty() ? EVERYTHING : MATTERS_AT_ONCE.contains(category.toLowerCase(java.util.Locale.GERMAN)) ? QUICK : SLOW;
    }

    private boolean due(String category, Instant now) {
        return waited(category, now) >= 1;
    }

    /** How long a list has waited, measured by its own rhythm. */
    private double waited(String category, Instant now) {
        String at = state.getProperty("read|" + category);
        try {
            return at == null ? 1000 : Duration.between(Instant.ofEpochMilli(Long.parseLong(at)), now).toMillis() / (double) rhythm(category).toMillis();
        } catch (NumberFormatException damaged) {
            return 1000;
        }
    }

    private void done(String category, Instant now) {
        state.setProperty("read|" + category, Long.toString(now.toEpochMilli()));
        save();
    }

    // --- Requests --------------------------------------------------------------------------------

    private NewsListPage read(URI address) {
        return readIfThere(address).orElseThrow(() -> new IllegalStateException("comdirect hat diese Nachrichtenseite nicht mehr."));
    }

    /** @return empty when there is no such page */
    private Optional<NewsListPage> readIfThere(URI address) {
        if (!allowed(address)) throw new IllegalStateException("Diese Seite ist für Programme ausgeschlossen.");
        Instant now = clock.instant();
        if (refusedUntil != null && now.isBefore(refusedUntil)) {
            throw new IllegalStateException("comdirect hat den Abruf abgelehnt; der nächste Versuch folgt frühestens in "
                    + Math.max(1, Duration.between(now, refusedUntil).toMinutes()) + " Minuten.");
        }
        Response response;
        try {
            if (requestedAt != null) {
                Duration wait = PAUSE.minus(Duration.between(requestedAt, now).abs());
                if (wait.isPositive()) pause.await(wait);
            }
            response = transport.get(address);
        } catch (IOException unreachable) {
            throw new IllegalStateException(Unreached.describe("comdirect", unreachable));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Der Abruf wurde abgebrochen.");
        } finally {
            requestedAt = clock.instant();
        }
        if (response.status() == 403 || response.status() == 429) {
            refusedUntil = now.plus(BACK_OFF);
            throw new IllegalStateException("comdirect lehnt den Abruf ab (HTTP " + response.status() + ").");
        }
        if (response.status() == 404 || response.status() == 410) return Optional.empty();
        if (response.status() != 200) throw new IllegalStateException("comdirect antwortet mit HTTP " + response.status() + ".");
        NewsListPage page = NewsListPage.read(response.body(), response.address() == null ? address : response.address(), now, BERLIN);
        tell(address, page);
        return Optional.of(page);
    }

    /** Says once what a page looked like, so that a changed layout can be told from a page without news. */
    private void tell(URI address, NewsListPage page) {
        boolean strange = page.unread() > page.headlines().size() || page.headlines().isEmpty() && page.categories().isEmpty() && address.getPath().contains("news");
        if (told && !strange) return;
        told = true;
        LOG.log(strange ? System.Logger.Level.WARNING : System.Logger.Level.INFO, "comdirect-Nachrichtenseiten: " + address.getPath() + " mit " + page.headlines().size()
                + " Meldungen, " + page.unread() + " nicht lesbar, " + page.categories().size() + " Rubriken, " + (page.next().isPresent() ? "weitere Seite" : "keine weitere Seite")
                + ", Reiter News " + (page.list().isPresent() ? "da" : "nicht da"));
    }

    /** Whether robots.txt leaves this address open; only pages of the Informer are ever asked for. */
    static boolean allowed(URI address) {
        if (!"www.comdirect.de".equals(address.getHost()) || address.getRawPath() == null || !address.getRawPath().startsWith("/inf/")) return false;
        String asked = address.getRawPath() + (address.getRawQuery() == null ? "" : "?" + address.getRawQuery());
        return !EXCLUDED.matcher(asked).matches();
    }

    private static Transport overTheNetwork() {
        // Keeps the site's cookies like a browser that is closed with the program.
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL)
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER)).build();
        return address -> {
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(45)).header("User-Agent", "AiTrader")
                    .header("Accept", "text/html").header("Accept-Language", "de").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(), response.uri());
        };
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            try (OutputStream out = Files.newOutputStream(stateFile)) {
                state.store(out, "comdirect news pages: where the list of each security stands, the categories, and when each list was last read");
            }
        } catch (IOException ignored) {
            // Without the file the addresses are looked up again after a restart; nothing else is lost.
        }
    }
}
