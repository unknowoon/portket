package com.portket.app.batch.instrument;

import com.portket.app.domain.InstrumentInbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.item.ItemProcessor;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 수집 결과 한 줄(JSON)을 대기 테이블 행으로 바꾼다.
 *
 * <p>원본 객체는 손실 없이 그대로 보존한다(추출·적재 후 변환). 여기서 하는 것은 필수 필드
 * 확인과 저장 가능 여부 판정뿐이며, 종목 마스터로의 변환 규칙은 머지 스텝의 몫이다.
 *
 * <p>기준일은 잡 파라미터와 일치해야 한다. 불일치를 통과시키면 멱등 키가 회차마다 달라져
 * 같은 스냅샷이 중복 적재된다.
 */
@Slf4j
@RequiredArgsConstructor
public class CatalogLineProcessor implements ItemProcessor<String, InstrumentInbox> {

    private static final int MAX_SOURCE = 20;
    private static final int MAX_TICKER = 20;
    private static final int MAX_NAME = 200;
    private static final int MAX_CURRENCY = 3;
    private static final int MAX_ISIN = 20;

    private final ObjectMapper objectMapper;
    private final String expectedSource;
    private final LocalDate expectedBizDate;

    @Override
    public InstrumentInbox process(String line) {
        if (line == null || line.isBlank()) {
            return null;
        }

        JsonNode node;
        try {
            node = objectMapper.readTree(line);
        } catch (Exception e) {
            throw new CatalogLineFormatException("JSON 파싱 실패: " + abbreviate(line), e);
        }
        if (!node.isObject()) {
            throw new CatalogLineFormatException("객체가 아닌 줄: " + abbreviate(line));
        }

        String source = required(node, "source", MAX_SOURCE);
        String ticker = required(node, "ticker", MAX_TICKER);
        String name = required(node, "name", MAX_NAME);
        String currency = required(node, "currency", MAX_CURRENCY);
        String isin = optional(node, "isin", MAX_ISIN);
        LocalDate bizDate = parseBizDate(node);

        if (!expectedBizDate.equals(bizDate)) {
            throw new CatalogLineFormatException(
                    "기준일 불일치 — 잡 파라미터=%s 수집 결과=%s ticker=%s"
                            .formatted(expectedBizDate, bizDate, ticker));
        }
        // 출처가 잡 파라미터의 시장과 어긋나면 적재 스텝이 미리 올려둔 기존 키 집합과 축이 달라져
        // 중복 판정이 헛돈다. 계약 위반으로 보고 해당 줄을 버린다.
        if (!expectedSource.equals(source)) {
            throw new CatalogLineFormatException(
                    "출처 불일치 — 잡 파라미터=%s 수집 결과=%s ticker=%s"
                            .formatted(expectedSource, source, ticker));
        }

        JsonNode raw = node.get("raw");
        String rawJson = (raw == null || raw.isNull()) ? "{}" : raw.toString();

        return InstrumentInbox.builder()
                .source(source)
                .bizDate(bizDate)
                .ticker(ticker)
                .name(name)
                .currency(currency)
                .isin(isin)
                .rawJson(rawJson)
                .build();
    }

    private static LocalDate parseBizDate(JsonNode node) {
        String value = required(node, "biz_date", 10);
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new CatalogLineFormatException("기준일 형식 오류: " + value, e);
        }
    }

    private static String required(JsonNode node, String field, int maxLength) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual() || value.asText().isBlank()) {
            throw new CatalogLineFormatException("필수 필드 누락: " + field);
        }
        String text = value.asText().trim();
        if (text.length() > maxLength) {
            throw new CatalogLineFormatException(
                    "필드 길이 초과 — %s=%d (허용 %d)".formatted(field, text.length(), maxLength));
        }
        return text;
    }

    /** 미국 상장 종목은 국제증권식별번호를 주지 않는 경우가 많아 없어도 통과시킨다. */
    private static String optional(JsonNode node, String field, int maxLength) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual() || value.asText().isBlank()) {
            return null;
        }
        String text = value.asText().trim();
        // 길이만 넘는 부가 필드 때문에 줄 전체를 버리지 않는다 — 식별자 본체는 대기 행의 필수 정보가 아니다.
        return text.length() > maxLength ? null : text;
    }

    private static String abbreviate(String line) {
        return line.length() <= 120 ? line : line.substring(0, 120) + "...";
    }
}
