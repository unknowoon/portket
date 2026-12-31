package com.portket.util;

import com.portket.app.domain.Instrument;
import com.portket.app.repository.InstrumentRepository;

import java.math.BigDecimal;

/**
 * 실제 PostgreSQL DB 테스트 시 기존 데이터 충돌을 방지하는 헬퍼.
 */
public class TestHelper {

    /**
     * ticker로 instrument를 찾고, 없으면 새로 생성하여 저장한다.
     */
    public static Instrument findOrCreateInstrument(
            InstrumentRepository repo, String ticker, String name, BigDecimal price) {
        return repo.findByTicker(ticker).orElseGet(() ->
                repo.save(TestDataBuilder.createInstrument(ticker, name, price)));
    }
}
