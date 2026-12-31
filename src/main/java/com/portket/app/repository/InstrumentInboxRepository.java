package com.portket.app.repository;

import com.portket.app.domain.InstrumentInbox;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InstrumentInboxRepository extends JpaRepository<InstrumentInbox, Long> {

    /** 머지되지 않은 행만 id 오름차순으로 스캔. 부분 인덱스(merged_at IS NULL) 가 잡아주는 핵심 쿼리. */
    List<InstrumentInbox> findByMergedAtIsNullOrderByIdAsc();

    /** 멱등 적재 — collector emit 의 (source, biz_date, ticker) 키로 기존 행 조회. */
    Optional<InstrumentInbox> findBySourceAndBizDateAndTicker(String source, java.time.LocalDate bizDate, String ticker);

    /** 출처와 기준일이 같은 종목 코드를 미리 읽어 두면 적재할 때 행마다 존재 여부를 조회할 필요가 없다. */
    @Query("select i.ticker from InstrumentInbox i where i.source = :source and i.bizDate = :bizDate")
    List<String> findTickersBySourceAndBizDate(@Param("source") String source,
                                               @Param("bizDate") java.time.LocalDate bizDate);
}
