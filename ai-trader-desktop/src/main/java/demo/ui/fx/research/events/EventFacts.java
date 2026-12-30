package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.EarningsRecord;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.ItemBrief;
import com.aresstack.aitrader.application.events.MarketReactions;
import com.aresstack.aitrader.application.events.PastReport;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What the details show about a date beside the date itself: the company's last reports, who else of its industry
 * reports soon, what the company does, and what the markets did the last time an economic figure came out.
 *
 * @param record   the last reports; null while they are not known
 * @param report   the very report the date is about, once it is one of the past
 * @param portrait what the company does in one sentence; empty when nobody has written one
 * @param industry its industry in the words of the source; empty when unknown
 * @param peers    reports of the same industry around the date, the next ones first
 * @param before   the last time the same figure of the same country came out; null when the calendar does not know it
 * @param moves    what Dow, Dax and the dollar did after it
 * @param stakes   what of the user moves with a report that is still ahead
 */
record EventFacts(EarningsRecord record, Optional<PastReport> report, String portrait, String industry, List<CalendarItem> peers, CalendarItem before,
                  List<MarketReactions.Move> moves, List<OwnValues.Stake> stakes) {
    /** Reports of the industry count for a share in the weeks around its own. */
    private static final int PEERS_BACK = 7, PEERS_AHEAD = 21, PEERS = 5;
    /** Far enough back for the last release of a quarterly figure. */
    private static final int BEFORE = 130;

    /** What is at hand without looking anything up; never blocks. */
    static EventFacts quick(EventDesk desk, CalendarItem item) {
        EarningsRecord record = item.group() == CalendarItem.Group.REPORT ? desk.history().known(item.entry().subject()).orElse(null) : null;
        return new EventFacts(record, ItemBrief.report(item, record), "", "", List.of(), null, List.of(), desk.stakes(item));
    }

    /** Everything; looks through months of the calendar and may ask for prices, so it belongs on a worker. */
    static EventFacts of(EventDesk desk, CalendarItem item) {
        EventFacts quick = quick(desk, item);
        if (item.group().company()) {
            EventSubject subject = item.entry().subject();
            String portrait = CompanyDirectory.bundled().of(desk.isin(subject)).map(CompanyDirectory.Entry::portrait).orElse("");
            if (item.group() != CalendarItem.Group.REPORT) return new EventFacts(null, Optional.empty(), portrait, "", List.of(), null, List.of(), List.of());
            LocalDate from = item.day().minusDays(PEERS_BACK), to = item.day().plusDays(PEERS_AHEAD);
            List<CalendarItem> peers = desk.items(desk.calendar().peerEarnings(subject, from, to)).stream()
                    .filter(peer -> !peer.day().isBefore(desk.today())).sorted(CalendarItems.BY_IMPORTANCE).limit(PEERS).sorted(CalendarItems.BY_TIME).toList();
            return new EventFacts(quick.record(), quick.report(), portrait, desk.calendar().industryOf(subject), peers, null, List.of(), quick.stakes());
        }
        if (item.topic() == null) return quick;
        List<CalendarItem> earlier = desk.items(desk.calendar().entries(
                EventQuery.between(item.day().minusDays(BEFORE), item.day().minusDays(1)).ofKinds(Set.of(EventKind.ECONOMIC_RELEASE))));
        CalendarItem before = MarketReactions.lastTime(item, earlier).orElse(null);
        List<MarketReactions.Move> moves = before == null ? List.of() : MarketReactions.after(before.moment(), desk.markets().read());
        return new EventFacts(null, Optional.empty(), "", "", List.of(), before, moves, List.of());
    }
}
