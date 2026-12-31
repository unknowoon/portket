package com.portket.integration;

import com.portket.app.batch.BatchProperties;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.service.InstrumentInboxMergeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * instrument_inbox → instruments 머지 통합 테스트.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("종목 카탈로그 inbox 머지 통합 테스트")
class InstrumentInboxMergeIntegrationTest {

    @Autowired private InstrumentInboxMergeService mergeService;
    @Autowired private InstrumentInboxRepository inboxRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private BatchProperties batchProperties;

    @Test
    @DisplayName("미머지 staging 행 1건을 머지하면 instruments 에 (시장, 단축코드) 행 1건이 생성되고 staging merged_at 이 채워진다")
    void singleRowMergeCreatesInstrument() {
        String ticker = "AAPL" + uniqueSuffix();

        InstrumentInbox saved = inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("NASDAQ")
                .bizDate(LocalDate.of(2026, 5, 26))
                .ticker(ticker)
                .name("Apple Inc.")
                .currency("USD")
                .rawJson("{\"Symbol\":\"" + ticker + "\",\"Name\":\"Apple Inc.\"}")
                .build());
        assertThat(saved.getMergedAt()).isNull();

        InstrumentInboxMergeService.MergeResult result = mergeService.merge();

        // 잔재로 다른 미머지 행이 있으면 inboxScanned 가 1보다 클 수 있어 정확 1 대신 ">= 1".
        assertThat(result.inboxScanned()).isGreaterThanOrEqualTo(1);
        assertThat(result.instrumentsCreated()).isGreaterThanOrEqualTo(1);

        Optional<Instrument> created = instrumentRepository.findByMarketAndTicker("NASDAQ", ticker);
        assertThat(created).isPresent();
        assertThat(created.get().getCurrency().name()).isEqualTo("USD");
        assertThat(created.get().getName()).isEqualTo("Apple Inc.");
        assertThat(created.get().getRegion().name()).isEqualTo("US");
        assertThat(created.get().getCountry()).isEqualTo("US");
        assertThat(created.get().getAssetClass().name()).isEqualTo("STOCK");

        InstrumentInbox afterMerge = inboxRepository.findById(saved.getId()).orElseThrow();
        assertThat(afterMerge.getMergedAt()).isNotNull();
    }

    private static String uniqueSuffix() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }


    @Test
    @DisplayName("수집 원본에 시장이 있으면 - source 대신 그 값으로 머지된다")
    void rawMarketWinsOverSource() {
        String ticker = "005930" + uniqueSuffix();

        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("KRX")
                .bizDate(LocalDate.of(2026, 8, 5))
                .ticker(ticker)
                .name("삼성전자")
                .currency("KRW")
                .rawJson("{\"Code\":\"" + ticker + "\",\"Name\":\"삼성전자\",\"Market\":\"KOSPI\"}")
                .build());

        mergeService.merge();

        assertThat(instrumentRepository.findByMarketAndTicker("KOSPI", ticker)).isPresent();
        assertThat(instrumentRepository.findByMarketAndTicker("KRX", ticker)).isEmpty();
    }

    @Test
    @DisplayName("수집 원본에 시장이 없으면 - source 로 폴백한다")
    void sourceIsUsedWhenRawHasNoMarket() {
        String ticker = "NOMKT" + uniqueSuffix();

        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("KRX")
                .bizDate(LocalDate.of(2026, 8, 5))
                .ticker(ticker)
                .name("시장 없는 종목")
                .currency("KRW")
                .rawJson("{\"Code\":\"" + ticker + "\",\"Name\":\"시장 없는 종목\"}")
                .build());

        mergeService.merge();

        Optional<Instrument> created = instrumentRepository.findByMarketAndTicker("KRX", ticker);
        assertThat(created).isPresent();
        // 시장을 못 정해도 국가·지역 파생은 살아 있어야 한다.
        assertThat(created.get().getCountry()).isEqualTo("KR");
        assertThat(created.get().getRegion().name()).isEqualTo("KR");
    }

    @Test
    @DisplayName("제외 시장은 종목 마스터에 올리지 않는다")
    void 제외_시장은_마스터에_올라가지_않는다() {
        // 수집기는 거래소 단위가 아니라 KRX 로 뭉뚱그려 목록을 받아온다. 특정 시장만 빼려면
        // 받아온 뒤 이 자리에서 걸러야 한다. 설정에 든 시장이 그대로 통과하면 다룰 필요가
        // 없다고 정한 종목이 값 없이 마스터에 쌓인다.
        for (String market : excludedMarkets()) {
            String ticker = "X" + uniqueSuffix();
            saveInbox(ticker, market);

            mergeService.merge();

            assertThat(instrumentRepository.findByMarketAndTicker(market, ticker))
                    .as(market + " 은 마스터에 올라가지 않아야 한다")
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("제외 시장의 대기 행도 처리됨으로 표시된다 — 미머지 목록에 쌓이지 않게")
    void 제외_시장도_처리됨으로_표시된다() {
        // 처리 여부를 표시해 다음 병합 시 이미 처리한 행을 다시 조회하지 않는다.
        String market = excludedMarkets().get(0);
        InstrumentInbox saved = saveInbox("X" + uniqueSuffix(), market);

        mergeService.merge();

        assertThat(inboxRepository.findById(saved.getId()).orElseThrow().getMergedAt())
                .as("제외 행도 처리 표시가 있어야 한다")
                .isNotNull();
    }

    @Test
    @DisplayName("제외 목록에서 빼면 한국 시장으로 국가·지역이 파생된다")
    void 제외를_풀면_국가지역이_파생된다() {
        List<String> original = List.copyOf(batchProperties.getInstrumentCatalog().getExcludedMarkets());
        batchProperties.getInstrumentCatalog().setExcludedMarkets(List.of());
        try {
            for (String market : List.of("KONEX", "KOSDAQ GLOBAL")) {
                String ticker = "K" + uniqueSuffix();
                saveInbox(ticker, market);

                mergeService.merge();

                Optional<Instrument> created = instrumentRepository.findByMarketAndTicker(market, ticker);
                assertThat(created).as(market).isPresent();
                assertThat(created.get().getCountry()).as(market + " 국가").isEqualTo("KR");
                assertThat(created.get().getRegion()).as(market + " 지역").isNotNull();
            }
        } finally {
            batchProperties.getInstrumentCatalog().setExcludedMarkets(original);
        }
    }

    private List<String> excludedMarkets() {
        List<String> markets = batchProperties.getInstrumentCatalog().getExcludedMarkets();
        assertThat(markets).as("제외 시장 설정이 비어 있으면 이 테스트가 아무것도 검증하지 못한다").isNotEmpty();
        return markets;
    }

    private InstrumentInbox saveInbox(String ticker, String market) {
        return inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("KRX")
                .bizDate(LocalDate.of(2026, 8, 5))
                .ticker(ticker)
                .name(market + " 종목")
                .currency("KRW")
                .rawJson("{\"Code\":\"" + ticker + "\",\"Market\":\"" + market + "\"}")
                .build());
    }

    @Test
    @DisplayName("수집 원본의 시장이 null 이면 - source 로 폴백한다")
    void nullRawMarketFallsBackToSource() {
        // 원본은 값이 없는 자리를 null 로 채워 보낸다(예: Dept). 시장도 같은 형태일 수 있어
        // "키가 없다" 와 "키는 있고 값이 null 이다" 를 모두 폴백으로 받아야 한다.
        String ticker = "NULLMKT" + uniqueSuffix();

        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("KRX")
                .bizDate(LocalDate.of(2026, 8, 5))
                .ticker(ticker)
                .name("시장 null 종목")
                .currency("KRW")
                .rawJson("{\"Code\":\"" + ticker + "\",\"Market\":null}")
                .build());

        mergeService.merge();

        assertThat(instrumentRepository.findByMarketAndTicker("KRX", ticker)).isPresent();
    }

    @Test
    @DisplayName("같은 staging 행으로 머지를 두 번 호출해도 instruments 행 수는 1이고 두 번째 호출은 no-op 이다")
    void doubleMergeIsIdempotent() {
        String ticker = "MSFT" + uniqueSuffix();
        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("NASDAQ")
                .bizDate(LocalDate.of(2026, 5, 26))
                .ticker(ticker)
                .name("Microsoft Corp.")
                .currency("USD")
                .rawJson("{\"Symbol\":\"" + ticker + "\",\"Name\":\"Microsoft Corp.\"}")
                .build());

        InstrumentInboxMergeService.MergeResult first = mergeService.merge();
        InstrumentInboxMergeService.MergeResult second = mergeService.merge();

        assertThat(first.instrumentsCreated()).isGreaterThanOrEqualTo(1);
        // 두 번째 호출에서는 본 테스트가 만든 행은 이미 머지된 상태. 다른 미머지 잔재가 없다면 0건.
        // (잔재가 있을 수 있어 ">=" 가 아니라 ">=0" 명시 생략, instrumentsCreated 만 검증)
        assertThat(second.instrumentsCreated()).isEqualTo(0);

        // instruments 자연키 (market, ticker) 기준으로 본 ticker 행은 정확히 1.
        long count = instrumentRepository.findAll().stream()
                .filter(it -> "NASDAQ".equals(it.getMarket()) && ticker.equals(it.getTicker()))
                .count();
        assertThat(count).isEqualTo(1L);
    }

    @Test
    @DisplayName("시장이 다르고 단축코드가 같은 두 staging 행은 instruments 두 행으로 머지된다")
    void sameTickerDifferentMarketsCreateTwoInstruments() {
        // (KRX, t) 과 (NASDAQ, t) — 가상의 충돌 시나리오를 명시적으로 검증.
        // unique ticker 로 두면 두 시장에서 같은 ticker 가 잠재적으로 존재해도 시장으로 구분됨을 직접 잠근다.
        String ticker = "T" + uniqueSuffix();
        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("KRX")
                .bizDate(LocalDate.of(2026, 5, 26))
                .ticker(ticker)
                .name("KR Test " + ticker)
                .currency("KRW")
                .rawJson("{\"Code\":\"" + ticker + "\",\"Name\":\"KR\"}")
                .build());
        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("NASDAQ")
                .bizDate(LocalDate.of(2026, 5, 26))
                .ticker(ticker)
                .name("US Test " + ticker)
                .currency("USD")
                .rawJson("{\"Symbol\":\"" + ticker + "\",\"Name\":\"US\"}")
                .build());

        mergeService.merge();

        Optional<Instrument> kr = instrumentRepository.findByMarketAndTicker("KRX", ticker);
        Optional<Instrument> us = instrumentRepository.findByMarketAndTicker("NASDAQ", ticker);
        assertThat(kr).isPresent();
        assertThat(us).isPresent();
        assertThat(kr.get().getName()).isEqualTo("KR Test " + ticker);
        assertThat(us.get().getName()).isEqualTo("US Test " + ticker);
        assertThat(kr.get().getId()).isNotEqualTo(us.get().getId());
    }

    @Test
    @DisplayName("이미 instruments 에 (시장, 단축코드) 가 존재하면 staging 머지는 신규 행을 만들지 않고 existing 으로 집계된다")
    void existingInstrumentIsSkipped() {
        // 사용자가 수동으로 등록해 둔 인스트루먼트가 이미 존재하는 상황을 모사.
        String ticker = "TSLA" + uniqueSuffix();
        Instrument preExisting = instrumentRepository.saveAndFlush(Instrument.builder()
                .name("Tesla Inc.")
                .ticker(ticker)
                .country("US")
                .market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK)
                .region(com.portket.app.constant.Region.US)
                .build());

        inboxRepository.saveAndFlush(InstrumentInbox.builder()
                .source("NASDAQ")
                .bizDate(LocalDate.of(2026, 5, 26))
                .ticker(ticker)
                .name("Tesla Inc.")
                .currency("USD")
                .rawJson("{\"Symbol\":\"" + ticker + "\",\"Name\":\"Tesla Inc.\"}")
                .build());

        InstrumentInboxMergeService.MergeResult result = mergeService.merge();

        assertThat(result.instrumentsExisting()).isGreaterThanOrEqualTo(1);

        // 기존 행이 그대로 — 머지가 덮어쓰지 않는다.
        Instrument afterMerge = instrumentRepository.findById(preExisting.getId()).orElseThrow();
        assertThat(afterMerge.getName()).isEqualTo("Tesla Inc.");
    }
}
