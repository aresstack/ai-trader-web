package com.aresstack.aitrader.adapter.comdirect.informer;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A filter of an Informer page, filled in by the words the visitor reads next to its fields. Only those words are known
 * for sure; the names of the fields and their values are taken from the page. The hit list behind such a form is an
 * ordinary page whose address carries the choices.
 */
public final class InformerForm {
    private enum Kind { HIDDEN, RADIO, CHECK, OPTION, TEXT }

    /**
     * One thing that can be chosen: a button, a box, an entry of a list, or a field to write into.
     *
     * @param label what stands next to it; for a text field its name and its hint
     * @param set   chosen on the page as it came
     */
    private record Choice(Kind kind, String field, String value, String label, boolean set) {
        Choice with(boolean chosen) {
            return new Choice(kind, field, value, label, chosen);
        }

        Choice holding(String text) {
            return new Choice(kind, field, text, label, !text.isBlank());
        }
    }

    private final String action;
    private final List<Choice> choices;
    private final List<String> missing;

    private InformerForm(String action, List<Choice> choices, List<String> missing) {
        this.action = action;
        this.choices = List.copyOf(choices);
        this.missing = List.copyOf(missing);
    }

    /** The form of a page that has a field, a box or an entry with this label; empty when no form has. */
    public static Optional<InformerForm> on(InformerPages.Page page, String label) {
        Document document = Jsoup.parse(page.body(), page.address() == null ? "" : page.address().toString());
        for (Element element : document.select("form")) {
            InformerForm form = read(element);
            if (form.choices.stream().anyMatch(choice -> same(choice.label(), label))) return Optional.of(form);
        }
        return Optional.empty();
    }

    private static InformerForm read(Element form) {
        String action = form.absUrl("action").isEmpty() ? form.baseUri() : form.absUrl("action");
        List<Choice> choices = new ArrayList<>();
        for (Element control : form.select("input, select, textarea")) {
            String name = control.attr("name");
            // The provider's own bookkeeping, and the calendar layers of its date fields.
            if (name.isEmpty() || name.equals("PRG_T") || name.equals("CLEAR") || name.startsWith("date-")) continue;
            String type = control.tagName().equals("select") ? "select" : control.attr("type").toLowerCase(Locale.ROOT);
            switch (type) {
                case "submit", "button", "reset", "image" -> { }
                case "hidden" -> choices.add(new Choice(Kind.HIDDEN, name, control.attr("value"), "", !control.attr("value").isBlank()));
                case "radio" -> choices.add(new Choice(Kind.RADIO, name, control.attr("value"), label(form, control), control.hasAttr("checked")));
                case "checkbox" -> choices.add(new Choice(Kind.CHECK, name, control.hasAttr("value") ? control.attr("value") : "on", label(form, control), control.hasAttr("checked")));
                case "select" -> {
                    List<Element> options = control.select("option");
                    boolean chosen = options.stream().anyMatch(option -> option.hasAttr("selected"));
                    for (Element option : options) {
                        boolean set = chosen ? option.hasAttr("selected") : option == options.get(0);
                        choices.add(new Choice(Kind.OPTION, name, option.hasAttr("value") ? option.attr("value") : option.text(), option.text().strip(), set));
                    }
                }
                default -> choices.add(new Choice(Kind.TEXT, name, control.attr("value"), (label(form, control) + " " + control.attr("placeholder")).strip(),
                        !control.attr("value").isBlank()));
            }
        }
        return new InformerForm(action, choices, List.of());
    }

    /** What stands next to a control: its own label, else the one around it, else the text of its row; without tooltips and hidden hints. */
    private static String label(Element form, Element control) {
        Element label = control.id().isEmpty() ? null : form.getElementsByAttributeValue("for", control.id()).first();
        if (label == null) label = control.closest("label");
        if (label == null) {
            Element row = control.closest(".form-grid__row, fieldset, tr");
            label = row == null ? null : row.selectFirst(".form-label__name, legend, th");
        }
        if (label == null) return "";
        Element copy = label.clone();
        copy.select("[class*=tooltip], [class*=visually-hidden]").remove();
        return copy.text().strip().replaceAll("[\\s:*]+$", "");
    }

    private static boolean same(String one, String other) {
        return one.equalsIgnoreCase(other);
    }

    // --- Filling in ------------------------------------------------------------------------------

    /** Chooses the button or the entry of a list with one of these labels; the first that exists counts. */
    public InformerForm pick(String... labels) {
        for (String label : labels) {
            Choice wanted = choices.stream().filter(choice -> (choice.kind() == Kind.RADIO || choice.kind() == Kind.OPTION) && same(choice.label(), label)).findFirst().orElse(null);
            if (wanted == null) continue;
            return with(choices.stream().map(choice -> choice.kind() == wanted.kind() && choice.field().equals(wanted.field()) ? choice.with(choice == wanted) : choice).toList());
        }
        return without(String.join(" / ", labels));
    }

    /** Ticks the boxes with these labels and no other box; every one of them has to be there. */
    public InformerForm tick(Collection<String> labels) {
        InformerForm form = this;
        for (String label : labels) {
            if (choices.stream().noneMatch(choice -> choice.kind() == Kind.CHECK && same(choice.label(), label))) form = form.without(label);
        }
        return form.with(choices.stream().map(choice -> choice.kind() == Kind.CHECK ? choice.with(labels.stream().anyMatch(label -> same(choice.label(), label))) : choice).toList());
    }

    /** Writes into the only field whose name or hint contains this word. */
    public InformerForm write(String word, String text) {
        List<Choice> fields = choices.stream().filter(choice -> choice.kind() == Kind.TEXT && choice.label().toLowerCase(Locale.GERMAN).contains(word.toLowerCase(Locale.GERMAN))).toList();
        if (fields.size() != 1) return without(word);
        return with(choices.stream().map(choice -> choice == fields.get(0) ? choice.holding(text) : choice).toList());
    }

    private InformerForm with(List<Choice> changed) {
        return new InformerForm(action, changed, missing);
    }

    private InformerForm without(String label) {
        List<String> more = new ArrayList<>(missing);
        more.add(label);
        return new InformerForm(action, choices, more);
    }

    /** Labels that were asked for and that the page does not have. */
    public List<String> missing() {
        return missing;
    }

    /** Address of a page of the hit list for what is filled in; pages count from 0. */
    public URI address(int page) {
        StringBuilder address = new StringBuilder(action);
        char joint = action.contains("?") ? '&' : '?';
        for (Choice choice : choices) {
            if (!choice.set()) continue;
            address.append(joint).append(encoded(choice.field())).append('=').append(encoded(choice.value()));
            joint = '&';
        }
        if (page > 0) address.append(joint).append("OFFSET=").append(page);
        return URI.create(address.toString());
    }

    private static String encoded(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /** What the form offers in one line, for the log: a page that has changed can be understood from it afterwards. */
    public String describe() {
        List<String> parts = new ArrayList<>();
        Set<String> lists = new HashSet<>();
        for (Choice choice : choices) {
            if (choice.kind() == Kind.OPTION && !lists.add(choice.field())) continue;
            String text = choice.kind().name().toLowerCase(Locale.ROOT) + " " + choice.field() + "=" + choice.value() + " „" + choice.label() + "“" + (choice.set() ? " gewählt" : "");
            if (choice.kind() == Kind.OPTION) {
                text = "list " + choice.field() + " mit " + choices.stream().filter(other -> other.kind() == Kind.OPTION && other.field().equals(choice.field())).count() + " Einträgen";
            }
            parts.add(text);
        }
        return action + ": " + parts.stream().collect(Collectors.joining(", "));
    }
}
