package com.portket.app.service.impl;

import com.portket.app.batch.BatchProperties;
import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.jooq.InstrumentCatalogJooqQuery;
import com.portket.app.repository.jooq.InstrumentCatalogJooqQuery.InstrumentKey;
import com.portket.app.service.InstrumentInboxMergeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class InstrumentInboxMergeServiceImpl implements InstrumentInboxMergeService {

    private static final Set<String> US_MARKETS = Set.of("NASDAQ", "NYSE", "AMEX");
    private static final Set<String> KR_MARKETS =
            Set.of("KRX", "KOSPI", "KOSDAQ", "KOSDAQ GLOBAL", "KONEX");
    private static final Set<String> SKIP_AUTO_MERGE_SOURCES = Set.of("MIRAEASSET_INGESTION");

    private final InstrumentInboxRepository inboxRepository;
    private final InstrumentCatalogJooqQuery catalogQuery;
    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;
    private final BatchProperties batchProperties;

    @Override
    @Transactional
    public MergeResult merge() {
        List<InstrumentInbox> unmerged = inboxRepository.findByMergedAtIsNullOrderByIdAsc();
        log.info("instrument-inbox merge start unmerged={}", unmerged.size());

        Instant now = Instant.now();
        int existing = 0;
        int skipped = 0;
        int excluded = 0;
        List<ResolvedInbox> candidates = new ArrayList<>();
        Set<InstrumentKey> candidateKeys = new HashSet<>();
        List<Long> mergedIds = new ArrayList<>();

        for (InstrumentInbox row : unmerged) {
            // 처리 표시는 아래 bulk UPDATE만 쓴다. 영속성 컨텍스트의 오래된 merged_at과
            // 행별 dirty flush를 함께 피하고, 다른 엔티티의 미반영 변경은 건드리지 않는다.
            entityManager.detach(row);
            String source = row.getSource();

            if (SKIP_AUTO_MERGE_SOURCES.contains(source)) {
                // markMerged 호출 없음 — 사용자 검수 흐름이 별도로 처리한다.
                skipped++;
                continue;
            }

            String market = resolveMarket(row);

            if (isExcludedMarket(market)) {
                // 대기 테이블에는 남기고 종목 마스터에만 올리지 않는다. 처리했다고 표시해야
                // 미머지 목록에 쌓이지 않는다 — 표시하지 않으면 매 회차 같은 행을 다시 훑는다.
                mergedIds.add(row.getId());
                excluded++;
                continue;
            }

            InstrumentKey key = new InstrumentKey(market, row.getTicker());
            candidates.add(new ResolvedInbox(row, key));
            candidateKeys.add(key);
            mergedIds.add(row.getId());
        }

        Set<InstrumentKey> knownKeys = catalogQuery.findExistingKeys(candidateKeys);
        List<Instrument> newInstruments = new ArrayList<>();
        for (ResolvedInbox candidate : candidates) {
            InstrumentInbox row = candidate.row();
            InstrumentKey key = candidate.key();
            if (knownKeys.add(key)) {
                Instrument inst = Instrument.builder()
                        .name(row.getName())
                        .ticker(key.ticker())
                        .country(deriveCountry(key.market()))
                        .market(key.market())
                        .currency(Currency.valueOf(row.getCurrency()))
                        .assetClass(AssetClass.STOCK)
                        .region(deriveRegion(key.market()))
                        .build();
                newInstruments.add(inst);
            } else {
                existing++;
            }
        }
        catalogQuery.insertInstruments(newInstruments);
        catalogQuery.markMerged(mergedIds, now);

        log.info("instrument-inbox merge end scanned={} created={} existing={} skipped={} excluded={}",
                unmerged.size(), newInstruments.size(), existing, skipped, excluded);
        return new MergeResult(unmerged.size(), newInstruments.size(), existing);
    }

    private record ResolvedInbox(InstrumentInbox row, InstrumentKey key) {}

    /**
     * 종목 마스터에 올리지 않기로 한 시장인가.
     *
     * <p>수집기가 거래소 단위가 아니라 {@code KRX} 처럼 뭉뚱그린 단위로 목록을 받아오므로,
     * 특정 시장만 빼려면 받아온 뒤 이 자리에서 걸러야 한다. 대소문자와 앞뒤 공백은 무시한다 —
     * 설정 파일에 손으로 적는 값이라 표기가 흔들릴 수 있다.
     */
    private boolean isExcludedMarket(String market) {
        if (market == null) {
            return false;
        }
        for (String excluded : batchProperties.getInstrumentCatalog().getExcludedMarkets()) {
            if (excluded != null && excluded.trim().equalsIgnoreCase(market.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 종목이 실제로 상장된 시장을 정한다.
     *
     * <p>{@code source} 는 수집할 때 넘긴 파라미터라 {@code "KRX"} 처럼 뭉뚱그려져 있다.
     * 그 값으로는 가격 조회용 종목 기호에 거래소 접미사({@code .KS}/{@code .KQ})를 붙일 수 없어
     * 외부 제공자가 종목을 찾지 못한다. 수집 원본에는 {@code "KOSPI"}/{@code "KOSDAQ"} 이
     * 그대로 들어 있으므로 그쪽을 우선한다.
     *
     * <p>원본에 시장 정보가 없거나 형식이 깨진 경우에만 {@code source} 로 돌아간다 —
     * 시장 없이 종목을 만들면 국가·지역 파생까지 함께 무너지므로 비워 두지 않는다.
     */
    private String resolveMarket(InstrumentInbox row) {
        String raw = row.getRawJson();
        if (raw != null && !raw.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(raw);
                String market = node.path("Market").asText(null);
                if (market != null && !market.isBlank()) {
                    return market;
                }
            } catch (Exception e) {
                log.warn("종목 정보를 읽지 못해 기본값을 사용합니다.");
            }
        }
        return row.getSource();
    }

    private static String deriveCountry(String market) {
        if (US_MARKETS.contains(market)) return "US";
        if (KR_MARKETS.contains(market)) return "KR";
        return "UNKNOWN";
    }

    private static Region deriveRegion(String market) {
        if (US_MARKETS.contains(market)) return Region.US;
        if (KR_MARKETS.contains(market)) return Region.KR;
        return null;
    }
}
