package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.PositionAdvisor;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.HeldProduct;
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
 * stop and target come first. The price is that of the moment when it is known, so no stop is ever proposed beyond it.
 *
 * <p>A warrant is judged by its share, and by what the share cannot change: how much time is left, how much movement
 * it still needs and how close its knock-out is. One that gains when the share falls is judged the other way round.
 */
public final class HoldingRules implements PositionAdvisor {
    private static final String SOURCE = "position";
    private static final double TRAIL = 3;
    /** From here on the time value of a warrant melts fastest. */
    private static final int LAST_MONTH = 30;
    /** Someone who wants to stay in changes to a longer running warrant before that. */
    private static final int TIME_TO_SWITCH = 45;
    /** A knock-out closer than so many usual days can be hit by a single bad one. */
    private static final double KNOCK_OUT_DAYS = 1.5;
    /** A price further away from the last close than this is no price of this share, e.g. after a split. */
    private static final double OTHER_PRICE = 0.4;
    /** Beyond twice the usual movement of the remaining time a share comes in one case of twenty. */
    private static final double REACH = 2;

    @Override public PositionAdvice advise(HeldPosition position, Optional<IdeaStock> stock, List<IdeaDate> dates) {
        HeldProduct needs = position.needs();
        boolean unknown = stock.isEmpty() || stock.get().size() < 30;
        if (unknown || needs != null && needs.ended()) {
            String sentence = needs != null && !needs.sentence().isEmpty() ? needs.sentence()
                    : stock.isEmpty() ? "Zu diesem Wert liegen keine Tageskurse vor." : "Die Kursgeschichte ist zu kurz für eine Aussage.";
            return new PositionAdvice(position, PositionAdvice.Action.UNKNOWN, sentence, List.of(), List.of(), null, stock.flatMap(IdeaStock::price).orElse(null),
                    stock.flatMap(IdeaStock::priceDay).orElse(null), dates);
        }
        return new Judgement(position, stock.get(), dates).advice();
    }

    /** Trend and movement of the share are judged here already, from the side of the position. */
    @Override public boolean says(IdeaReason reason) {
        return ChartPicture.ID.equals(reason.source()) && !ChartPicture.beyond(reason);
    }

    /** One position on one day. */
    private static final class Judgement {
        private final HeldPosition position;
        private final HeldProduct needs;
        private final IdeaStock stock;
        private final List<IdeaDate> dates;
        private final Course course;
        private final int last;
        private final double price;
        /** The price of the daily prices, a moment or a day older than {@link #price}. */
        private final double close;
        private final double range;
        private final String currency;
        private final LocalDate today;
        private final String basis;
        private final List<IdeaReason> reasons = new ArrayList<>();
        private final List<IdeaReason> objections = new ArrayList<>();
        /** Whether the position gains when the share rises. */
        private final boolean rising;
        /** Beyond it the price has given back more than an ordinary pause explains. */
        private final double trail;
        /** The best price of the share for this position since the purchase. */
        private final double best;

        Judgement(HeldPosition position, IdeaStock stock, List<IdeaDate> dates) {
            this.position = position;
            this.stock = stock;
            this.dates = dates;
            needs = position.needs();
            rising = needs == null || needs.rising();
            course = Course.of(stock);
            last = course.last();
            close = stock.price().orElseThrow().doubleValue();
            double now = position.price() == null ? close : position.price().doubleValue();
            price = Math.abs(now / close - 1) > OTHER_PRICE ? close : now;
            range = course.atr[last];
            currency = stock.security().currency();
            today = stock.today();
            basis = "Tageskurse bis " + IdeaText.day(course.day(last), today);
            int from = Math.max(0, last - 59);
            if (position.since() != null) while (from < last && course.day(from).isBefore(position.since())) from++;
            best = rising ? Math.max(price, course.high[course.highest(from, last)]) : Math.min(price, course.low[course.lowest(from, last)]);
            trail = rising ? best - TRAIL * range : best + TRAIL * range;
        }

        PositionAdvice advice() {
            String subject = "Die Aktie";
            trend(subject);
            time(subject);
            for (IdeaDate date : dates) {
                if (date.critical() && !date.day().isAfter(today.plusDays(7))) {
                    objections.add(reason(date.title() + " " + IdeaText.ahead(date.day(), today) + ": Danach kann der Kurs springen, auch über einen Stopp hinweg.",
                            "Ereigniskalender", ReasonOrigin.COMPANY));
                }
            }
            if (position.stop() != null && !better(price, position.stop().doubleValue())) {
                return say(PositionAdvice.Action.EXIT, named("Dein Stopp", position.stop()) + " ist " + (rising ? "unterschritten." : "überschritten."), position.stop());
            }
            if (position.target() != null && !better(position.target().doubleValue(), price)) {
                return say(PositionAdvice.Action.TAKE_PARTIAL, named("Dein Ziel", position.target()) + " ist erreicht.", PriceLevels.price(raised()));
            }
            Optional<PositionAdvice> urgent = runningOut();
            if (urgent.isPresent()) return urgent.get();

            boolean broken = better(trail, price);
            boolean weak = Double.isNaN(course.sma50[last]) || better(course.sma50[last], price);
            if (against() && weak) {
                return say(PositionAdvice.Action.EXIT, subject + (rising ? " fällt seit Monaten und steht unter" : " steigt seit Monaten und steht über")
                        + " dem 200-Tage-Schnitt von " + IdeaText.price(course.sma200[last], currency) + ".", null);
            }
            if (broken && weak) {
                return say(PositionAdvice.Action.EXIT, subject + " ist vom " + (rising ? "Hoch" : "Tief") + (position.since() == null ? "" : " seit dem Kauf") + " bei "
                        + IdeaText.price(best, currency) + " um "
                        + IdeaText.share(Math.abs(1 - price / best) * 100) + (rising ? " gefallen" : " gestiegen") + ", weit mehr als eine übliche Pause.", null);
            }
            if (needs != null && needs.daysLeft() != null && needs.daysLeft() <= TIME_TO_SWITCH && needs.lossPerDay() != null && needs.lossPerDay() > 0) {
                return say(PositionAdvice.Action.SWITCH, subject + " spricht nicht für einen Ausstieg, aber " + needs.word() + " läuft nur noch " + needs.daysLeft()
                        + " Tage und verliert täglich " + IdeaText.share(needs.lossPerDay()) + ". Ein länger laufender hält mehr aus.", PriceLevels.price(raised()));
            }
            double stretch = Double.isNaN(course.sma50[last]) ? 0 : (price - course.sma50[last]) / range;
            boolean hot = rising ? course.rsi[last] >= 75 || stretch >= 6 : course.rsi[last] <= 25 || stretch <= -6;
            if (hot && position.gainPercent() != null && position.gainPercent() >= 10) {
                return say(PositionAdvice.Action.TAKE_PARTIAL, "Seit dem Kauf " + IdeaText.percent(position.gainPercent())
                        + (rising ? " und die Aktie ist kurzfristig heiß gelaufen" : " und die Aktie ist kurzfristig stark gefallen")
                        + ", da lohnt es sich, einen Teil zu sichern.", PriceLevels.price(raised()));
            }
            double wanted = raised();
            double set = position.stop() == null ? Double.NaN : position.stop().doubleValue();
            if (Double.isNaN(set)) {
                return say(PositionAdvice.Action.TRAIL_STOP, "Hier ist kein Stopp bekannt. Sinnvoll sind " + IdeaText.price(wanted, currency)
                        + (position.derivative() ? " bei der Aktie, " : ", ") + distance(wanted) + ".", PriceLevels.price(wanted));
            }
            if (rising ? wanted >= set + 0.5 * range : wanted <= set - 0.5 * range) {
                return say(PositionAdvice.Action.TRAIL_STOP, "Dein Stopp kann " + (position.derivative() ? "bei der Aktie " : "") + "von " + IdeaText.price(set, currency)
                        + " auf " + IdeaText.price(wanted, currency) + " mit, " + distance(wanted) + ".", PriceLevels.price(wanted));
            }
            String room = "bis zum Stopp sind es " + (position.derivative() ? "bei der Aktie " : "") + IdeaText.share(Math.abs(1 - set / price) * 100) + ".";
            return say(PositionAdvice.Action.LET_RUN, (inFavour() ? "Der " + (rising ? "Aufwärtstrend" : "Abwärtstrend") + " ist intakt, "
                    : "Am Kurs spricht nichts für einen Verkauf, ") + room, position.stop());
        }

        /** Whether one price of the share is better for the position than another. */
        private boolean better(double one, double other) {
            return rising ? one > other : one < other;
        }

        private boolean inFavour() {
            return rising ? course.uptrend(last) : course.downtrend(last);
        }

        private boolean against() {
            return rising ? course.downtrend(last) : course.uptrend(last);
        }

        /** Where the stop belongs: at the trailing line, but at least one ordinary day away from the price. */
        private double raised() {
            return rising ? Math.max(price * 0.5, Math.min(trail, price - range)) : Math.min(price * 1.5, Math.max(trail, price + range));
        }

        /** What {@link #raised} rests on: the high since the purchase, or the price of now when that is close to the trailing line. */
        private String distance(double stop) {
            if (stop != trail) return "eine übliche Tagesschwankung " + (rising ? "unter" : "über") + " dem Kurs von " + IdeaText.price(price, currency);
            return "drei übliche Tagesschwankungen " + (rising ? "unter dem Hoch" : "über dem Tief") + " von " + IdeaText.price(best, currency)
                    + (position.since() == null ? "" : " seit dem Kauf");
        }

        /** What time and the terms alone say about a warrant, whatever the trend. */
        private Optional<PositionAdvice> runningOut() {
            if (needs == null) return Optional.empty();
            double usualDay = range / price * 100;
            if (needs.knockOut() != null && Math.abs(needs.knockOut()) < KNOCK_OUT_DAYS * usualDay) {
                return Optional.of(say(PositionAdvice.Action.EXIT, "Bis zum Knock-out fehlen der Aktie nur " + IdeaText.share(Math.abs(needs.knockOut())) + ", "
                        + (Math.abs(needs.knockOut()) < usualDay ? "weniger als ein üblicher Tag bewegt." : "das ist kaum mehr als ein üblicher Tag."), null));
            }
            if (needs.daysLeft() == null) return Optional.empty();
            double usual = usualDay * Math.sqrt(Math.max(1, needs.daysLeft() * 5 / 7.0));
            if (needs.needed() > REACH * usual) {
                return Optional.of(say(PositionAdvice.Action.EXIT, "In den " + needs.daysLeft() + " Tagen, die bleiben, müsste die Aktie noch " + IdeaText.share(needs.needed())
                        + (rising ? " steigen" : " fallen") + ", üblich sind in dieser Zeit etwa " + IdeaText.share(usual) + ".", null));
            }
            if (needs.daysLeft() <= LAST_MONTH && needs.outOfTheMoney()) {
                return Optional.of(say(PositionAdvice.Action.EXIT, "Nur noch " + needs.daysLeft() + " Tage, und bis zum Basispreis fehlen der Aktie "
                        + IdeaText.share(Math.abs(needs.strike())) + ". Der Zeitwert schmilzt jetzt am schnellsten.", null));
            }
            return Optional.empty();
        }

        /** Time and movement as reasons, for the holder of a warrant. */
        private void time(String subject) {
            if (needs == null) return;
            if (needs.lossPerDay() != null && needs.lossPerDay() < 0) {
                reasons.add(paper("Die Zeit arbeitet für dich: Steht die Aktie still, gewinnt " + needs.word() + " täglich " + IdeaText.share(-needs.lossPerDay()) + "."));
            } else if (needs.lossPerDay() != null && needs.lossPerDay() >= 0.3) {
                objections.add(paper("Jeder Tag, an dem sich die Aktie nicht bewegt, kostet " + IdeaText.share(needs.lossPerDay()) + " des Werts."));
            }
            if (needs.breakEven() == null) return;
            double room = Math.abs(needs.breakEven());
            if (needs.needed() > 0) {
                objections.add(paper(subject + " muss bis zum letzten Tag noch " + IdeaText.share(needs.needed()) + (rising ? " steigen" : " fallen") + ", damit du im Plus bist."));
            } else if (room < range / price * 100) {
                // A cushion that one ordinary day uses up is none.
                objections.add(paper("Schon " + IdeaText.share(room) + (rising ? " Rückgang" : " Anstieg") + " der Aktie, weniger als an einem üblichen Tag, bringt dich ins Minus."));
            } else {
                reasons.add(paper(subject + " darf bis zum letzten Tag noch " + IdeaText.share(room) + (rising ? " fallen" : " steigen") + ", bevor du Verlust machst."));
            }
        }

        private void trend(String subject) {
            boolean up = course.uptrend(last), down = course.downtrend(last);
            if (up || down) {
                (up == rising ? reasons : objections).add(reason(subject + " steht " + (up ? "über dem steigenden" : "unter dem fallenden") + " 200-Tage-Schnitt von "
                        + IdeaText.price(course.sma200[last], currency) + ".", basis, ReasonOrigin.CHART));
            }
            double month = course.change(last, 21);
            if (Math.abs(month) >= 5) {
                (month > 0 == rising ? reasons : objections).add(reason("In vier Wochen " + IdeaText.percent(month) + ".", basis, ReasonOrigin.CHART));
            }
            if (!Double.isNaN(course.sma50[last]) && better(course.sma50[last], price)) {
                objections.add(reason("Der Kurs ist " + (rising ? "unter" : "über") + " seinen Schnitt der letzten 50 Tage von " + IdeaText.price(course.sma50[last], currency)
                        + (rising ? " gefallen." : " gestiegen."), basis, ReasonOrigin.CHART));
            }
        }

        private IdeaReason paper(String text) {
            return reason(text, "Bedingungen und Kurs des Papiers, Modellrechnung", ReasonOrigin.PRODUCT);
        }

        private IdeaReason reason(String text, String from, ReasonOrigin origin) {
            return new IdeaReason(SOURCE, origin, text, from, 0);
        }

        /** A mark by its price; that of a warrant was set at the price of the warrant and stands for one of the share. */
        private String named(String mark, BigDecimal price) {
            return mark + (position.derivative() ? ", bei der Aktie etwa " + IdeaText.price(price, currency) + "," : " von " + IdeaText.price(price, currency));
        }

        private PositionAdvice say(PositionAdvice.Action action, String sentence, BigDecimal stop) {
            return new PositionAdvice(position, action, sentence, reasons, objections, stop, price == close ? stock.price().orElseThrow() : position.price(),
                    price == close ? stock.priceDay().orElseThrow() : today, dates);
        }
    }
}
