package com.portket.aspect;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 요청별로 소요 시간과 처리 결과만 기록한다. */
@Aspect
@Component
@Slf4j
public class Logging {

    @Around("within(com.portket.app.controller..*)")
    public Object measure(ProceedingJoinPoint call) throws Throwable {
        UUID requestId = UUID.randomUUID();
        long start = System.nanoTime();
        boolean completed = false;
        try {
            Object result = call.proceed();
            completed = true;
            return result;
        } finally {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("requestId={} outcome={} elapsedMs={}",
                    requestId, completed ? "returned" : "exception", elapsedMs);
        }
    }
}
