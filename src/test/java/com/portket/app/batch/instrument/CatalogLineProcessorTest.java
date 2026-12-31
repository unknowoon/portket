package com.portket.app.batch.instrument;

import com.portket.app.domain.InstrumentInbox;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 수집 결과 한 줄을 대기 행으로 바꾸는 변환의 단위 테스트.
 *
 * <p>여기서 잠그는 것은 "무엇을 통과시키고 무엇을 버리는가" 다. 형식이 깨진 줄을
 * 조용히 통과시키면 대기 테이블이 오염되고, 반대로 지나치게 엄격하면 정상 수집이
 * 스킵 한도에 걸려 스텝이 실패한다.
 */
@DisplayName("종목 카탈로그 줄 변환")
class CatalogLineProcessorTest {

    private static final LocalDate BIZ_DATE = LocalDate.of(2026, 7, 28);
    private static final String MARKET = "KRX";

    private final CatalogLineProcessor processor =
            new CatalogLineProcessor(new ObjectMapper(), MARKET, BIZ_DATE);

    @Test
    @DisplayName("필수 필드를 갖춘 줄은 대기 행으로 변환되고 원본 객체가 그대로 보존된다")
    void 정상_줄은_대기_행으로_변환된다() {
        // Arrange
        String line = """
                {"source":"KRX","biz_date":"2026-07-28","ticker":"005930","name":"삼성전자",\
                "currency":"KRW","isin":"KR7005930003","raw":{"Market":"KOSPI","Close":70000}}""";

        // Act
        InstrumentInbox result = processor.process(line);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getSource()).isEqualTo("KRX");
        assertThat(result.getBizDate()).isEqualTo(BIZ_DATE);
        assertThat(result.getTicker()).isEqualTo("005930");
        assertThat(result.getName()).isEqualTo("삼성전자");
        assertThat(result.getCurrency()).isEqualTo("KRW");
        assertThat(result.getIsin()).isEqualTo("KR7005930003");
        assertThat(result.getRawJson()).contains("KOSPI").contains("70000");
    }

    @Test
    @DisplayName("국제증권식별번호가 없어도 통과한다 — 미국 상장 종목은 대개 제공되지 않는다")
    void 식별번호_없는_줄도_통과한다() {
        String line = """
                {"source":"KRX","biz_date":"2026-07-28","ticker":"AAPL","name":"Apple",\
                "currency":"KRW","isin":null,"raw":{}}""";

        InstrumentInbox result = processor.process(line);

        assertThat(result).isNotNull();
        assertThat(result.getIsin()).isNull();
    }

    @Test
    @DisplayName("원본 객체가 없으면 빈 객체로 채워 저장 제약(NOT NULL)을 만족시킨다")
    void 원본_객체가_없으면_빈_객체로_채운다() {
        String line = """
                {"source":"KRX","biz_date":"2026-07-28","ticker":"005930","name":"삼성전자","currency":"KRW"}""";

        InstrumentInbox result = processor.process(line);

        assertThat(result.getRawJson()).isEqualTo("{}");
    }

    @Test
    @DisplayName("빈 줄은 버리지도 세지도 않고 그냥 넘긴다")
    void 빈_줄은_건너뛴다() {
        assertThat(processor.process("")).isNull();
        assertThat(processor.process("   ")).isNull();
        assertThat(processor.process(null)).isNull();
    }

    @Test
    @DisplayName("JSON 이 아닌 줄은 형식 오류로 버려진다")
    void 파싱_불가능한_줄은_형식_오류다() {
        assertThatThrownBy(() -> processor.process("이건 JSON 이 아니다"))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("JSON 파싱 실패");
    }

    @Test
    @DisplayName("필수 필드가 빠진 줄은 형식 오류로 버려진다")
    void 필수_필드_누락은_형식_오류다() {
        String noTicker = """
                {"source":"KRX","biz_date":"2026-07-28","name":"삼성전자","currency":"KRW","raw":{}}""";

        assertThatThrownBy(() -> processor.process(noTicker))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("ticker");
    }

    @Test
    @DisplayName("단축코드가 저장 한도를 넘으면 형식 오류로 버려진다 — 잘라서 저장하면 다른 종목이 된다")
    void 길이_초과는_형식_오류다() {
        String longTicker = """
                {"source":"KRX","biz_date":"2026-07-28","ticker":"012345678901234567890",\
                "name":"긴종목","currency":"KRW","raw":{}}""";

        assertThatThrownBy(() -> processor.process(longTicker))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("길이 초과");
    }

    @Test
    @DisplayName("기준일이 잡 파라미터와 다르면 형식 오류다 — 통과시키면 같은 스냅샷이 중복 적재된다")
    void 기준일_불일치는_형식_오류다() {
        String otherDate = """
                {"source":"KRX","biz_date":"2026-07-27","ticker":"005930","name":"삼성전자",\
                "currency":"KRW","raw":{}}""";

        assertThatThrownBy(() -> processor.process(otherDate))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("기준일 불일치");
    }

    @Test
    @DisplayName("출처가 잡 파라미터의 시장과 다르면 형식 오류다 — 중복 판정 축이 어긋난다")
    void 출처_불일치는_형식_오류다() {
        String otherSource = """
                {"source":"NASDAQ","biz_date":"2026-07-28","ticker":"AAPL","name":"Apple",\
                "currency":"USD","raw":{}}""";

        assertThatThrownBy(() -> processor.process(otherSource))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("출처 불일치");
    }

    @Test
    @DisplayName("기준일 형식이 날짜가 아니면 형식 오류다")
    void 기준일_형식_오류는_형식_오류다() {
        String badDate = """
                {"source":"KRX","biz_date":"20260728","ticker":"005930","name":"삼성전자",\
                "currency":"KRW","raw":{}}""";

        assertThatThrownBy(() -> processor.process(badDate))
                .isInstanceOf(CatalogLineFormatException.class)
                .hasMessageContaining("기준일 형식 오류");
    }
}
