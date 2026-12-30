package com.aresstack.aitrader.adapter.context;

import com.aresstack.aitrader.application.sources.NotCovered;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * What a publisher's robots.txt says about reading a page automatically. The rules for all robots count, and
 * those addressed to this application by name. Without a robots.txt the page is open; when the file cannot
 * be read at all the page counts as closed, because then nobody knows what the publisher wants.
 */
public final class RobotsRules {
    static final String AGENT = "aitrader";

    private record Rule(boolean allow, String path) {
    }

    private record Kept(List<Rule> rules, String failure, long at) {
    }

    private final ContextHttp.Transport transport;
    private final Map<String, Kept> kept = new ConcurrentHashMap<>();
    private final long keepMillis = Duration.ofHours(12).toMillis();

    public RobotsRules(ContextHttp.Transport transport) {
        this.transport = transport;
    }

    /** @throws IllegalStateException with the reason when the publisher excludes the page or cannot be asked */
    public void check(URI page) {
        String origin = page.getScheme() + "://" + page.getAuthority();
        Kept rules = kept.get(origin);
        if (rules == null || System.currentTimeMillis() - rules.at() > keepMillis) {
            rules = load(origin);
            kept.put(origin, rules);
        }
        if (rules.failure() != null) throw new NotCovered(rules.failure());
        String path = (page.getRawPath() == null || page.getRawPath().isEmpty() ? "/" : page.getRawPath())
                + (page.getRawQuery() == null ? "" : "?" + page.getRawQuery());
        if (!allowed(rules.rules(), path)) {
            throw new NotCovered(page.getHost() + " schließt das automatische Lesen dieser Seite aus (robots.txt); "
                    + "es bleibt bei Überschrift und Link");
        }
    }

    private Kept load(String origin) {
        ContextHttp.Response response;
        try {
            response = transport.send(ContextHttp.Request.get(URI.create(origin + "/robots.txt")));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Kept(List.of(), "Abruf abgebrochen", System.currentTimeMillis());
        } catch (Exception failure) {
            return new Kept(List.of(), "Die Regeln des Verlags für automatisches Lesen (robots.txt) sind nicht erreichbar; "
                    + "die Seite wird deshalb nicht gelesen", System.currentTimeMillis());
        }
        if (response.status() == 404 || response.status() == 410) return new Kept(List.of(), null, System.currentTimeMillis());
        if (response.status() != 200) {
            return new Kept(List.of(), "Der Verlag gibt seine Regeln für automatisches Lesen nicht heraus (Status "
                    + response.status() + "); die Seite wird deshalb nicht gelesen", System.currentTimeMillis());
        }
        return new Kept(parse(response.body()), null, System.currentTimeMillis());
    }

    /** The rules of the groups for all robots and for this application. */
    static List<Rule> parse(String text) {
        List<Rule> general = new ArrayList<>();
        List<Rule> own = new ArrayList<>();
        boolean inGeneral = false;
        boolean inOwn = false;
        boolean agents = false;
        for (String raw : text.split("\\R")) {
            String line = raw.contains("#") ? raw.substring(0, raw.indexOf('#')) : raw;
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String field = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).strip();
            if (field.equals("user-agent")) {
                // Consecutive user-agent lines name one group; the first rule line ends the naming.
                if (!agents) {
                    inGeneral = false;
                    inOwn = false;
                }
                agents = true;
                if (value.equals("*")) inGeneral = true;
                else if (value.toLowerCase(Locale.ROOT).contains(AGENT)) inOwn = true;
            } else if (field.equals("allow") || field.equals("disallow")) {
                agents = false;
                if (value.isEmpty()) continue;
                Rule rule = new Rule(field.equals("allow"), value);
                if (inGeneral) general.add(rule);
                if (inOwn) own.add(rule);
            } else {
                agents = false;
            }
        }
        // A group addressed to this application replaces the general one, as the convention says.
        return own.isEmpty() ? general : own;
    }

    /** The longest matching rule decides; with equal length the permission wins. */
    static boolean allowed(List<Rule> rules, String path) {
        Rule best = null;
        for (Rule rule : rules) {
            if (!matches(rule.path(), path)) continue;
            if (best == null || rule.path().length() > best.path().length()
                    || rule.path().length() == best.path().length() && rule.allow()) best = rule;
        }
        return best == null || best.allow();
    }

    private static boolean matches(String pattern, String path) {
        boolean anchored = pattern.endsWith("$");
        String body = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;
        StringBuilder regex = new StringBuilder();
        for (String part : body.split("\\*", -1)) {
            if (regex.length() > 0) regex.append(".*");
            regex.append(Pattern.quote(part));
        }
        return Pattern.compile(regex + (anchored ? "" : ".*"), Pattern.DOTALL).matcher(path).matches();
    }
}
