package com.portket.exception;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.portket.aspect.Logging;
import jakarta.servlet.RequestDispatcher;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestPrivacyTest {
    private static final String SAMPLE = "sample@example.com";

    @Test
    void providerStatusIsUsefulWithoutTheResponseBody() {
        assertThat(ProviderFailure.history(new RuntimeException("429 Too Many Requests")))
                .isEqualTo("Price history unavailable (HTTP 429)");
        assertThat(ProviderFailure.history(new RuntimeException("429 Too Many Requests " + SAMPLE)))
                .isEqualTo("Price history unavailable");
        assertThat(ProviderFailure.history(new RuntimeException(SAMPLE)))
                .isEqualTo("Price history unavailable");
    }

    @Test
    void requestSummaryOmitsArgumentsReturnValueAndErrorDetails() throws Throwable {
        Logging aspect = new Logging();
        ProceedingJoinPoint target = mock(ProceedingJoinPoint.class);
        IllegalArgumentException failure = new IllegalArgumentException(SAMPLE);
        when(target.proceed()).thenReturn(SAMPLE).thenThrow(failure);

        Logger logger = (Logger) LoggerFactory.getLogger(Logging.class);
        ListAppender<ILoggingEvent> events = new ListAppender<>();
        events.start();
        logger.addAppender(events);
        try {
            assertThat(aspect.measure(target)).isEqualTo(SAMPLE);
            assertThatThrownBy(() -> aspect.measure(target)).isSameAs(failure);
            verify(target, never()).getArgs();
            assertThat(events.list).hasSize(2).allSatisfy(event -> {
                assertThat(event.getFormattedMessage())
                        .matches("requestId=[a-f0-9-]{36} outcome=(returned|exception) elapsedMs=[0-9]+");
                assertThat(event.getThrowableProxy()).isNull();
            });
            assertThat(events.list.get(0).getFormattedMessage()).contains("outcome=returned");
            assertThat(events.list.get(1).getFormattedMessage()).contains("outcome=exception");
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
    }

    @Test
    void servletErrorsUseStandardStatusAndPath() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/portfolios/" + SAMPLE);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);
        request.setAttribute(RequestDispatcher.ERROR_MESSAGE, SAMPLE);
        request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException(SAMPLE));
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, request.getRequestURI());

        CustomErrorController controller = new CustomErrorController();
        ErrorResponse body = controller.handleError(request).getBody();
        assertThat(body.getStatus()).isEqualTo(404);
        assertThat(body.getMessage()).isEqualTo("Not Found");
        assertThat(body.getPath()).isEqualTo("/error");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 999);
        assertThat(controller.handleError(request).getStatusCode().value()).isEqualTo(500);
    }

    @Test
    void responseUsesTheRoutePatternAndKeepsBusinessReasons() {
        String route = "/api/portfolios/{name}";
        MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/api/portfolios/" + SAMPLE);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, route);
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ErrorResponse badInput = handler.handleIllegalArgument(new IllegalArgumentException(SAMPLE), request).getBody();
        assertThat(badInput.getPath()).isEqualTo(route);
        assertThat(badInput.getMessage()).isEqualTo(ErrorCode.INVALID_INPUT.getCustomMessage());

        BizException internal = new BizException(ErrorCode.INTERNAL_SERVER_ERROR, SAMPLE);
        assertThat(handler.bizException(internal, request).getBody().getMessage())
                .isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR.getCustomMessage());

        String reason = "거래 내역이 남아 있는 포트폴리오는 삭제할 수 없습니다.";
        BizException rejected = new BizException(ErrorCode.INVALID_REQUEST, reason);
        assertThat(handler.bizException(rejected, request).getBody().getMessage()).isEqualTo(reason);
        request.removeAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        assertThat(CustomErrorController.route(request)).isEqualTo("/error");
    }
}
