package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Decide which order forms the ticket offers and check a draft against a venue's capabilities.
 *
 * <p>Purely local: nothing is sent to the broker. When the capabilities are unknown, only the
 * basic types are offered, marked as unconfirmed, and every extended form is rejected with an
 * honest finding instead of being guessed.
 */
public final class OrderFormRules {
    private static final List<OrderDraft.Type> BASIC = Arrays.stream(OrderDraft.Type.values())
            .filter(OrderDraft.Type::basic).toList();

    public enum Violation {
        CAPABILITIES_UNKNOWN,
        TYPE_NOT_SUPPORTED,
        VALIDITY_NOT_SUPPORTED,
        RESTRICTION_NOT_SUPPORTED,
        TRAILING_UNIT_NOT_SUPPORTED,
        TRAILING_OFFSET_OUT_OF_RANGE,
        TRAILING_OFFSET_OFF_STEP,
        BELOW_MINIMUM_QUANTITY,
        QUANTITY_OFF_STEP,
        LIMIT_OFF_TICK,
        STOP_OFF_TICK,
        FOLLOW_UP_NOT_SUPPORTED,
        FOLLOW_UP_OTHER_VENUE
    }

    /** One violation; {@code followUp} marks findings that concern the follow-up order. */
    public record Finding(Violation violation, boolean followUp) {
        public Finding {
            Objects.requireNonNull(violation, "violation");
        }
    }

    /**
     * What the ticket should offer. {@code confirmed} is false when the venue's capabilities are
     * unknown; the offered basic types are then the previous unrestricted behaviour, not a fact.
     */
    public record Options(List<OrderDraft.Type> types, List<OrderDraft.Validity> validities,
                          List<OrderDraft.Restriction> restrictions, List<TrailingOffset.Unit> trailingUnits,
                          boolean followUp, boolean confirmed, OrderCapabilities.Source source, String note) {
        public Options {
            types = List.copyOf(types);
            validities = List.copyOf(validities);
            restrictions = List.copyOf(restrictions);
            trailingUnits = List.copyOf(trailingUnits);
            note = note == null ? "" : note;
        }

        public boolean offers(OrderDraft.Type type) { return types.contains(type); }
    }

    public Options options(OrderCapabilities capabilities) {
        Objects.requireNonNull(capabilities, "capabilities");
        if (!capabilities.known()) {
            return new Options(BASIC, List.of(OrderDraft.Validity.GOOD_TILL_DATE), List.of(OrderDraft.Restriction.NONE),
                    List.of(), false, false, capabilities.source(), capabilities.note());
        }
        List<OrderDraft.Type> types = Arrays.stream(OrderDraft.Type.values()).filter(capabilities::supports).toList();
        List<OrderDraft.Validity> validities = Arrays.stream(OrderDraft.Validity.values())
                .filter(capabilities::supports).toList();
        List<OrderDraft.Restriction> restrictions = Arrays.stream(OrderDraft.Restriction.values())
                .filter(capabilities::supports).toList();
        List<TrailingOffset.Unit> units = capabilities.supports(OrderDraft.Type.TRAILING_STOP)
                ? Arrays.stream(TrailingOffset.Unit.values()).filter(capabilities::supports).toList() : List.of();
        boolean followUp = capabilities.followUpOrders() && types.stream().anyMatch(OrderDraft.Type::basic);
        return new Options(types, validities, restrictions, units, followUp, true, capabilities.source(),
                capabilities.note());
    }

    public List<Finding> validate(OrderDraft draft, OrderCapabilities capabilities) {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(capabilities, "capabilities");
        List<Finding> findings = new ArrayList<>();
        check(draft, capabilities, false, findings);
        OrderDraft followUp = draft.followUp();
        if (followUp != null) {
            if (capabilities.known() && !capabilities.followUpOrders()) {
                findings.add(new Finding(Violation.FOLLOW_UP_NOT_SUPPORTED, true));
            }
            if (!followUp.listing().id().equals(draft.listing().id())) {
                findings.add(new Finding(Violation.FOLLOW_UP_OTHER_VENUE, true));
            } else {
                check(followUp, capabilities, true, findings);
            }
        }
        return findings.stream().distinct().toList();
    }

    private static void check(OrderDraft draft, OrderCapabilities capabilities, boolean followUp, List<Finding> findings) {
        if (!capabilities.known()) {
            if (usesExtendedForm(draft) || followUp) findings.add(new Finding(Violation.CAPABILITIES_UNKNOWN, followUp));
            return;
        }
        if (!capabilities.supports(draft.type())) findings.add(new Finding(Violation.TYPE_NOT_SUPPORTED, followUp));
        if (draft.validity() != null && !capabilities.supports(draft.validity())) {
            findings.add(new Finding(Violation.VALIDITY_NOT_SUPPORTED, followUp));
        }
        if (!capabilities.supports(draft.restriction())) {
            findings.add(new Finding(Violation.RESTRICTION_NOT_SUPPORTED, followUp));
        }
        checkQuantity(draft.quantity(), capabilities, followUp, findings);
        if (draft.limit() != null && offTick(draft.limit(), capabilities)) {
            findings.add(new Finding(Violation.LIMIT_OFF_TICK, followUp));
        }
        if (draft.stop() != null && offTick(draft.stop(), capabilities)) {
            findings.add(new Finding(Violation.STOP_OFF_TICK, followUp));
        }
        if (draft.trailingOffset() != null) checkTrailing(draft.trailingOffset(), capabilities, followUp, findings);
    }

    /** Anything the ticket did not offer before venue capabilities were modelled. */
    private static boolean usesExtendedForm(OrderDraft draft) {
        return !draft.type().basic()
                || (draft.validity() != null && draft.validity() != OrderDraft.Validity.GOOD_TILL_DATE)
                || draft.restriction() != OrderDraft.Restriction.NONE
                || draft.followUp() != null;
    }

    private static void checkQuantity(BigDecimal quantity, OrderCapabilities capabilities, boolean followUp,
                                      List<Finding> findings) {
        if (capabilities.minimumQuantity() != null && quantity.compareTo(capabilities.minimumQuantity()) < 0) {
            findings.add(new Finding(Violation.BELOW_MINIMUM_QUANTITY, followUp));
        }
        if (capabilities.quantityStep() != null && !multipleOf(quantity, capabilities.quantityStep())) {
            findings.add(new Finding(Violation.QUANTITY_OFF_STEP, followUp));
        }
    }

    private static boolean offTick(BigDecimal price, OrderCapabilities capabilities) {
        Optional<BigDecimal> tick = capabilities.tickAt(price);
        return tick.isPresent() && !multipleOf(price, tick.get());
    }

    private static void checkTrailing(TrailingOffset offset, OrderCapabilities capabilities, boolean followUp,
                                      List<Finding> findings) {
        Optional<OrderCapabilities.TrailingLimits> limits = capabilities.trailingLimits(offset.unit());
        if (limits.isEmpty()) {
            findings.add(new Finding(Violation.TRAILING_UNIT_NOT_SUPPORTED, followUp));
            return;
        }
        OrderCapabilities.TrailingLimits range = limits.get();
        boolean below = range.minimum() != null && offset.amount().compareTo(range.minimum()) < 0;
        boolean above = range.maximum() != null && offset.amount().compareTo(range.maximum()) > 0;
        if (below || above) findings.add(new Finding(Violation.TRAILING_OFFSET_OUT_OF_RANGE, followUp));
        if (range.step() != null && !multipleOf(offset.amount(), range.step())) {
            findings.add(new Finding(Violation.TRAILING_OFFSET_OFF_STEP, followUp));
        }
    }

    private static boolean multipleOf(BigDecimal value, BigDecimal step) {
        return value.remainder(step).signum() == 0;
    }
}
