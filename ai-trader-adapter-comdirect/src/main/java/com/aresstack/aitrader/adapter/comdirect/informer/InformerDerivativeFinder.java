package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Comdirect's public warrant and certificate finders. The form is read from the finder page so
 * the filters and their options are the provider's own; a search is executed at the provider
 * as the stateless GET its own result page uses (every parameter in the URL, {@code OFFSET}
 * for the page, {@code SORT}/{@code SORTDIR} for the order), and the result table is read
 * verbatim. No login is involved; the finders are public.
 *
 * <p>The browser stays open between questions, and a result page is read without showing it as long as
 * its table comes that way. Whether it does is noticed with the first pages.
 */
public final class InformerDerivativeFinder implements DerivativeFinderPort, AutoCloseable {
    private static final System.Logger LOG = System.getLogger(InformerDerivativeFinder.class.getName());
    public static final String SOURCE = "Comdirect Informer";
    static final String BASE = "https://www.comdirect.de";
    static final String WARRANT_FINDER = BASE + "/inf/optionsscheine/finder.html";
    static final String CERTIFICATE_FINDER = BASE + "/inf/zertifikate/finder.html";
    static final String TYPE_SWITCH = BASE + "/inf/derivate/selector/selector.html?SUBCATEGORY_APPLICATION=";
    static final String UNDERLYINGS = BASE + "/inf/snippet$lsg.warrant.selector.underlyings.ajax?q=";
    static final int PAGE_SIZE = 20;
    static final String UNDERLYING_ID = "ID_NOTATION_UNDERLYING";
    static final String UNDERLYING_NAME = "UNDERLYING_NAME_SEARCH";
    static final String PRODUCT_TYPE = "SUBCATEGORY_APPLICATION";
    private static final Pattern HITS = Pattern.compile("(ca\\.\\s*)?(\\d{1,3}(?:\\.\\d{3})*|\\d+)\\s*Treffer");
    private static final Pattern NAME_LINE = Pattern.compile("^(.+)\\|(\\d+)$");
    /** Long enough to look at a list and ask again. */
    private static final Duration KEPT = Duration.ofMinutes(3);

    private final KeptBrowser browser;
    /** Result page per finder and product type, learned from the form's action. */
    private final Map<String, String> actions = new HashMap<>();
    private final Map<String, String> formNames = new HashMap<>();
    private volatile Reading reading = Reading.UNKNOWN;

    /** How the provider's hit lists can be read. */
    private enum Reading {
        UNKNOWN,
        /** A list came with the page itself. */
        PLAIN,
        /** A list was there in the browser that the page itself did not have. */
        SHOWN
    }

    public InformerDerivativeFinder(Supplier<BrowserBridge> browsers) {
        this.browser = new KeptBrowser(browsers, KEPT);
    }

    /** A page as the browser shows it. */
    private record Shown(String html, String url) {
        Document document() {
            return Jsoup.parse(html, url);
        }
    }

    private Shown show(String url) {
        return browser.ask(open -> {
            open.navigate(url);
            return new Shown(open.content(), open.currentUrl());
        });
    }

    @Override public void close() {
        browser.close();
    }

    // ── Form ───────────────────────────────────────────────────

    @Override public FinderForm form(FinderKind kind, String productType) {
        String type = productType == null ? "" : productType.strip();
        String url = kind == FinderKind.WARRANTS ? WARRANT_FINDER : type.isEmpty() ? CERTIFICATE_FINDER : TYPE_SWITCH + encode(type);
        Shown page = show(url);
        return form(kind, type, page.document(), page.url());
    }

    /** Read the finder form from its page; the result page and form name are remembered for searches. */
    FinderForm form(FinderKind kind, String requestedType, Document document, String pageUrl) {
        Element form = document.selectFirst("form#FORM");
        if (form == null) form = document.selectFirst("form[name=FORM]");
        if (form == null) throw new IllegalStateException("Die Suchfelder wurden auf der Seite von comdirect nicht gefunden.");
        List<FinderOption> productTypes = new ArrayList<>();
        String productType = requestedType;
        Element typeSelect = form.selectFirst("select[name=" + PRODUCT_TYPE + "]");
        if (typeSelect != null) {
            for (Element option : typeSelect.select("option")) productTypes.add(new FinderOption(option.attr("value"), InformerHtml.text(option)));
            Element selected = typeSelect.selectFirst("option[selected]");
            if (selected != null) productType = selected.attr("value");
        }
        String action = form.absUrl("action").isEmpty() ? form.attr("action") : form.absUrl("action");
        if (!action.startsWith("http")) action = BASE + action;
        Element formName = form.selectFirst("input[name=FORM_NAME]");
        String key = key(kind, productType);
        synchronized (actions) {
            actions.put(key, action);
            if (formName != null) formNames.put(key, formName.attr("value"));
        }
        List<FinderField> fields = new ArrayList<>();
        Set<String> consumed = new java.util.HashSet<>();
        if (formName != null) fields.add(new FinderField("FORM_NAME", "FORM_NAME", FinderField.Type.HIDDEN, List.of(), "", "", formName.attr("value")));
        if (typeSelect != null) fields.add(new FinderField(PRODUCT_TYPE, "Zertifikate-Typ", FinderField.Type.HIDDEN, List.of(), "", "", productType));
        boolean underlyingAdded = false;
        for (Element element : form.select("input, select, textarea")) {
            String name = element.attr("name");
            if (name.isEmpty() || consumed.contains(name)) continue;
            String tag = element.tagName();
            String inputType = element.attr("type").toLowerCase(Locale.ROOT);
            if (name.equals(UNDERLYING_ID) || name.equals(UNDERLYING_NAME)) {
                if (!underlyingAdded) {
                    fields.add(new FinderField(UNDERLYING_ID, "Basiswert", FinderField.Type.UNDERLYING, List.of(), "", group(element), ""));
                    underlyingAdded = true;
                }
                consumed.add(UNDERLYING_ID);
                consumed.add(UNDERLYING_NAME);
                continue;
            }
            if (name.equals("UNDERLYING_TYPE") || name.equals("PRG_T") || name.equals("FORM_NAME") || name.equals(PRODUCT_TYPE)
                    || name.startsWith("date-") || name.equals("CLEAR")) {
                consumed.add(name);
                continue;
            }
            if (tag.equals("select")) {
                if (name.endsWith(FinderField.COMPARATOR)) continue;
                List<FinderOption> options = new ArrayList<>();
                for (Element option : element.select("option")) options.add(new FinderOption(option.attr("value"), InformerHtml.text(option)));
                Element selected = element.selectFirst("option[selected]");
                fields.add(new FinderField(name, label(form, element), FinderField.Type.CHOICE, options, "", group(element),
                        selected == null ? "" : selected.attr("value")));
                consumed.add(name);
                continue;
            }
            switch (inputType) {
                case "hidden" -> {
                    // Provider constants travel with the query; empty ones are nothing to carry.
                    if (!element.attr("value").isBlank()) {
                        fields.add(new FinderField(name, name, FinderField.Type.HIDDEN, List.of(), "", "", element.attr("value")));
                    }
                    consumed.add(name);
                }
                case "radio" -> {
                    List<FinderOption> options = new ArrayList<>();
                    String preset = "";
                    for (Element radio : form.select("input[type=radio][name=" + name + "]")) {
                        options.add(new FinderOption(radio.attr("value"), label(form, radio)));
                        if (radio.hasAttr("checked")) preset = radio.attr("value");
                    }
                    fields.add(new FinderField(name, groupLabel(form, element, name), FinderField.Type.CHOICE, options, "", group(element), preset));
                    consumed.add(name);
                }
                case "checkbox" -> {
                    fields.add(new FinderField(name, label(form, element), FinderField.Type.FLAG, List.of(), "", group(element),
                            element.hasAttr("checked") ? element.attr("value") : ""));
                    consumed.add(name);
                }
                case "submit", "button", "reset", "image" -> consumed.add(name);
                default -> {
                    if (name.endsWith(FinderField.FROM)) {
                        String base = name.substring(0, name.length() - FinderField.FROM.length());
                        String to = base + FinderField.TO;
                        FinderField.Type type = name.endsWith("_CAL" + FinderField.FROM) || base.endsWith("_CAL") ? FinderField.Type.DATE : FinderField.Type.RANGE;
                        fields.add(new FinderField(base, rangeLabel(form, element, base), type, List.of(), "", group(element), ""));
                        consumed.add(name);
                        consumed.add(to);
                    } else if (name.endsWith("_CAL")) {
                        fields.add(new FinderField(name, label(form, element), FinderField.Type.DATE, List.of(), "", group(element), ""));
                        consumed.add(name);
                    } else if (name.endsWith(FinderField.VALUE)
                            && form.selectFirst("select[name=" + name.substring(0, name.length() - FinderField.VALUE.length()) + FinderField.COMPARATOR + "]") != null) {
                        String base = name.substring(0, name.length() - FinderField.VALUE.length());
                        Element comparator = form.selectFirst("select[name=" + base + FinderField.COMPARATOR + "]");
                        List<FinderOption> comparators = new ArrayList<>();
                        for (Element option : comparator.select("option")) comparators.add(new FinderOption(option.attr("value"), InformerHtml.text(option)));
                        Element selected = comparator.selectFirst("option[selected]");
                        String preset = selected != null ? selected.attr("value") : comparators.isEmpty() ? "" : comparators.get(0).value();
                        fields.add(new FinderField(name, label(form, element), FinderField.Type.NUMBER, comparators,
                                unit(element.attr("placeholder")), group(element), preset));
                        consumed.add(name);
                        consumed.add(base + FinderField.COMPARATOR);
                    } else if (!name.endsWith(FinderField.TO)) {
                        fields.add(new FinderField(name, label(form, element), FinderField.Type.TEXT, List.of(), "", group(element), element.attr("value")));
                        consumed.add(name);
                    }
                }
            }
        }
        return new FinderForm(kind, productType, productTypes, fields, Instant.now(), SOURCE, pageUrl);
    }

    private static String key(FinderKind kind, String productType) {
        return kind + "/" + (productType == null ? "" : productType);
    }

    /** Labels for parameters whose page markup carries no usable text; the provider's wording. */
    private static final Map<String, String> KNOWN_LABELS = Map.ofEntries(
            Map.entry("PRESELECTION", "Vorauswahl"),
            Map.entry("PREDEFINED_UNDERLYING", "Vordefinierter Basiswert"),
            Map.entry("STRIKE_ABS", "Basispreis"),
            Map.entry("KNOCK_OUT_ABS", "Knock-Out"),
            Map.entry("CAP_ABS", "Cap"),
            Map.entry("DISCOUNT_ASK_PCT", "Discount"),
            Map.entry("DATE_TIME_MATURITY_FROM", "Restlaufzeit von"),
            Map.entry("DATE_TIME_MATURITY_TO", "Restlaufzeit bis"),
            Map.entry("DATE_TIME_MATURITY_FROM_CAL", "Eigener Zeitraum von"),
            Map.entry("DATE_TIME_MATURITY_TO_CAL", "Eigener Zeitraum bis"),
            Map.entry("STRIKE_DATE_START_FROM", "Nächster Bewertungstermin von"),
            Map.entry("STRIKE_DATE_START_TO", "Nächster Bewertungstermin bis"),
            Map.entry("ID_GROUP_ISSUER", "Emittent"),
            Map.entry("ID_COUNTRY_UNDERLYING", "Region"),
            Map.entry("ID_BRANCH", "Branche"),
            Map.entry("SEARCH_VALUE", "Volltextsuche"),
            Map.entry("ISSUER_ACTION", "Außerbörsliche Aktion"),
            Map.entry("ISSUER_NO_FEE_ACTION", "Börsliche Aktion"),
            Map.entry("MANAGEMENT_FEE", "Management"),
            Map.entry("MANAGEMENT_FEE_PCT", "Managementgebühr"),
            Map.entry("IS_QUANTO", "Währungsgesichert"),
            Map.entry("COUPON", "Kupon"),
            Map.entry("PARTICIPATION_RATE_WIN", "Partizipationsrate"));

    /**
     * The label the provider shows for a control: the text of its own label element (without
     * tooltips and hidden hints), else the row's label, else the provider's parameter name.
     */
    static String label(Element form, Element control) {
        String id = control.attr("id");
        if (!id.isEmpty()) {
            Element labelled = form.selectFirst("label[for=" + id + "]");
            String text = labelText(labelled);
            if (!text.isEmpty()) return text;
        }
        Element wrapping = control.closest("label");
        if (wrapping != null && !labelText(wrapping).isEmpty()) return labelText(wrapping);
        // Without an own label the row's label is ambiguous for "von"/"bis" pairs; the known wording wins.
        if (KNOWN_LABELS.containsKey(control.attr("name"))) return KNOWN_LABELS.get(control.attr("name"));
        String row = rowLabel(control);
        if (!row.isEmpty()) return row;
        return pretty(control.attr("name"));
    }

    /** A label's visible wording: its label span without tooltip layers or visually hidden hints. */
    private static String labelText(Element label) {
        if (label == null) return "";
        Element inner = label.selectFirst(".checkbox__label, .radio-button__label, .form-label__name");
        Element source = inner != null ? inner : label;
        String own = source.ownText().strip();
        if (own.isEmpty()) {
            for (Element child : source.children()) {
                if (child.className().contains("visually-hidden") || child.className().contains("tooltip")) continue;
                own = child.ownText().strip();
                if (!own.isEmpty()) break;
            }
        }
        return clean(own);
    }

    /** The label of the provider's form row the control sits in. */
    private static String rowLabel(Element control) {
        Element row = control.closest(".form-grid__row, tr, fieldset");
        if (row == null) return "";
        Element label = row.selectFirst(".form-label__name, legend, th");
        return label == null ? "" : labelText(label.closest("label") != null ? label.closest("label") : label);
    }

    /** A radio group's heading: the row label rather than the first option's own label. */
    private static String groupLabel(Element form, Element radio, String name) {
        String row = rowLabel(radio);
        if (!row.isEmpty()) return row;
        return KNOWN_LABELS.getOrDefault(name, pretty(name));
    }

    private static String rangeLabel(Element form, Element from, String base) {
        if (KNOWN_LABELS.containsKey(base)) return KNOWN_LABELS.get(base);
        String row = rowLabel(from);
        if (!row.isEmpty()) return row.replaceAll("\\s*(von|bis)$", "").strip();
        return label(form, from).replaceAll("\\s*(von|bis)$", "").strip();
    }

    /** Fields the provider hides behind "Mehr Kriterien" form that group; headings above are the fallback. */
    static String group(Element control) {
        Element cursor = control.parent();
        for (int depth = 0; cursor != null && depth < 14; depth++) {
            String style = cursor.attr("style").replace(" ", "").toLowerCase(Locale.ROOT);
            String classes = cursor.className().toLowerCase(Locale.ROOT);
            if (style.contains("display:none") || classes.contains("togglebutton") || classes.contains("toggle-content")
                    || cursor.id().equals("criteria") || cursor.hasAttr("hidden")) return "Mehr Kriterien";
            cursor = cursor.parent();
        }
        return "";
    }

    private static String unit(String placeholder) {
        if (placeholder == null) return "";
        String lower = placeholder.toLowerCase(Locale.ROOT);
        return lower.contains("%") ? "%" : "";
    }

    private static String clean(String text) {
        return text.replaceAll("\\s*\\*$", "").replaceAll(":$", "").strip();
    }

    private static String pretty(String name) {
        String lower = name.toLowerCase(Locale.ROOT).replace('_', ' ');
        return lower.isEmpty() ? name : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    // ── Search ─────────────────────────────────────────────────

    @Override public FinderResultPage search(FinderQuery query) {
        String key = key(query.kind(), query.productType());
        String action;
        synchronized (actions) {
            action = actions.get(key);
        }
        if (action == null) {
            form(query.kind(), query.productType());
            synchronized (actions) {
                action = actions.get(key);
            }
        }
        String url = url(action, query);
        try {
            Optional<FinderResultPage> read = reading == Reading.SHOWN ? Optional.empty() : read(query, url);
            if (read.isPresent() && !read.get().hits().isEmpty()) reading = Reading.PLAIN;
            // An empty list counts only from pages that are known to carry their lists.
            if (read.isPresent() && reading == Reading.PLAIN) return read.get();
            Shown shown = show(url);
            FinderResultPage page = results(query, shown.document(), shown.url());
            if (reading != Reading.SHOWN && !page.hits().isEmpty()) {
                reading = Reading.SHOWN;
                LOG.log(System.Logger.Level.INFO, "Die Trefferlisten von comdirect kommen nur im Browser an; jede Suche dauert deshalb etwas länger.");
            }
            return page;
        } catch (RuntimeException failure) {
            return new FinderResultPage(query, List.of(), Map.of(), "", List.of(), query.page(), 0, null, Instant.now(), SOURCE, url,
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage().strip());
        }
    }

    /** The result page as the provider sends it, which is much quicker; empty when the list or its prices are missing there. */
    private Optional<FinderResultPage> read(FinderQuery query, String url) {
        try {
            String html = browser.ask(open -> open.fetch(url));
            FinderResultPage page = results(query, Jsoup.parse(html, url), url);
            boolean priced = page.hits().stream().anyMatch(hit -> hit.cell("Brief").matches(".*\\d.*") || hit.cell("Geld").matches(".*\\d.*"));
            return page.failed() || !page.hits().isEmpty() && !priced ? Optional.empty() : Optional.of(page);
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /** The provider's own stateless result URL: every criterion, the page offset and the sort order. */
    String url(String action, FinderQuery query) {
        Map<String, String> parameters = new LinkedHashMap<>();
        String formName;
        synchronized (actions) {
            formName = formNames.get(key(query.kind(), query.productType()));
        }
        if (formName != null) parameters.put("FORM_NAME", formName);
        if (query.kind() == FinderKind.CERTIFICATES && !query.productType().isEmpty()) parameters.put(PRODUCT_TYPE, query.productType());
        query.values().forEach((name, value) -> {
            if (value != null && !value.isBlank()) parameters.put(name, value.strip());
        });
        // Only a filled underlying counts; the provider decides between a free and a predefined one by this switch.
        if (query.kind() == FinderKind.WARRANTS) {
            if (!parameters.getOrDefault(UNDERLYING_ID, "").isEmpty()) parameters.put("UNDERLYING_TYPE", "FREI");
            else if (!parameters.getOrDefault("PREDEFINED_UNDERLYING", "").isEmpty()) parameters.put("UNDERLYING_TYPE", "VORDEFINIERT");
        }
        // A comparator without a number is noise the provider ignores; drop it.
        for (String name : new ArrayList<>(parameters.keySet())) {
            if (name.endsWith(FinderField.COMPARATOR)) {
                String value = name.substring(0, name.length() - FinderField.COMPARATOR.length()) + FinderField.VALUE;
                if (parameters.getOrDefault(value, "").isEmpty()) parameters.remove(name);
            }
        }
        if (!query.sort().isEmpty()) {
            String[] parts = query.sort().split(":", 2);
            parameters.put("SORT", parts[0]);
            parameters.put("SORTDIR", parts.length > 1 && parts[1].toUpperCase(Locale.ROOT).startsWith("DESC") ? "DESCENDING" : "ASCENDING");
        }
        if (query.page() > 1) parameters.put("OFFSET", String.valueOf(query.page() - 1));
        StringBuilder url = new StringBuilder(action).append(action.contains("?") ? "&" : "?");
        boolean first = true;
        for (Map.Entry<String, String> entry : parameters.entrySet()) {
            if (!first) url.append('&');
            first = false;
            url.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return url.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Read the result page: hit count and criteria line, the table rows verbatim, sort keys and paging. */
    static FinderResultPage results(FinderQuery query, Document document, String url) {
        Element table = document.selectFirst("table:has(input[name=SELECTED_VALUE])");
        if (table == null) {
            String text = document.text();
            Matcher hits = HITS.matcher(text);
            String summary = hits.find() ? hits.group() : "";
            Integer count = hits.reset().find() ? Integer.valueOf(hits.group(2).replace(".", "")) : null;
            boolean none = count != null && count == 0 || text.contains("keine Treffer") || text.contains("Keine Treffer");
            return new FinderResultPage(query, List.of(), Map.of(), summary, List.of(), query.page(), 0, count, Instant.now(), SOURCE, url,
                    none ? null : "Die Trefferliste wurde auf der Seite nicht gefunden.");
        }
        List<DerivativeHit> hits = new ArrayList<>();
        Set<String> columns = new LinkedHashSet<>();
        for (Element row : table.select("tbody > tr")) {
            if (row.selectFirst("input[name=SELECTED_VALUE]") == null) continue;
            if (row.className().contains("bg-color--cd-black") || row.text().contains("sponsored by")) continue;
            Map<String, String> cells = new LinkedHashMap<>();
            for (Element cell : row.select("td[data-label]")) {
                String label = cell.attr("data-label").strip();
                if (label.isEmpty() || cell.hasClass("hidden-sm")) continue;
                if (cells.containsKey(label)) continue;
                cells.put(label, InformerHtml.text(cell));
            }
            Element link = row.selectFirst("a[href*=/inf/optionsscheine/], a[href*=/inf/zertifikate/], a[href*=/inf/anleihen/]");
            String href = link == null ? "" : link.absUrl("href").isEmpty() ? BASE + link.attr("href") : link.absUrl("href");
            String isin = cells.getOrDefault("ISIN", "");
            if (isin.isEmpty() && link != null) {
                String last = link.attr("href").replaceAll("[?#].*$", "");
                isin = last.substring(last.lastIndexOf('/') + 1);
            }
            if (!isin.matches("[A-Z]{2}[A-Z0-9]{9}\\d")) isin = isin.matches("[A-Z]{2}[A-Z0-9]{10}") ? isin : "";
            String wkn = cells.getOrDefault("WKN", "");
            if (wkn.isEmpty()) {
                Element checkbox = row.selectFirst("input[name=SELECTED_VALUE]");
                String aria = checkbox == null ? "" : checkbox.attr("aria-label");
                if (aria.matches("[A-Z0-9]{6}")) wkn = aria;
            }
            String name = cells.getOrDefault("Name", cells.getOrDefault("Bezeichnung", ""));
            columns.addAll(cells.keySet());
            hits.add(new DerivativeHit(wkn, isin, name, href, cells));
        }
        Map<String, String> sortKeys = sortKeys(document, table, columns);
        String text = document.text();
        Matcher hitMatcher = HITS.matcher(text);
        Integer total = hitMatcher.find() ? Integer.valueOf(hitMatcher.group(2).replace(".", "")) : null;
        String summary = summary(document, hitMatcher.reset().find() ? hitMatcher.group() : "");
        int pageCount = 0;
        if (total != null) pageCount = (int) Math.ceil(total / (double) PAGE_SIZE);
        for (Element link : document.select(".pagination a[aria-label^=Seite], .pagination span[aria-label^=Seite]")) {
            Matcher number = Pattern.compile("(\\d+)").matcher(link.attr("aria-label"));
            if (number.find()) pageCount = Math.max(pageCount, Integer.parseInt(number.group(1)));
        }
        if (document.selectFirst(".pagination a[aria-label^=Nächste]") != null) pageCount = Math.max(pageCount, query.page() + 1);
        return new FinderResultPage(query, new ArrayList<>(columns), sortKeys, summary, hits, query.page(), pageCount, total, Instant.now(),
                SOURCE, url, null);
    }

    /**
     * Sort keys per column: the header links carry {@code SORT=} in their link plugin, the
     * mobile sort form repeats them as radios with labels. Both are matched to the cell labels.
     */
    private static Map<String, String> sortKeys(Document document, Element table, Set<String> columns) {
        Map<String, String> byLabel = new LinkedHashMap<>();
        for (Element header : table.select("thead a[data-plugin*=SORT=], thead a[href*=SORT=]")) {
            String source = header.attr("data-plugin") + " " + header.attr("href");
            Matcher matcher = Pattern.compile("SORT=([A-Z_0-9]+)").matcher(source);
            if (matcher.find()) byLabel.put(normalise(InformerHtml.text(header)), matcher.group(1));
        }
        for (Element radio : document.select("input[name=SORT]")) {
            if (radio.attr("id").isEmpty()) continue;
            Element label = document.selectFirst("label[for=" + radio.attr("id") + "]");
            if (label != null) byLabel.putIfAbsent(normalise(InformerHtml.text(label)), radio.attr("value"));
        }
        Map<String, String> sortKeys = new LinkedHashMap<>();
        for (String column : columns) {
            String normalised = normalise(column);
            if (normalised.isEmpty()) continue;
            for (Map.Entry<String, String> entry : byLabel.entrySet()) {
                if (entry.getKey().equals(normalised) || entry.getKey().startsWith(normalised) || normalised.startsWith(entry.getKey())) {
                    sortKeys.put(column, entry.getValue());
                    break;
                }
            }
        }
        return sortKeys;
    }

    private static String normalise(String text) {
        return text.toLowerCase(Locale.ROOT).replace("-", "").replace(".", "").replaceAll("[^a-z0-9äöüß]", "");
    }

    /** The criteria line the provider prints above the table, plus its hit count. */
    private static String summary(Document document, String hitText) {
        String best = "";
        for (Element element : document.select("div, p, span, dd, li")) {
            String text = InformerHtml.text(element);
            if (text.length() > 600 || text.length() < 6) continue;
            boolean criteria = text.startsWith("Typ:") || text.startsWith("Ausprägung:") || text.startsWith("Basiswert:")
                    || text.startsWith("Vorauswahl:") || text.contains("| Basiswert:") || text.contains("| Restlaufzeit:") || text.contains("| Fälligkeit:");
            if (criteria && (best.isEmpty() || text.length() < best.length())) best = text;
        }
        if (best.isEmpty()) return hitText;
        return hitText.isEmpty() ? best : hitText + " · " + best;
    }

    // ── Underlyings ────────────────────────────────────────────

    @Override public List<FinderOption> underlyings(FinderKind kind, String text) {
        return underlyings(browser.ask(open -> open.fetch(UNDERLYINGS + encode(text))));
    }

    /** The autocomplete answer: one "Name|ID_NOTATION" per line inside the snippet's CDATA. */
    static List<FinderOption> underlyings(String body) {
        List<FinderOption> options = new ArrayList<>();
        if (body == null) return options;
        String payload = body;
        int start = payload.indexOf("<![CDATA[");
        int end = payload.lastIndexOf("]]>");
        if (start >= 0 && end > start) payload = payload.substring(start + 9, end);
        payload = payload.replaceAll("<[^>]+>", "\n");
        for (String line : payload.split("\\r?\\n")) {
            Matcher matcher = NAME_LINE.matcher(line.strip());
            if (matcher.matches()) options.add(new FinderOption(matcher.group(2), matcher.group(1).strip()));
        }
        return options;
    }

    /** The result page remembered for a product type, for tests and diagnostics. */
    Optional<String> action(FinderKind kind, String productType) {
        synchronized (actions) {
            return Optional.ofNullable(actions.get(key(kind, productType)));
        }
    }
}
