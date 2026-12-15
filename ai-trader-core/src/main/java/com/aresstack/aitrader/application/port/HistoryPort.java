package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import java.util.List;

public interface HistoryPort {
    List<Candle> loadCandles(Instrument instrument);
}
