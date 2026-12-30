package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.domain.finder.FinderField;
import com.aresstack.aitrader.domain.finder.FinderForm;
import com.aresstack.aitrader.domain.finder.FinderOption;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The issuers in a provider's form. He knows them by keys of his own and writes the number of their products behind
 * the names, so a name from elsewhere is looked up here.
 */
public final class FormIssuers {
    private static final String NAME = "ID_GROUP_ISSUER";
    /** The number of products an issuer has, e.g. "BNP Paribas (190713)". */
    private static final Pattern COUNT = Pattern.compile("\\s*\\([\\d.]+\\)\\s*$");

    private FormIssuers() {
    }

    /** The field that limits a search to one issuer, if the form has one. */
    public static Optional<FinderField> field(FinderForm form) {
        return FormFiller.field(form, NAME, List.of("emittent"), FinderField.Type.CHOICE);
    }

    /**
     * The entry for an issuer; empty when he has no products of this kind.
     *
     * @param issuer his name or the provider's own key for him
     */
    public static Optional<FinderOption> option(FinderForm form, String issuer) {
        String wanted = issuer.strip().toLowerCase(Locale.ROOT);
        return wanted.isEmpty() ? Optional.empty() : options(form).stream().filter(option -> {
            String offered = name(option).toLowerCase(Locale.ROOT);
            return option.value().equals(issuer.strip()) || offered.equals(wanted) || offered.startsWith(wanted + " ") || wanted.startsWith(offered + " ");
        }).findFirst();
    }

    private static List<FinderOption> options(FinderForm form) {
        return field(form).map(FinderField::options).orElse(List.of()).stream().filter(option -> !option.value().isBlank() && !name(option).isBlank()).toList();
    }

    /** The names of all issuers by the provider's keys. */
    static Map<String, String> names(FinderForm form) {
        Map<String, String> names = new LinkedHashMap<>();
        options(form).forEach(option -> names.put(option.value(), name(option)));
        return names;
    }

    /** What an entry is called without the number of products behind it. */
    public static String name(FinderOption option) {
        return COUNT.matcher(option.label()).replaceFirst("").strip();
    }
}
