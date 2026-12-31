package com.portket.app.service;

import com.portket.app.dto.record.PublicQuoteListOutput;
import com.portket.app.dto.record.PublicQuoteListOutput.PublicQuoteOutput;
import com.portket.app.service.provider.MarketQuote;
import com.portket.app.service.provider.YahooFinancePriceProvider;
import com.portket.config.CacheConfig;
import com.portket.config.PublicQuoteProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 랜딩(비로그인) 시세 띠.
 *
 * <p>인증 없이 열리는 유일한 시세 경로다. 그래서 세 가지를 지킨다.
 * <ul>
 *   <li>조회 대상은 설정에 등록된 심볼로 한정한다 — 임의 심볼을 통과시키면 외부 API
 *       호출을 누구나 유발할 수 있다.</li>
 *   <li>응답 전체를 짧은 TTL 로 캐시한다 — 요청 수와 무관하게 외부 호출은 TTL 당 1회다.</li>
 *   <li>실패한 심볼은 목록에서 뺀다 — 0 이나 마지막 값으로 채우면 화면이 틀린 시세를
 *       사실처럼 보여준다. 그 자리를 비우는 편이 정직하다.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PublicQuoteService {

    private final YahooFinancePriceProvider yahooProvider;
    private final PublicQuoteProperties properties;

    @Cacheable(value = CacheConfig.PUBLIC_QUOTES_CACHE, key = "'all'")
    public PublicQuoteListOutput quotes() {
        long asOf = System.currentTimeMillis();
        if (!properties.enabled() || properties.symbols() == null) {
            return new PublicQuoteListOutput(asOf, List.of());
        }

        List<PublicQuoteOutput> collected = new ArrayList<>();
        for (PublicQuoteProperties.Symbol configured : properties.symbols()) {
            if (configured == null || configured.symbol() == null || configured.symbol().isBlank()) {
                continue;
            }
            try {
                MarketQuote quote = yahooProvider.getQuote(configured.symbol());
                collected.add(new PublicQuoteOutput(
                        configured.symbol(),
                        configured.label() == null ? configured.symbol() : configured.label(),
                        quote.price(),
                        quote.changePct(),
                        quote.currency()));
            } catch (Exception e) {
                // 한 심볼이 실패해도 나머지는 보여준다. 값을 지어내지 않고 자리를 비운다.
                log.warn("조회에 실패한 시세를 목록에서 제외했습니다.");
            }
        }
        return new PublicQuoteListOutput(asOf, List.copyOf(collected));
    }
}
