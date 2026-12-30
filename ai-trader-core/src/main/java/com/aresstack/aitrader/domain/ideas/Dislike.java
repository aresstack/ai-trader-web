package com.aresstack.aitrader.domain.ideas;

/** Why the user does not want to see an idea. Everything but the first makes similar ideas rarer. */
public enum Dislike {
    NOT_NOW("Passt gerade nicht", "Nur diese Idee verschwindet."),
    COMPANY("Firma interessiert mich nicht", "Zu dieser Firma kommen keine Ideen mehr."),
    SECTOR("Branche interessiert mich nicht", "Ideen aus dieser Branche werden seltener."),
    TOO_RISKY("Zu riskant", "Ideen mit so weitem Stopp werden seltener."),
    KIND("Diese Art von Idee überzeugt mich nicht", "Ideen aus dieser Quelle werden seltener.");

    private final String label;
    private final String effect;

    Dislike(String label, String effect) {
        this.label = label;
        this.effect = effect;
    }

    public String label() {
        return label;
    }

    /** What choosing it does, in one sentence. */
    public String effect() {
        return effect;
    }
}
