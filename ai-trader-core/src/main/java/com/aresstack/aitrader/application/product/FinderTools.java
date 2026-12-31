package com.aresstack.aitrader.application.product;

import com.aresstack.aitrader.application.finder.AnswerText;
import com.aresstack.aitrader.application.finder.ComparisonText;
import com.aresstack.aitrader.application.finder.FittingProduct;
import com.aresstack.aitrader.application.finder.FittingProducts;
import com.aresstack.aitrader.application.finder.FittingProducts.Gap;
import com.aresstack.aitrader.application.finder.FittingProducts.Limits;
import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.finder.FittingProducts.Request;
import com.aresstack.aitrader.application.finder.FittingProducts.Result;
import com.aresstack.aitrader.application.finder.FittingProducts.State;
import com.aresstack.aitrader.application.finder.Opinion;
import com.aresstack.aitrader.application.finder.Opinion.Level;
import com.aresstack.aitrader.application.finder.OpinionText;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskTool.Kind;
import com.aresstack.aitrader.application.tools.DeskTool.Parameter;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolArguments;
import com.aresstack.aitrader.application.tools.ToolTopic;
import com.aresstack.aitrader.application.tools.data.NamedSecurities;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.finder.ProductFamily;
import com.aresstack.aitrader.domain.finder.ProductNames;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductText;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import com.aresstack.aitrader.domain.trading.derivative.Expectation.View;
import com.aresstack.aitrader.domain.trading.derivative.ProductAnswer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The search for a warrant, knock-out or certificate and the comparison of several, for the advisors. They get the same
 * products and sentences as the search windows, and open these windows for the user when he wants to see it. No tool here
 * reaches an order.
 */
public final class FinderTools {
    /** A model waits this long for a search; what was found by then counts. */
    private static final Duration PATIENCE = Duration.ofSeconds(40);
    /** Reading the page of a product nobody has looked at yet takes some seconds. */
    private static final Duration LOOKUP = Duration.ofSeconds(15);
    private static final int USUAL = 3, MOST = 8;
    /** As many as stand beside each other in the window. */
    private static final int MOST_COMPARED = 5;
    /** "Hebel 5" is met by whatever lies so far around it. */
    private static final double LEVERAGE_ROOM = 0.3;
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String KINDS = Arrays.stream(ProductFamily.values()).filter(family -> family != ProductFamily.SHARE && family != ProductFamily.BASKET)
            .map(ProductFamily::label).reduce((one, other) -> one + ", " + other).orElseThrow();
    /** What people call a kind besides its name; the longest word is tried first. */
    private static final Map<String, ProductFamily> CALLED = called();

    /** The search windows of the program. */
    public interface Window {
        /** Opens the search with this question filled in. */
        void search(Request request);

        /** Puts these products beside each other. */
        void compare(Request request, List<FittingProduct> products);
    }

    private final Supplier<NamedSecurities> securities;
    private final ProductLinks links;
    private final Supplier<FittingProducts> search;
    private final Window window;
    private final TradingEnvironment environment;

    /** @param search asked every time, for the search may come later than this */
    public FinderTools(Supplier<NamedSecurities> securities, ProductLinks links, Supplier<FittingProducts> search, Window window, TradingEnvironment environment) {
        this.securities = Objects.requireNonNull(securities, "securities");
        this.links = Objects.requireNonNull(links, "links");
        this.search = Objects.requireNonNull(search, "search");
        this.window = Objects.requireNonNull(window, "window");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    public void register(DeskToolbox toolbox) {
        toolbox.topic(ToolTopic.of("product", "finding the warrant, knock-out or certificate that fits what somebody expects of a share, and comparing several",
                "Sucht der Nutzer einen Schein oder ein Zertifikat, nimm product_find: Aktie, Richtung und was er sonst gesagt hat; was er offen lässt, "
                        + "füllt das Programm aus dem, was er üblicherweise handelt, frag also nicht erst danach. Welcher von mehreren besser ist, sagt "
                        + "product_compare. Nenn höchstens drei, bei jedem zuerst, was er im schlechten Fall kostet, und sag, welchen du nehmen würdest und warum. "
                        + "Mit show öffnest du dem Nutzer das Fenster dazu.",
                "discount call", "discount put", "aktienanleihe", "faktor zertifikat", "sprinter", "kapitalschutz"));
        Parameter target = optional("target", "Where the share is expected to go: a price like 212, or a distance like +10 %. Left out: what the share often reaches in that time.", Kind.TEXT);
        Parameter until = optional("until", "Until when, as the user said it: 3 Monate, Ende Juni, 30.9. Left out: how long the user usually holds.", Kind.TEXT);
        Parameter stop = optional("stop", "Where the user would give up: a price or a distance like -5 %; ohne for none.", Kind.TEXT);
        Parameter stake = optional("stake", "Most euros to put in. Left out: the user's usual stake.", Kind.NUMBER);
        Parameter loss = optional("max_loss", "Most euros the bad case may cost. Left out: the user's usual risk.", Kind.NUMBER);
        Parameter show = optional("show", "true also opens the window with it for the user.", Kind.FLAG);
        toolbox.register(new DeskTool("product_find",
                "Finds warrants, knock-outs and certificates on a share or index that gain when it does what somebody expects, the best first: what each costs, "
                        + "what it gains at the target, what it loses in the bad case and when nothing happens, and what speaks against it. The share itself stands "
                        + "last for comparison. It orders nothing.",
                List.of(new Parameter("security", "Name, WKN or ISIN of the share or index.", Kind.TEXT, true),
                        optional("direction", "steigt, fällt or seitwärts. Left out: what kind and target say, otherwise steigt.", Kind.TEXT),
                        optional("kind", "Kinds separated by commas: Call, Put, " + KINDS + ". Left out: what the user usually trades.", Kind.TEXT),
                        target, until, stop, optional("leverage", "By how many percent it should move when the share moves by one, e.g. 5.", Kind.NUMBER),
                        optional("ends_after", "Its last day is later than this day. " + ToolArguments.DAY, Kind.TEXT),
                        optional("issuer", "Only of this bank. Left out: the one the user usually takes.", Kind.TEXT),
                        stake, loss, optional("count", "How many, 1 to " + MOST + "; usually " + USUAL + ".", Kind.NUMBER), show),
                arguments -> DeskToolResult.text(find(ToolArguments.of(arguments)))));
        toolbox.register(new DeskTool("product_compare",
                "Puts two to " + MOST_COMPARED + " warrants, knock-outs or certificates on the same share side by side, worked out for the same expectation and the same risk: "
                        + "which gains most at the target, which loses least, and what speaks against each. It orders nothing.",
                List.of(new Parameter("securities", "WKN or ISIN of each, separated by commas.", Kind.TEXT, true), target, until, stop, stake, loss, show),
                arguments -> DeskToolResult.text(compare(ToolArguments.of(arguments)))));
    }

    private static Parameter optional(String name, String description, Kind kind) {
        return new Parameter(name, description, kind, false);
    }

    // ── Searching ───────────────────────────────────────────────

    String find(ToolArguments given) {
        NamedSecurities.Found found = securities.get().find(given.text("security"));
        if (!found.known()) return "„" + given.text("security") + "“: " + found.problem();
        // For a product the user named, others on the same share are looked for.
        Instrument share = links.await(found.instrument(), LOOKUP).subject();
        String kinds = given.text("kind").toLowerCase(Locale.GERMAN);
        List<ProductFamily> families = families(given);
        Opinion opinion = opinion(given, view(given, kinds));
        Request request = Request.of(share, opinion).of(families.toArray(ProductFamily[]::new)).within(limits(given));
        if (given.has("issuer")) request = request.from(issuer(given.text("issuer")));
        for (ProductFamily family : families) {
            Optional<String> refusal = family.refusal(opinion.view(), share.isIndex());
            if (refusal.isPresent()) return refusal.get() + " Es passen: " + String.join(", ", ProductFamily.suitedTo(opinion.view()).stream()
                    .filter(other -> other.refusal(opinion.view(), share.isIndex()).isEmpty()).map(ProductFamily::plural).toList()) + ".";
        }
        Result result = await(request);
        String shown = "";
        if (given.flag("show")) {
            window.search(request);
            shown = "\nDas Fenster mit der Suche steht jetzt auf dem Bildschirm des Nutzers.";
        }
        return told(result, given) + shown;
    }

    /** What was found when the search is over or the patience is. */
    private Result await(Request request) {
        CompletableFuture<Result> finished = new CompletableFuture<>();
        AtomicReference<Result> latest = new AtomicReference<>();
        try (Subscription ignored = search.get().search(request, result -> {
            latest.set(result);
            if (result.finished()) finished.complete(result);
        })) {
            return finished.get(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException | ExecutionException late) {
            // What came until now is better than nothing.
        }
        return Optional.ofNullable(latest.get()).orElseGet(() -> new Result(request, State.FAILED, null, Map.of(), null, List.of(), null, "", 0, 0, "Die Suche dauert gerade zu lange.", null));
    }

    private String told(Result result, ToolArguments given) {
        Instrument share = result.request().underlying();
        AnswerText words = AnswerText.of(result, today()).orElse(null);
        List<FittingProduct> products = chosen(result, given);
        if (words == null || products.isEmpty()) {
            List<String> why = new ArrayList<>(List.of("Auf " + title(share) + " ist nichts Passendes zu finden."));
            if (!result.message().isBlank()) why.add(result.message());
            result.gaps().forEach(gap -> why.add(gap.family().plural() + ": " + gap.reason()));
            return String.join("\n", why);
        }
        List<String> lines = new ArrayList<>(List.of("Auf " + title(share) + ". " + expectation(result, given)));
        given.number("leverage").filter(wanted -> products.stream().noneMatch(product -> near(product, wanted)))
                .ifPresent(wanted -> lines.add("Mit einem Hebel um " + AlertText.number(wanted) + " passt gerade keiner, das sind die nächsten."));
        for (int i = 0; i < products.size(); i++) lines.add((i + 1) + ". " + described(products.get(i), words));
        itself(result, words).ifPresent(lines::add);
        for (Gap gap : result.gaps()) if (result.of(gap.family()).isEmpty()) lines.add(gap.family().plural() + ": " + gap.reason());
        lines.add(basis(result));
        if (!result.finished()) lines.add("Die Suche war noch nicht fertig, vielleicht gibt es bessere.");
        return String.join("\n", lines);
    }

    /** The best of every kind first, then the next best ones; with a leverage in mind those near it. */
    private static List<FittingProduct> chosen(Result result, ToolArguments given) {
        List<FittingProduct> all = new ArrayList<>(result.bestOfEach());
        result.all().stream().filter(product -> !all.contains(product)).forEach(all::add);
        // Sorting keeps the order among equals.
        Comparator<FittingProduct> order = Comparator.comparing(product -> !product.answer().suitable());
        Optional<BigDecimal> wanted = given.number("leverage");
        if (wanted.isPresent()) {
            order = order.thenComparing(product -> !near(product, wanted.get())).thenComparingDouble(product -> near(product, wanted.get()) ? 0 : Math.abs(leverage(product.answer()) - wanted.get().doubleValue()));
        }
        return all.stream().sorted(order).limit(given.whole("count", USUAL, MOST)).toList();
    }

    private static boolean near(FittingProduct product, BigDecimal leverage) {
        return Math.abs(leverage(product.answer()) - leverage.doubleValue()) <= leverage.doubleValue() * LEVERAGE_ROOM;
    }

    private static double leverage(ProductAnswer answer) {
        return Math.abs(answer.leverage().doubleValue());
    }

    // ── Comparing ───────────────────────────────────────────────

    String compare(ToolArguments given) {
        List<String> named = given.several("securities");
        if (named.size() < 2) throw new IllegalArgumentException("Nenn mindestens zwei Papiere mit WKN oder ISIN, durch Kommas getrennt. Passende sucht product_find.");
        if (named.size() > MOST_COMPARED) throw new IllegalArgumentException("Mehr als " + MOST_COMPARED + " lassen sich nicht nebeneinander vergleichen.");
        Map<String, DerivativeTerms> terms = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Instrument share = null;
        for (String name : named) {
            NamedSecurities.Found found = securities.get().find(name);
            if (!found.known()) {
                problems.add("„" + name + "“: " + found.problem());
                continue;
            }
            ProductLink link = links.await(found.instrument(), LOOKUP);
            if (!link.product() || link.terms().isEmpty() || !link.known()) {
                problems.add(title(found.instrument()) + (link.product() ? ": Die Bedingungen sind nicht bekannt." : " ist kein Schein und kein Zertifikat."));
                continue;
            }
            if (share != null && !share.sameAs(link.subject())) {
                return "Die Papiere beziehen sich auf verschiedene Werte, " + share.name() + " und " + link.subject().name() + ". Vergleichen lassen sich nur solche auf denselben.";
            }
            share = link.subject();
            terms.put(link.terms().get().product().key(), link.terms().get());
        }
        if (terms.size() < 2) return String.join("\n", problems) + "\nZum Vergleichen braucht es zwei, die bekannt sind.";
        boolean rises = terms.values().iterator().next().type().gainsWhenUnderlyingRises();
        Request request = Request.of(share, opinion(given, rises ? View.RISES : View.FALLS));
        Result result = search.get().value(request, terms.values().stream().map(Picked::of).toList());
        AnswerText words = AnswerText.of(result, today()).orElse(null);
        if (words == null) return result.message().isBlank() ? "Das lässt sich gerade nicht berechnen." : result.message();
        List<FittingProduct> products = result.all().stream().sorted(FittingProduct.BEST_FIRST).toList();
        List<String> lines = new ArrayList<>(List.of("Auf " + title(share) + ". " + expectation(result, given)));
        lines.addAll(ComparisonText.of(products.stream().map(product -> new ComparisonText.Side(name(product), product.answer())).toList(),
                result.share() == null ? null : new ComparisonText.Side(share.isIndex() ? "der Index selbst" : "die Aktie selbst", result.share().answer())));
        for (int i = 0; i < products.size(); i++) lines.add((i + 1) + ". " + described(products.get(i), words));
        itself(result, words).ifPresent(lines::add);
        result.gaps().forEach(gap -> lines.add("Eines fehlt, " + gap.family().label() + ": " + gap.reason()));
        lines.addAll(problems);
        lines.add(basis(result));
        if (given.flag("show") && !products.isEmpty()) {
            window.compare(request, products);
            lines.add("Sie stehen jetzt nebeneinander auf dem Bildschirm des Nutzers.");
        }
        return String.join("\n", lines);
    }

    // ── What was asked ──────────────────────────────────────────

    private Opinion opinion(ToolArguments given, View view) {
        int ahead = view == View.FALLS ? -1 : 1;
        Level target = given.has("target") && view != View.SIDEWAYS ? OpinionText.level(given.text("target"), ahead, "Das Kursziel") : null;
        Level stop = !given.has("stop") ? null : given.text("stop").toLowerCase(Locale.ROOT).matches("ohne|keiner?|none|no") ? Level.NONE
                : OpinionText.level(given.text("stop"), -ahead, "Der Stopp");
        int days = given.has("until") ? OpinionText.days(given.text("until"), today()) : 0;
        return new Opinion(view, target, days, stop, euros(given, "stake"), euros(given, "max_loss"));
    }

    private static Money euros(ToolArguments given, String name) {
        BigDecimal amount = given.number(name).orElse(null);
        if (amount == null) return null;
        if (amount.signum() <= 0) throw new IllegalArgumentException(name + " muss über null liegen.");
        return new Money(amount, "EUR");
    }

    private static View view(ToolArguments given, String kinds) {
        String said = given.text("direction").toLowerCase(Locale.GERMAN);
        if (said.matches("(steig|rise|rising|up|long|hoch|bull).*")) return View.RISES;
        if (said.matches("(fäll|fall|down|short|runter|sink|bear).*")) return View.FALLS;
        if (said.matches("(seit|side|bleib|flat|ruhig|stay).*")) return View.SIDEWAYS;
        if (!said.isEmpty()) throw new IllegalArgumentException("Bei direction steht steigt, fällt oder seitwärts.");
        String target = given.text("target").replace('−', '-');
        return target.startsWith("-") || kinds.matches("(?s).*\\b(put|puts|short)\\b.*") ? View.FALLS : View.RISES;
    }

    private static List<ProductFamily> families(ToolArguments given) {
        List<ProductFamily> families = new ArrayList<>();
        for (String said : given.several("kind")) {
            String word = said.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}]+", " ").strip();
            ProductFamily family = CALLED.entrySet().stream().filter(name -> word.contains(name.getKey())).map(Map.Entry::getValue).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Die Art „" + said + "“ kenne ich nicht. Es gibt Call, Put, " + KINDS + "."));
            if (!families.contains(family)) families.add(family);
        }
        return families;
    }

    private static Map<String, ProductFamily> called() {
        Map<String, ProductFamily> names = new LinkedHashMap<>();
        names.put("discount optionsschein", ProductFamily.DISCOUNT_WARRANT);
        names.put("discount call", ProductFamily.DISCOUNT_WARRANT);
        names.put("discount put", ProductFamily.DISCOUNT_WARRANT);
        names.put("discount warrant", ProductFamily.DISCOUNT_WARRANT);
        names.put("discount", ProductFamily.DISCOUNT);
        names.put("knock", ProductFamily.KNOCK_OUT);
        names.put("turbo", ProductFamily.KNOCK_OUT);
        names.put("hebelzertifikat", ProductFamily.KNOCK_OUT);
        names.put("faktor", ProductFamily.FACTOR);
        names.put("bonus", ProductFamily.BONUS);
        names.put("express", ProductFamily.EXPRESS);
        names.put("anleihe", ProductFamily.REVERSE_CONVERTIBLE);
        names.put("reverse convertible", ProductFamily.REVERSE_CONVERTIBLE);
        names.put("sprint", ProductFamily.RANGE);
        names.put("outperformance", ProductFamily.OUTPERFORMANCE);
        names.put("kapitalschutz", ProductFamily.CAPITAL_PROTECTION);
        names.put("capital protection", ProductFamily.CAPITAL_PROTECTION);
        names.put("index", ProductFamily.INDEX);
        names.put("call", ProductFamily.WARRANT);
        names.put("put", ProductFamily.WARRANT);
        names.put("optionsschein", ProductFamily.WARRANT);
        names.put("warrant", ProductFamily.WARRANT);
        return names;
    }

    private Limits limits(ToolArguments given) {
        Double leverage = given.number("leverage").map(wanted -> {
            if (wanted.signum() <= 0) throw new IllegalArgumentException("Der Hebel muss über null liegen.");
            return wanted.doubleValue() * (1 + LEVERAGE_ROOM);
        }).orElse(null);
        LocalDate end = given.dayFrom("ends_after", today(), today()).orElse(null);
        return end == null && leverage == null ? Limits.NONE : new Limits(end, leverage, null);
    }

    /** The bank as the finder calls it. */
    private String issuer(String said) {
        List<String> known = search.get().issuers();
        String wanted = said.toLowerCase(Locale.GERMAN);
        if (known.isEmpty() || wanted.equals("alle")) return wanted.equals("alle") ? "" : said;
        return known.stream().filter(name -> name.toLowerCase(Locale.GERMAN).contains(wanted)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Den Emittenten „" + said + "“ gibt es dort nicht. Es gibt " + String.join(", ", known) + "."));
    }

    // ── Words ───────────────────────────────────────────────────

    /** "Gerechnet ist: Sie steigt bis 30. März von 212 $ auf 230 $ (+8,5 %), Stopp 205 $ (−3,3 %), Einsatz bis 2.000 €, Verlust im schlechten Fall bis 100 €." */
    private String expectation(Result result, ToolArguments given) {
        Expectation meant = result.expectation();
        BigDecimal now = result.inputs() == null ? null : result.inputs().underlyingPrice().value();
        String until = "bis " + OpinionText.day(today().plusDays(meant.days()), today());
        List<String> parts = new ArrayList<>();
        parts.add(capital(ProductText.underlying(result.request().underlying())) + (now == null ? "" : " steht bei " + OpinionText.price(now, result.unit()) + ". Gerechnet ist, dass sich der Kurs "
                + until + (meant.view() == View.SIDEWAYS ? " kaum bewegt" : " auf " + OpinionText.level(meant.target(), now, result.unit()) + " bewegt")));
        if (meant.stop() != null) parts.add("Stopp bei " + OpinionText.level(meant.stop(), now, result.unit()));
        parts.add("Einsatz bis " + AnswerText.amount(meant.stake()));
        if (meant.maxLoss() != null) parts.add("Verlust im schlechten Fall bis " + AnswerText.amount(meant.maxLoss()));
        Level said = result.request().opinion().target();
        boolean passed = said != null && now != null && said.from(now).subtract(meant.target()).abs().doubleValue() > now.doubleValue() * 0.001;
        return String.join(", ", parts) + "." + (passed ? " Das genannte Ziel " + given.text("target") + " passt nicht zur Richtung, deshalb gilt ein übliches." : "")
                + (result.request().opinion().target() == null && meant.view() != View.SIDEWAYS ? " Das Ziel ist angenommen: So weit kommt der Kurs in dieser Zeit oft." : "");
    }

    private static String described(FittingProduct product, AnswerText words) {
        ProductAnswer answer = product.answer();
        DerivativeTerms terms = answer.terms();
        String number = terms.product().wkn().isBlank() ? "ISIN " + terms.product().isin() : "WKN " + terms.product().wkn();
        List<String> doubts = words.doubts(product);
        return name(product) + " (" + number + (terms.issuer().isBlank() ? "" : ", " + terms.issuer()) + "): Kaufkurs " + AlertText.price(answer.ask(), "EUR") + ", Verkaufskurs "
                + AlertText.price(answer.bid(), "EUR") + ", bewegt sich etwa " + AlertText.number(BigDecimal.valueOf(leverage(answer)).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros())
                + "-mal so stark wie der Basiswert. " + words.story(product) + (doubts.isEmpty() ? " Hält alle Faustregeln ein." : " Dagegen spricht: " + String.join("; ", doubts));
    }

    private static Optional<String> itself(Result result, AnswerText words) {
        return Optional.ofNullable(result.share()).map(share -> (result.request().underlying().isIndex() ? "Der Index selbst: " : "Die Aktie selbst: ") + words.story(share));
    }

    private static String name(FittingProduct product) {
        return ProductNames.brief(product.answer().terms()).whole();
    }

    private String basis(Result result) {
        return "Gerechnet mit dem Modell bei gleicher Schwankung, Gebühren und Spanne abgezogen" + (result.at() == null ? "" : "; Kurse von " + TIME.format(result.at().atZone(ZONE)) + " Uhr") + ".";
    }

    private String title(Instrument instrument) {
        return securities.get().title(instrument);
    }

    private LocalDate today() {
        return LocalDate.now(environment.clock());
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
