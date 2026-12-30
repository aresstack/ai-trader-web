package com.aresstack.aitrader.application.sources;

import com.aresstack.aitrader.application.context.ArticleReader;
import com.aresstack.aitrader.application.context.CompanyFactsPort;
import com.aresstack.aitrader.application.context.InterestRatesPort;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.port.AnalystRatingsPort;
import com.aresstack.aitrader.application.port.CompanyReportsPort;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.context.RateQuote;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The program's ports to outside data with an ear on them: each works as before and tells the
 * {@link DataSources} how every request went. They are put on once, where the program is composed, so no
 * adapter has to know that anybody listens.
 */
public final class Watched {
    /** The parts of a provider in the user's words. */
    public static final String NEWS = "Nachrichten";
    public static final String RATES = "Zinssätze";
    public static final String FACTS = "Schätzungen und Termine";
    public static final String RATINGS = "Analystenbewertungen";
    public static final String FIGURES = "Geschäftszahlen";
    public static final String FORECAST = "Bilanzprognose";
    public static final String EVENTS = "Termine";
    public static final String ARTICLES = "Artikel";

    private Watched() {
    }

    public static ExternalNewsPort news(DataSources sources, String id, String part, ExternalNewsPort port) {
        return new ExternalNewsPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public String accessNote() {
                return port.accessNote();
            }

            @Override public List<ExternalNewsItem> marketNews(Instant now) {
                return sources.watch(id, part, () -> port.marketNews(now), List::size);
            }

            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                return sources.watch(id, part, () -> port.companyNews(symbol, now), List::size);
            }
        };
    }

    public static InterestRatesPort rates(DataSources sources, InterestRatesPort port) {
        return new InterestRatesPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public String notice() {
                return port.notice();
            }

            @Override public List<RateQuote> recent(int days) {
                return sources.watch(port.provider(), RATES, () -> port.recent(days), List::size);
            }
        };
    }

    /** Each part the provider releases counts on its own: one it withholds does not make the others fail. */
    public static CompanyFactsPort facts(DataSources sources, CompanyFactsPort port) {
        return new CompanyFactsPort() {
            @Override public String provider() {
                return port.provider();
            }

            @Override public String label() {
                return port.label();
            }

            @Override public List<Part> facts(String symbol) {
                long start = System.nanoTime();
                List<Part> parts;
                try {
                    parts = port.facts(symbol);
                } catch (SourceTrouble trouble) {
                    if (!trouble.asked()) sources.waiting(port.provider(), new SourceNeed(trouble.help(), trouble.getMessage()));
                    else sources.failed(port.provider(), FACTS, trouble.getMessage(), trouble.help(), Duration.ofNanos(System.nanoTime() - start));
                    throw trouble;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                for (Part part : parts) {
                    if (part.failure().isEmpty()) sources.answered(port.provider(), part.title(), part.lines().size(), took);
                    else sources.failed(port.provider(), part.title(), part.failure(), SourceNeed.Kind.NOTHING, took);
                }
                return parts;
            }
        };
    }

    public static AnalystRatingsPort ratings(DataSources sources, String id, AnalystRatingsPort port) {
        return new AnalystRatingsPort() {
            @Override public String label() {
                return port.label();
            }

            @Override public Optional<AnalystOpinions> ratings(String isin, String name) {
                long start = System.nanoTime();
                try {
                    Optional<AnalystOpinions> answer = port.ratings(isin, name);
                    // Nothing means that the service does not cover the share or was not asked: no word about the service.
                    answer.ifPresent(opinions -> sources.answered(id, RATINGS, Math.max(1, opinions.ratings().size()),
                            Duration.ofNanos(System.nanoTime() - start)));
                    return answer;
                } catch (NotCovered question) {
                    throw question;
                } catch (RuntimeException failure) {
                    sources.failed(id, RATINGS, failure.getMessage(), failure instanceof SourceTrouble trouble ? trouble.help() : null,
                            Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
            }
        };
    }

    public static CompanyReportsPort reports(DataSources sources, String id, CompanyReportsPort port) {
        return new CompanyReportsPort() {
            @Override public String label() {
                return port.label();
            }

            @Override public Optional<Reports> reports(String isin, String name) {
                long start = System.nanoTime();
                try {
                    Optional<Reports> answer = port.reports(isin, name);
                    // A company that files nothing there says nothing about the authority's service.
                    answer.ifPresent(reports -> sources.answered(id, FIGURES, reports.figures().figures().size(),
                            Duration.ofNanos(System.nanoTime() - start)));
                    return answer;
                } catch (NotCovered question) {
                    throw question;
                } catch (RuntimeException failure) {
                    sources.failed(id, FIGURES, failure.getMessage(), failure instanceof SourceTrouble trouble ? trouble.help() : null,
                            Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
            }
        };
    }

    /**
     * The broker's information pages: what everybody can read and what only the login opens are two sources for the
     * user, because only the second one waits for them.
     *
     * @param open     id of the public pages
     * @param customer id of the pages behind the login
     */
    public static SecurityInfoPort pages(DataSources sources, String open, String customer, SecurityInfoPort port) {
        return new SecurityInfoPort() {
            @Override public SecurityFundamentals collectFundamentals(String isin) {
                long start = System.nanoTime();
                SecurityFundamentals snapshot;
                try {
                    snapshot = port.collectFundamentals(isin);
                } catch (RuntimeException failure) {
                    sources.failed(open, FIGURES, failure.getMessage(), null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (snapshot.availability() == DataAvailability.ERROR) sources.failed(open, FIGURES, snapshot.error(), null, took);
                else if (snapshot.availability() == DataAvailability.AVAILABLE) sources.answered(open, FIGURES, snapshot.figures().size(), took);
                if (snapshot.authenticated() && snapshot.forecast() == DataAvailability.AVAILABLE) {
                    sources.answered(customer, FORECAST, (int) snapshot.figures().stream()
                            .filter(figure -> figure.kind() == com.aresstack.aitrader.domain.FundamentalFigure.Kind.ESTIMATE).count(), took);
                } else if (snapshot.authenticated() && snapshot.forecast() == DataAvailability.LOGIN_REQUIRED) {
                    sources.failed(customer, FORECAST, "Der Informer hat die Anmeldung nicht angenommen.", SourceNeed.Kind.LOGIN, took);
                }
                return snapshot;
            }

            @Override public AnalystOpinions collectAnalysts(String isin) {
                long start = System.nanoTime();
                AnalystOpinions snapshot;
                try {
                    snapshot = port.collectAnalysts(isin);
                } catch (RuntimeException failure) {
                    sources.failed(customer, RATINGS, failure.getMessage(), null, Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (!snapshot.authenticated()) return snapshot;
                int found = snapshot.ratings().size() + (snapshot.provider().isPresent() ? 1 : 0);
                switch (snapshot.availability()) {
                    case AVAILABLE -> {
                        if (found > 0) sources.answered(customer, RATINGS, found, took);
                        else sources.failed(customer, RATINGS, "Seite gelesen, aber keine Bewertung erkannt; Einzelheiten stehen im Protokoll", null, took);
                    }
                    case UNAVAILABLE -> sources.answered(customer, RATINGS, 0, took);
                    case LOGIN_REQUIRED -> sources.failed(customer, RATINGS, "Der Informer hat die Anmeldung nicht angenommen.",
                            SourceNeed.Kind.LOGIN, took);
                    case ERROR -> sources.failed(customer, RATINGS, snapshot.error(), null, took);
                }
                return snapshot;
            }

            @Override public boolean authenticated() {
                return port.authenticated();
            }

            @Override public boolean partial(SecurityFundamentals snapshot) {
                return port.partial(snapshot);
            }

            @Override public boolean incomplete(SecurityFundamentals snapshot) {
                return port.incomplete(snapshot);
            }

            @Override public Optional<Instant> authenticatedSince() {
                return port.authenticatedSince();
            }
        };
    }

    /** A calendar source answers properly without events when nothing is due; only a refusal is one. */
    public static EventCalendarSource calendar(DataSources sources, String id, EventCalendarSource port) {
        return new EventCalendarSource() {
            @Override public String name() {
                return port.name();
            }

            @Override public EventFeed load(EventQuery query) {
                long start = System.nanoTime();
                EventFeed feed;
                try {
                    feed = port.load(query);
                } catch (RuntimeException | LinkageError failure) {
                    String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
                    sources.failed(id, EVENTS, reason, failure instanceof SourceTrouble trouble ? trouble.help() : null,
                            Duration.ofNanos(System.nanoTime() - start));
                    throw failure;
                }
                Duration took = Duration.ofNanos(System.nanoTime() - start);
                if (feed == null) sources.failed(id, EVENTS, "Die Quelle lieferte nichts.", null, took);
                else if (!feed.problem().isEmpty()) sources.failed(id, EVENTS, "Abruf unvollständig: " + feed.problem(), null, took);
                // Pages that are still fresh are not read again: an answer without new events.
                else sources.answered(id, EVENTS, feed.events().size(), took);
                return feed;
            }
        };
    }

    public static ArticleReader articles(DataSources sources, String id, ArticleReader port) {
        return url -> sources.watch(id, ARTICLES, () -> port.read(url), article -> article.text().isEmpty() ? 0 : 1);
    }
}
