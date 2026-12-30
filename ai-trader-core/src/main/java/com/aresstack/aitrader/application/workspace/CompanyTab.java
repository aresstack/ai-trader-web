package com.aresstack.aitrader.application.workspace;

import java.util.Optional;

/**
 * The tabs of the window "Unternehmen", in the order they stand in it. Two of them were windows of their own once;
 * their entries in the menus, shortcuts and tools stay and lead to the tab, see {@link PanelKind#window()}.
 */
public enum CompanyTab {
    /** What the company does, who runs it and who owns it. */
    PROFILE("Profil"),
    /** Profit and loss, balance sheet and ratios over the years. */
    BALANCE("Bilanz"),
    /** What analysts expect of the coming years, and how that changed. */
    FORECAST("Prognose"),
    DIVIDENDS("Dividende"),
    /** Ratings and price targets of the research houses. */
    ANALYSTS("Analysten"),
    /** How the price did over several spans, and the company's figures over the years as lines. */
    FIGURES("Kennzahlen");

    private final String label;

    CompanyTab(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The tab an entry leads to; empty for one that opens a window and no tab of it. */
    public static Optional<CompanyTab> of(PanelKind entry) {
        return switch (entry) {
            case ANALYSTS -> Optional.of(ANALYSTS);
            case FUNDAMENTAL_CHART -> Optional.of(FIGURES);
            default -> Optional.empty();
        };
    }

    /** The entry that leads to this tab; the window itself for a tab without one of its own. */
    public PanelKind entry() {
        return switch (this) {
            case ANALYSTS -> PanelKind.ANALYSTS;
            case FIGURES -> PanelKind.FUNDAMENTAL_CHART;
            default -> PanelKind.COMPANY;
        };
    }
}
