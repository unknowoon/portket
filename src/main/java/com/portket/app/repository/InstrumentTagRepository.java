package com.portket.app.repository;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.InstrumentTag;
import com.portket.app.domain.Tag;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InstrumentTagRepository extends JpaRepository<InstrumentTag, Long> {
    Optional<InstrumentTag> findByInstrument(Instrument instrument);
    Optional<InstrumentTag> findByInstrumentAndTag(Instrument instrument, Tag tag);
    List<InstrumentTag> findAllByInstrument(Instrument instrument);

    // N+1 회피: ReportService.generateAllocationData가 holdings × tag 조회를 일괄 처리.
    List<InstrumentTag> findAllByInstrumentIn(Collection<Instrument> instruments);
}
