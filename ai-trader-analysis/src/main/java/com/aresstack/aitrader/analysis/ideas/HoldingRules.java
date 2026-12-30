package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.PositionAdvisor;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Hold or sell, by rules that look at the price alone and not at how much was paid: a stop that follows the highest
 * price at three times the usual daily movement, the long trend, and whether the price has run hot. The user's own
 * stop and target come first.
 */
public final class HoldingRules implements PositionAdvisor {
    private static final String SOURCE = "position";
    private static final double TRAIL = 3;

    @Override public PositionAdvice advise(HeldPosition position, Optional<IdeaStock> stock, List<IdeaDate> dates) {
        if (stock.isEmpty() || stock.get().size() < 30) {
            return new PositionAdvice(position, PositionAdvice.Action.UNKNOWN, stock.isEmpty() ? "Zu diesem Wert liegen keine Tageskurse vor."
                    : "Die Kursgeschichte ist zu kurz für eine Aussage.", List.of(), List.of(), null, stock.flatMap(IdeaStock::price).orElse(null),
                    stock.flatMap(IdeaStock::priceDay).orElse(null), dates);
        }
        return new Judgement(position, stock.get(), dates).advice();
    }

    /** One position on one day. */
    private static final class Judgement {
        private final HeldPosition position;
        private final IdeaStock stock;
        private final List<IdeaDate> dates;
        private final Course course;
        private final int last;
        private final double price;
        private final double range;
        private final String currency;
        private final LocalDate today;
        private final String basis;
        private final List<IdeaReason> reasons = new ArrayList<>();
        private final List<IdeaReason> objections = new ArrayList<>();
        /** Below it the price has given back more than an ordinary pause explains. */
        private final double trail;
        private final int top;

        Judgement(HeldPosition position, IdeaStock stock, List<IdeaDate> dates) {
            this.position = position;
            this.stock = stock;
            this.dates = dates;
            course = Course.of(stock);
            last = course.last();
            price = stock.price().orElseThrow().doubleValue();
            range = course.atr[last];
            currency = stock.security().currency();
            today = stock.priceDay().orElseThrow();
            basis = "Tageskurse bis " + IdeaText.day(course.day(last), today);
            int from = Math.max(0, last - 59);
            if (position.since() != null) while (from < last && course.day(from).isBefore(position.since())) from++;
            top = course.highest(from, last);
            trail = course.high[top] - TRAIL * range;
        }

        PositionAdvice advice() {
            String subject = position.derivative() ? "Der Basiswert" : "Die Aktie";
            trend(subject);
            for (IdeaDate date : dates) {
                if (date.critical() && !date.day().isAfter(today.plusDays(7))) {
                    objections.add(reason(date.title() + " " + IdeaText.ahead(date.day(), today) + ": Danach kann der Kurs springen, auch über einen Stopp hinweg.",
                            "Ereigniskalender", ReasonOrigin.COMPANY));
                }
            }
            if (position.stop() != null && price <= position.stop().doubleValue()) {
                return say(PositionAdvice.Action.EXIT, "Dein Stopp von " + text(position.stop()) + " ist unterschritten.", position.stop());
            }
            if (position.target() != null && price >= position.target().doubleValue()) {
                return say(PositionAdvice.Action.TAKE_PARTIAL, "Dein Ziel von " + text(position.target()) + " ist erreicht.", PriceLevels.price(raised()));
            }
            boolean broken = price < trail;
            boolean weak = Double.isNaN(course.sma50[last]) || price < course.sma50[last];
            if (broken && weak) {
                return say(PositionAdvice.Action.EXIT, subject + " ist vom Hoch bei " + IdeaText.price(course.high[top], currency) + " um "
                        + IdeaText.share((1 - price / course.high[top]) * 100) + " gefallen, weit mehr als eine übliche Pause.", null);
            }
            if (course.downtrend(last) && weak) {
                return say(PositionAdvice.Action.EXIT, subject + " fällt seit Monaten und steht unter dem 200-Tage-Schnitt von "
                        + IdeaText.price(course.sma200[last], currency) + ".", null);
            }
            double stretch = Double.isNaN(course.sma50[last]) ? 0 : (price - course.sma50[last]) / range;
            boolean hot = course.rsi[last] >= 75 || stretch >= 6;
            if (hot && position.gainPercent() != null && position.gainPercent() >= 10) {
                return say(PositionAdvice.Action.TAKE_PARTIAL, "Seit dem Kauf " + IdeaText.percent(position.gainPercent())
                        + " und kurzfristig heiß gelaufen, da lohnt es sich, einen Teil zu sichern.", PriceLevels.price(raised()));
            }
            double wanted = raised();
            double set = position.stop() == null ? Double.NaN : position.stop().doubleValue();
            if (Double.isNaN(set)) {
                return say(PositionAdvice.Action.TRAIL_STOP, "Hier ist kein Stopp bekannt. " + IdeaText.price(wanted, currency)
                        + " passt zu den üblichen Schwankungen.", PriceLevels.price(wanted));
            }
            if (wanted >= set + 0.5 * range) {
                return say(PositionAdvice.Action.TRAIL_STOP, "Der Kurs ist gestiegen, der Stopp kann von " + IdeaText.price(set, currency) + " auf "
                        + IdeaText.price(wanted, currency) + " mit.", PriceLevels.price(wanted));
            }
            return say(PositionAdvice.Action.LET_RUN, course.uptrend(last) ? "Der Aufwärtstrend ist intakt, bis zum Stopp sind es "
                    + IdeaText.share((1 - set / price) * 100) + "." : "Nichts spricht für einen Verkauf, bis zum Stopp sind es " + IdeaText.share((1 - set / price) * 100)
                    + ".", position.stop());
        }

        /** Where the stop belongs: at the trailing line, but at least one ordinary day below the price. */
        private double raised() {
            return Math.max(price * 0.5, Math.min(trail, price - range));
        }

        private void trend(String subject) {
            if (course.uptrend(last)) {
                reasons.add(reason(subject + " steht über dem steigenden 200-Tage-Schnitt von " + IdeaText.price(course.sma200[last], currency) + ".", basis, ReasonOrigin.CHART));
            } else if (course.downtrend(last)) {
                objections.add(reason(subject + " steht unter dem fallenden 200-Tage-Schnitt von " + IdeaText.price(course.sma200[last], currency) + ".", basis,
                        ReasonOrigin.CHART));
            }
            double month = course.change(last, 21);
            if (month >= 5) reasons.add(reason("In vier Wochen " + IdeaText.percent(month) + ".", basis, ReasonOrigin.CHART));
            if (month <= -5) objections.add(reason("In vier Wochen " + IdeaText.percent(month) + ".", basis, ReasonOrigin.CHART));
            if (!Double.isNaN(course.sma50[last]) && price < course.sma50[last]) {
                objections.add(reason("Der Kurs ist unter seinen Schnitt der letzten 50 Tage von " + IdeaText.price(course.sma50[last], currency) + " gefallen.", basis,
                        ReasonOrigin.CHART));
            }
        }

        private IdeaReason reason(String text, String from, ReasonOrigin origin) {
            return new IdeaReason(SOURCE, origin, text, from, 0);
        }

        private String text(BigDecimal value) {
            return IdeaText.price(value, currency);
        }

        private PositionAdvice say(PositionAdvice.Action action, String sentence, BigDecimal stop) {
            return new PositionAdvice(position, action, sentence, reasons, objections, stop, stock.price().orElseThrow(), today, dates);
        }
    }
}
