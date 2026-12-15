package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Instrument;
import java.util.List;

public interface InstrumentSearchPort {
    List<Instrument> search(String query);
}
