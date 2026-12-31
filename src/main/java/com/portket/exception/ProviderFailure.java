package com.portket.exception;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientResponseException;

/** 시세 제공자의 본문이나 URL은 제외하고 확인 가능한 HTTP 상태 코드만 전달한다. */
public final class ProviderFailure {
    private ProviderFailure() {}

    public static String history(Throwable failure) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
        if (cause instanceof RestClientResponseException http && http.getStatusCode().isError()) {
            return status(http.getStatusCode().value());
        }
        for (HttpStatus code : HttpStatus.values()) {
            if (code.isError() && (code.value() + " " + code.getReasonPhrase()).equals(cause.getMessage())) {
                return status(code.value());
            }
        }
        return "Price history unavailable";
    }

    private static String status(int code) {
        return "Price history unavailable (HTTP " + code + ")";
    }
}
