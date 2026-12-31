package com.aresstack.aitrader.application.briefing;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The cards of the page "Aktie auf einen Blick" below its head. The order here is the order a new
 * user sees; the questions are the ones a private investor asks about a security he does not know.
 */
public enum BriefingCard {
    /** What the product is and how it stands: a derivative without its underlying says nothing. */
    PRODUCT("Zustand des Produkts", EnumSet.of(SecurityForm.DERIVATIVE)),
    FUND("Inhalt und Kosten", EnumSet.of(SecurityForm.FUND)),
    REASON("Warum bewegt sie sich?", EnumSet.of(SecurityForm.STOCK, SecurityForm.INDEX, SecurityForm.FUND, SecurityForm.DERIVATIVE, SecurityForm.OTHER)),
    MOVERS("Gewinner und Verlierer", EnumSet.of(SecurityForm.INDEX)),
    MEMBERS("Zusammensetzung", EnumSet.of(SecurityForm.INDEX)),
    VALUATION("Teuer oder günstig?", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    BUSINESS("Läuft das Geschäft?", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    AHEAD("Was steht an?", EnumSet.of(SecurityForm.STOCK, SecurityForm.INDEX, SecurityForm.DERIVATIVE)),
    OPINIONS("Was sagen andere?", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    NEWS("Nachrichten", EnumSet.allOf(SecurityForm.class)),
    WORLD("Weltlage", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    STRENGTHS("Stärken und Schwächen", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    PEERS("Ähnliche Werte", EnumSet.of(SecurityForm.STOCK, SecurityForm.DERIVATIVE)),
    POSITION("Meine Position", EnumSet.allOf(SecurityForm.class)),
    NOTES("Notizen", EnumSet.allOf(SecurityForm.class));

    private final String title;
    private final Set<SecurityForm> forms;

    BriefingCard(String title, Set<SecurityForm> forms) {
        this.title = title;
        this.forms = forms;
    }

    /** The heading in its general form, used in menus. */
    public String title() {
        return title;
    }

    /** The heading as it stands on the page of this kind of security. */
    public String title(SecurityForm form) {
        return this == REASON && form != null ? "Warum bewegt " + form.pronoun() + " sich?" : title;
    }

    /** Whether the question makes sense for this kind of security. */
    public boolean suits(SecurityForm form) {
        return forms.contains(form);
    }

    /**
     * The same for one security: behind a warrant on an index there is no business to ask about, and as long as nobody
     * knows what a product is on, only the product itself can be shown.
     */
    public boolean suits(Subject subject) {
        if (!suits(subject.form())) return false;
        if (subject.form() != SecurityForm.DERIVATIVE || this == PRODUCT || this == POSITION || this == NOTES) return true;
        return subject.company() != null && (!subject.company().isIndex() || suits(SecurityForm.INDEX));
    }

    public static List<BriefingCard> of(Subject subject) {
        return Arrays.stream(values()).filter(card -> card.suits(subject)).toList();
    }

    public static Optional<BriefingCard> named(String name) {
        return Arrays.stream(values()).filter(card -> card.name().equalsIgnoreCase(name == null ? "" : name.strip())).findFirst();
    }
}
