package com.aresstack.aitrader.domain.trading.derivative;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Contract terms only certificates have, as far as they are known. A term the source did not state
 * is {@code null}. Levels are in the currency of the underlying, the nominal in the currency the
 * product pays in, shares and rates are fractions (1 is 100 %).
 *
 * @param bonusLevel      level a bonus certificate pays at least while its barrier holds
 * @param participation   share in the gains, e.g. 1.5
 * @param factor          constant daily leverage of a factor product, e.g. 5; never negative
 * @param nominal         face value per piece; 100 for a product quoted in percent
 * @param coupon          interest per year
 * @param protection      share of the nominal that is paid back in any case
 * @param redemptionLevel level at which an express certificate pays back early; the strike when unknown
 * @param startDay        first day of the term, from which the yield of an express certificate counts
 * @param observationDays days an express certificate may pay back early, oldest first, without the last valuation day
 * @param barrierTouched  whether the barrier was touched before; {@code null} when the source does not say
 * @param barrierAtEnd    whether only the price on the valuation day counts against the barrier
 */
public record CertificateTerms(BigDecimal bonusLevel, BigDecimal participation, BigDecimal factor, BigDecimal nominal,
                               BigDecimal coupon, BigDecimal protection, BigDecimal redemptionLevel, LocalDate startDay,
                               List<LocalDate> observationDays, Boolean barrierTouched, boolean barrierAtEnd) {
    public static final CertificateTerms NONE = new CertificateTerms(null, null, null, null, null, null, null, null, null, null, false);

    public CertificateTerms {
        observationDays = observationDays == null ? List.of() : observationDays.stream().sorted().toList();
    }

    public CertificateTerms withBonusLevel(BigDecimal value) {
        return new CertificateTerms(value, participation, factor, nominal, coupon, protection, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withParticipation(BigDecimal value) {
        return new CertificateTerms(bonusLevel, value, factor, nominal, coupon, protection, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withFactor(BigDecimal value) {
        return new CertificateTerms(bonusLevel, participation, value == null ? null : value.abs(), nominal, coupon, protection, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withNominal(BigDecimal value) {
        return new CertificateTerms(bonusLevel, participation, factor, value, coupon, protection, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withCoupon(BigDecimal value) {
        return new CertificateTerms(bonusLevel, participation, factor, nominal, value, protection, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withProtection(BigDecimal value) {
        return new CertificateTerms(bonusLevel, participation, factor, nominal, coupon, value, redemptionLevel, startDay, observationDays, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withRedemption(BigDecimal level, LocalDate start, List<LocalDate> days) {
        return new CertificateTerms(bonusLevel, participation, factor, nominal, coupon, protection, level, start, days, barrierTouched, barrierAtEnd);
    }

    public CertificateTerms withBarrier(Boolean touched, boolean atEnd) {
        return new CertificateTerms(bonusLevel, participation, factor, nominal, coupon, protection, redemptionLevel, startDay, observationDays, touched, atEnd);
    }
}
