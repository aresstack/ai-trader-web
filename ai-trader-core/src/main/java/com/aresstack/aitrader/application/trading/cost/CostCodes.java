package com.aresstack.aitrader.application.trading.cost;

/** Finding codes of the cost package, next to the shared ones in {@code Finding.Codes}. */
public final class CostCodes {
    /** The rule ends soon; an order open beyond that day may be charged differently. */
    public static final String TARIFF_ENDS = "COST_TARIFF_ENDS";
    /** Nobody checked the rule against its source yet. */
    public static final String RULE_UNCHECKED = "COST_RULE_UNCHECKED";
    /** A further execution of one order, charged by the tariff's partial-fill rule. */
    public static final String PARTIAL_FILL = "COST_PARTIAL_FILL";
    /** The volume meets the threshold but not the voluntary safety buffer on top. */
    public static final String SAFETY_BUFFER = "COST_SAFETY_BUFFER";
    /** The wanted result is missed; the message states the gap in euros. */
    public static final String TARGET_MISSED = "COST_TARGET_MISSED";
    /** The limit is not a valid price of the grid; it is reported and left as entered. */
    public static final String LIMIT_OFF_GRID = "COST_LIMIT_OFF_GRID";
    public static final String LIMIT_INVALID = "COST_LIMIT_INVALID";
    /** The budget does not buy the minimum quantity. */
    public static final String BUDGET_TOO_SMALL = "COST_BUDGET_TOO_SMALL";
    /** The draft exceeds the guide value per plan. */
    public static final String PLAN_STAKE = "COST_PLAN_STAKE";
    /** Break-even before fees, given when the fee is unknown. */
    public static final String BREAK_EVEN_GROSS = "COST_BREAK_EVEN_GROSS";
    /** No price covers the costs. */
    public static final String NO_BREAK_EVEN = "COST_NO_BREAK_EVEN";

    private CostCodes() {
    }
}
