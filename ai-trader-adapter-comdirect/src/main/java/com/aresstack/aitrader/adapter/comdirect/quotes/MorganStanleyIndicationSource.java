package com.aresstack.aitrader.adapter.comdirect.quotes;

import com.aresstack.aitrader.application.sources.RequestReport;
import com.aresstack.aitrader.application.sources.Unreached;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.marketdata.PriceSource;
import com.aresstack.aitrader.application.trading.marketdata.UnderlyingRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The underlying's indication as Morgan Stanley shows it on the public page of one of its
 * products. Used with the issuer's consent, which the user obtained; it is switched off with
 * {@code -Daitrader.quotes.morganstanley=off}. The source is sparing: one page per underlying
 * request, each page at most once per {@link #MIN_INTERVAL}, all requests at least
 * {@link #SPACING} apart, failures and unknown products remembered so they are not asked again
 * at once. The value is an unbinding indication and never tradable.
 */
public final class MorganStanleyIndicationSource implements PriceSource {
    public static final String ISSUER = "Morgan Stanley";
    static final String BASE = "https://zertifikate.morganstanley.com/produktdetails/";
    static final Duration MIN_INTERVAL = Duration.ofSeconds(15);
    static final Duration SPACING = Duration.ofSeconds(2);
    static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(2);
    static final Duration RETRY_UNKNOWN_PRODUCT = Duration.ofHours(24);

    /** Fetches one page; the answer is the body, or empty for "no such product". */
    @FunctionalInterface
    interface PageFetcher {
        Optional<String> fetch(String isin) throws IOException, InterruptedException;
    }

    private record Cached(PriceCandidate candidate, Instant validUntil) {
    }

    private final TradingData data;
    private final Clock clock;
    private final RequestReport requests;
    private final PageFetcher fetcher;
    private final Limits limits;

    /** Remembered answers and the time of the last request; one instance guards the provider for every view. */
    static final class Limits {
        private final Map<String, Cached> cache = new ConcurrentHashMap<>();
        private Instant lastRequest = Instant.EPOCH;
    }

    /** All sources of the running application share these, however many windows show quote sources. */
    private static final Limits SHARED = new Limits();

    /**
     * Whether the way the page is read has been confirmed against the real page. Until then the
     * indication informs the analysis only and raises no alert.
     */
    static final boolean READING_CONFIRMED = false;

    /** @param requests told how every request for a page went */
    public MorganStanleyIndicationSource(TradingData data, Clock clock, RequestReport requests) {
        this(data, clock, requests, http(), SHARED);
    }

    MorganStanleyIndicationSource(TradingData data, Clock clock, RequestReport requests, PageFetcher fetcher, Limits limits) {
        this.data = data;
        this.clock = clock;
        this.requests = requests;
        this.fetcher = fetcher;
        this.limits = limits;
    }

    /** Whether the user has not switched the source off. */
    public static boolean enabled() {
        return !"off".equalsIgnoreCase(System.getProperty("aitrader.quotes.morganstanley"));
    }

    @Override public String id() {
        return "morgan-stanley";
    }

    @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
        for (InstrumentRef product : request.products()) {
            Optional<String> isin = isin(product);
            if (isin.isEmpty() || !fromIssuer(product)) continue;
            return List.of(read(product, isin.get()));
        }
        return List.of();
    }

    private PriceCandidate read(InstrumentRef product, String isin) {
        Instant now = clock.instant();
        Cached cached = limits.cache.get(isin);
        if (cached != null && now.isBefore(cached.validUntil())) return cached.candidate();
        synchronized (limits) {
            cached = limits.cache.get(isin);
            now = clock.instant();
            if (cached != null && now.isBefore(cached.validUntil())) return cached.candidate();
            // Too soon after the last request: keep what there is rather than queue up requests.
            if (Duration.between(limits.lastRequest, now).compareTo(SPACING) < 0) {
                return cached != null ? cached.candidate() : unavailable(product, "Abruf zurückgestellt, um die Seite zu schonen.");
            }
            limits.lastRequest = now;
            PriceCandidate candidate;
            Duration keep;
            long asked = System.nanoTime();
            try {
                Optional<String> body = fetcher.fetch(isin);
                if (body.isEmpty()) {
                    candidate = unavailable(product, "Produkt beim Emittenten nicht gefunden.");
                    keep = RETRY_UNKNOWN_PRODUCT;
                    requests.answered(0, since(asked));
                } else {
                    candidate = interpret(product, IssuerProductPage.parse(body.get()));
                    keep = candidate.available() ? MIN_INTERVAL : RETRY_AFTER_FAILURE;
                    if (candidate.available()) requests.answered(1, since(asked));
                    else requests.failed(candidate.note(), since(asked));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return unavailable(product, "Abruf abgebrochen.");
            } catch (IOException | RuntimeException e) {
                String reason = Unreached.describe(ISSUER, e);
                candidate = unavailable(product, reason);
                keep = RETRY_AFTER_FAILURE;
                requests.failed(reason, since(asked));
            }
            limits.cache.put(isin, new Cached(candidate, now.plus(keep)));
            return candidate;
        }
    }

    private static Duration since(long start) {
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private PriceCandidate interpret(InstrumentRef product, Optional<IssuerProductPage> parsed) {
        if (parsed.isEmpty()) {
            return unavailable(product, "Basiswertindikation auf der Emittentenseite nicht gefunden (Seitenaufbau geändert?).");
        }
        IssuerProductPage page = parsed.get();
        if (!page.consistent()) {
            return unavailable(product, "Gelesene Indikation liegt außerhalb der Tagesspanne der Seite; verworfen.");
        }
        return new PriceCandidate(sourceId(product), label(product), PriceKind.ISSUER_INDICATION, page.price(), null, null,
                page.currency(), page.asOf(), DataQuality.LIVE, null, false, product,
                "Basiswertindikation auf der Produktseite" + (page.underlying().isEmpty() ? "" : " (" + page.underlying() + ")"),
                READING_CONFIRMED, "Unverbindliche Indikation des Emittenten; kann laut Emittent verzögert sein. Maßgeblich für "
                        + "Knock-out und Abrechnung sind andere Referenzkurse."
                        + (READING_CONFIRMED ? "" : " Auslesen der Seite noch nicht an der echten Seite bestätigt."));
    }

    private static String sourceId(InstrumentRef product) {
        return "morgan-stanley:" + product.key();
    }

    private static String label(InstrumentRef product) {
        return ISSUER + " (Indikation zu " + product.label() + ")";
    }

    private static PriceCandidate unavailable(InstrumentRef product, String reason) {
        return PriceCandidate.unavailable(sourceId(product), label(product), PriceKind.ISSUER_INDICATION, product, reason);
    }

    /** The issuer as far as it is known; an unknown issuer counts only when the WKN has the issuer's usual first letter. */
    private boolean fromIssuer(InstrumentRef product) {
        String issuer = "";
        try {
            issuer = data.instrument(product).map(Instrument::issuer).orElse("");
        } catch (RuntimeException ignored) {
            // Without master data the WKN decides.
        }
        if (!issuer.isBlank()) return issuer.toLowerCase(Locale.ROOT).contains("morgan stanley");
        return product.name().toLowerCase(Locale.ROOT).contains("morgan stanley") || product.wkn().startsWith("M");
    }

    /** The product's ISIN, or the German one built from a six-character WKN. */
    static Optional<String> isin(InstrumentRef product) {
        if (product.isin().matches("[A-Z]{2}[A-Z0-9]{9}\\d")) return Optional.of(product.isin());
        if (product.wkn().matches("[A-Z0-9]{6}")) {
            String body = "DE000" + product.wkn();
            return Optional.of(body + checkDigit(body));
        }
        return Optional.empty();
    }

    /** Check digit of an ISIN: letters become two digits, then the Luhn rule. */
    static int checkDigit(String body) {
        StringBuilder digits = new StringBuilder();
        for (char c : body.toCharArray()) digits.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(c - 'A' + 10));
        int sum = 0;
        boolean twice = true;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (twice) {
                digit *= 2;
                if (digit > 9) digit -= 9;
            }
            sum += digit;
            twice = !twice;
        }
        return (10 - sum % 10) % 10;
    }

    private static PageFetcher http() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        return isin -> {
            HttpRequest request = HttpRequest.newBuilder(URI.create(BASE + isin.toLowerCase(Locale.ROOT)))
                    .timeout(Duration.ofSeconds(8)).header("User-Agent", "ai-trader-web").header("Accept", "text/html")
                    .header("Accept-Language", "de").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404 || response.statusCode() == 410) return Optional.empty();
            if (response.statusCode() != 200) throw new Unreached.Refused(response.statusCode());
            return Optional.of(response.body());
        };
    }
}
