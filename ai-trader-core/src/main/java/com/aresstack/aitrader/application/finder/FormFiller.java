package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;
import com.aresstack.aitrader.domain.finder.FinderQuery;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills a provider's finder form by what its fields mean. The names of most fields of the certificate forms
 * are not documented, so a field is looked up by its known name first and by its label second. What a form
 * does not have is left out, and the search answers with more products than asked for.
 */
final class FormFiller {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** The number of products an issuer has, e.g. "BNP Paribas (190713)". */
    private static final Pattern COUNT = Pattern.compile("\\s*\\([\\d.]+\\)\\s*$");
    private static final Pattern MONTHS = Pattern.compile("(\\d+)\\s*(monat|jahr)", Pattern.CASE_INSENSITIVE);
    private static final String ISSUER = "ID_GROUP_ISSUER";

    private final FinderForm form;
    private final Map<String, String> values = new LinkedHashMap<>();

    /** Starts with what the untouched form sends: the provider's constants and the preselected choices. */
    FormFiller(FinderForm form) {
        this.form = form;
        for (FinderField field : form.fields()) {
            switch (field.type()) {
                case HIDDEN -> put(field.name(), field.preset());
                case CHOICE, MULTI_CHOICE -> put(field.name(), !field.preset().isBlank() || field.options().isEmpty() ? field.preset() : field.options().getFirst().value());
                case FLAG -> put(field.name(), field.preset().isBlank() ? "" : "true");
                default -> { }
            }
        }
    }

    private void put(String name, String value) {
        if (value == null || value.isBlank()) values.remove(name); else values.put(name, value);
    }

    boolean underlying(FinderOption option) {
        Optional<FinderField> field = form.underlyingField();
        field.ifPresent(found -> {
            put(found.name(), option.value());
            put("UNDERLYING_NAME_SEARCH", option.label());
        });
        return field.isPresent();
    }

    /** Limits a level; {@code null} leaves a side open. */
    boolean range(String name, List<String> labels, Double from, Double to) {
        Optional<FinderField> field = field(name, labels, FinderField.Type.RANGE);
        field.ifPresent(found -> {
            put(found.name() + FinderField.FROM, from == null ? "" : number(from));
            put(found.name() + FinderField.TO, to == null ? "" : number(to));
        });
        return field.isPresent();
    }

    /** Chooses the first option of the field that satisfies the condition. */
    boolean choose(String name, List<String> labels, Predicate<FinderOption> wanted) {
        Optional<FinderField> field = field(name, labels, FinderField.Type.CHOICE);
        Optional<FinderOption> option = field.stream().flatMap(found -> found.options().stream()).filter(wanted).findFirst();
        option.ifPresent(found -> put(field.orElseThrow().name(), found.value()));
        return option.isPresent();
    }

    /** Chooses an option whose value or label holds all the words, in whatever field it is. */
    boolean chooseAnywhere(String... words) {
        for (FinderField field : form.fields()) {
            if (field.type() != FinderField.Type.CHOICE && field.type() != FinderField.Type.MULTI_CHOICE) continue;
            for (FinderOption option : field.options()) {
                if (!says(option, words)) continue;
                put(field.name(), option.value());
                return true;
            }
        }
        return false;
    }

    static boolean says(FinderOption option, String... words) {
        String text = (option.value() + " " + option.label()).toLowerCase(Locale.ROOT).replace('_', ' ');
        for (String word : words) if (!text.contains(word)) return false;
        return !option.value().isBlank();
    }

    /** Searches the products' names. */
    boolean text(String text) {
        Optional<FinderField> field = field("SEARCH_VALUE", List.of("volltext"), FinderField.Type.TEXT);
        field.ifPresent(found -> put(found.name(), text));
        return field.isPresent();
    }

    /** Limits the last day; without a last day products without an end are found too. */
    void maturity(LocalDate today, LocalDate from, LocalDate to) {
        if (from != null) limit("DATE_TIME_MATURITY_FROM", List.of("restlaufzeit von", "fälligkeit von"), today, from, false);
        if (to != null) limit("DATE_TIME_MATURITY_TO", List.of("restlaufzeit bis", "fälligkeit bis"), today, to, true);
    }

    private void limit(String name, List<String> labels, LocalDate today, LocalDate day, boolean last) {
        Optional<FinderField> choice = field(name, labels, FinderField.Type.CHOICE);
        if (choice.isEmpty()) return;
        Optional<FinderField> date = form.field(choice.get().name() + "_CAL").filter(field -> field.type() == FinderField.Type.DATE);
        Optional<FinderOption> own = choice.get().options().stream().filter(option -> says(option, "choose") || says(option, "eigener")).findFirst();
        if (date.isPresent() && own.isPresent()) {
            put(choice.get().name(), own.get().value());
            put(date.get().name(), DAY.format(day));
            return;
        }
        // Without a field for a day, the closest span the provider offers that does not cut anything off.
        long wanted = ChronoUnit.DAYS.between(today, day);
        FinderOption best = null;
        long bestDays = 0;
        for (FinderOption option : choice.get().options()) {
            Matcher span = MONTHS.matcher(option.label());
            if (!span.find()) continue;
            long days = Math.round(Integer.parseInt(span.group(1)) * (span.group(2).toLowerCase(Locale.ROOT).startsWith("jahr") ? 365.25 : 30.4));
            if (last ? days < wanted : days > wanted) continue;
            if (best == null || (last ? days < bestDays : days > bestDays)) {
                best = option;
                bestDays = days;
            }
        }
        if (best != null) put(choice.get().name(), best.value());
    }

    /**
     * Limits the search to an issuer; false when the issuer has no products of this kind.
     *
     * @param issuer the issuer's name or the provider's own key for it
     */
    boolean issuer(String issuer) {
        if (issuer == null || issuer.isBlank()) return true;
        String wanted = issuer.strip().toLowerCase(Locale.ROOT);
        return choose(ISSUER, List.of("emittent"), option -> {
            String offered = issuerName(option.label()).toLowerCase(Locale.ROOT);
            return !option.value().isBlank()
                    && (option.value().equals(issuer.strip()) || offered.equals(wanted) || offered.startsWith(wanted + " ") || wanted.startsWith(offered + " "));
        });
    }

    /** The issuers the form offers, without the numbers of products behind their names, by the provider's keys. */
    Map<String, String> issuers() {
        Map<String, String> issuers = new LinkedHashMap<>();
        field(ISSUER, List.of("emittent"), FinderField.Type.CHOICE).stream().flatMap(field -> field.options().stream())
                .filter(option -> !option.value().isBlank() && !issuerName(option.label()).isBlank())
                .forEach(option -> issuers.put(option.value(), issuerName(option.label())));
        return issuers;
    }

    static String issuerName(String label) {
        return COUNT.matcher(label).replaceFirst("").strip();
    }

    /** By the known name; otherwise by a label that contains one of the words. */
    private Optional<FinderField> field(String name, List<String> labels, FinderField.Type type) {
        Optional<FinderField> known = form.field(name).filter(field -> field.type() == type);
        if (known.isPresent()) return known;
        return form.fields().stream().filter(field -> field.type() == type)
                .filter(field -> labels.stream().anyMatch(field.label().toLowerCase(Locale.ROOT)::contains)).findFirst();
    }

    FinderQuery query(String sort) {
        return new FinderQuery(form.kind(), form.productType(), values, 1, sort);
    }

    /** A number as it is typed in Germany. */
    static String number(double value) {
        int digits = value >= 1000 ? 0 : value >= 10 ? 2 : 4;
        return new BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
