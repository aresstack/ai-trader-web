package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.briefing.BriefingText;

/** What a report costs, in the small coins it is about. The providers charge in US dollars. */
public final class DailyMoney {
    private DailyMoney() {
    }

    /** e.g. "0,6 US-Cent", "unter 0,1 US-Cent", "1,20 $". */
    public static String cents(double cents) {
        if (cents <= 0) return "kostenlos";
        if (cents < 0.1) return "unter 0,1 US-Cent";
        if (cents < 100) return BriefingText.number(cents, 1) + " US-Cent";
        return BriefingText.price(java.math.BigDecimal.valueOf(cents / 100), "USD");
    }
}
