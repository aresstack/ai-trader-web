package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;

import java.util.function.Consumer;

/** Running list of single trades of one listing; every update carries the complete current list. */
public interface TickHistoryPort {
    Subscription subscribe(Listing listing, TickHistoryRequest request,
                           Consumer<TickHistorySnapshot> onSnapshot, Consumer<Throwable> onError);
}
