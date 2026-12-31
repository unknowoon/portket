package com.portket.app.service;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 거래 원장 변경이 확정된 뒤 해당 사용자의 NAV 조회만 다시 계산하게 한다. */
@Service
@RequiredArgsConstructor
public class NavSeriesCacheInvalidator {

    private final CacheManager cacheManager;

    public void invalidateAfterCommit(Long userId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate(userId);
                }
            });
        } else {
            invalidate(userId);
        }
    }

    private void invalidate(Long userId) {
        Cache cache = cacheManager.getCache("navSeries");
        if (cache == null) return;
        // NavSeriesService.getSeries의 key 계약. 다른 사용자의 캐시를 비우지 않는다.
        for (NavRange range : NavRange.values()) {
            for (Benchmark benchmark : Benchmark.values()) {
                for (NavInterval interval : NavInterval.values()) {
                    cache.evictIfPresent(userId + "|ALL|" + range.name()
                            + "|" + benchmark.name() + "|" + interval.name());
                }
            }
        }
    }
}
