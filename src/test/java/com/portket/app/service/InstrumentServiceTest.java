package com.portket.app.service;

import com.portket.app.dto.InstrumentListInqInput;
import com.portket.app.dto.InstrumentListInqOutput;
import com.portket.app.dto.InstrumentOutput;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.dto.http.PaginatedResponse;
import com.portket.app.finder.InstrumentFinder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("InstrumentService 테스트")
class InstrumentServiceTest {

    @Mock
    private InstrumentFinder instrumentFinder;

    @InjectMocks
    private InstrumentService instrumentService;

    @Test
    @DisplayName("list() — InstrumentFinder.list() 위임 확인")
    void list_DelegatesToFinder() {
        InstrumentListInqInput input = InstrumentListInqInput.builder()
                .country("US")
                .market("NASDAQ")
                .build();

        PaginatedResponse<InstrumentListInqOutput> expected = PaginatedResponse.<InstrumentListInqOutput>builder()
                .page(0)
                .size(10)
                .totalPage(1)
                .totalElements(1)
                .data(List.of(InstrumentListInqOutput.builder()
                        .id(1L)
                        .ticker("AAPL")
                        .name("Apple Inc.")
                        .country("US")
                        .market("NASDAQ")
                        .currency("USD")
                        .currentPrice(new BigDecimal("150.00"))
                        .build()))
                .build();

        when(instrumentFinder.list(input)).thenReturn(expected);

        PaginatedResponse<InstrumentListInqOutput> result = instrumentService.list(input);

        assertThat(result).isSameAs(expected);
        verify(instrumentFinder, times(1)).list(input);
    }

    @Test
    @DisplayName("get() — InstrumentFinder.get() 위임 확인")
    void get_DelegatesToFinder() {
        InstrumentOutput expected = InstrumentOutput.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .country("US")
                .market("NASDAQ")
                .currency("USD")
                .currentPrice(new BigDecimal("150.00"))
                .build();

        when(instrumentFinder.get("AAPL")).thenReturn(expected);

        InstrumentOutput result = instrumentService.get("AAPL");

        assertThat(result).isSameAs(expected);
        verify(instrumentFinder, times(1)).get("AAPL");
    }

    @Test
    @DisplayName("getLike() — 결과를 ListResponse로 래핑하는지 확인")
    void getLike_WrapsResultInListResponse() {
        List<InstrumentOutput> finderResult = List.of(
                InstrumentOutput.builder().id(1L).ticker("AAPL").name("Apple Inc.").build(),
                InstrumentOutput.builder().id(2L).ticker("AMZN").name("Amazon.com Inc.").build()
        );

        when(instrumentFinder.getLike("A")).thenReturn(finderResult);

        ListResponse<InstrumentOutput> result = instrumentService.getLike("A");

        assertThat(result.getTotalElements()).isEqualTo(2);
        assertThat(result.getData()).hasSize(2);
        assertThat(result.getData()).isSameAs(finderResult);
        verify(instrumentFinder, times(1)).getLike("A");
    }

    @Test
    @DisplayName("getLike() — 결과 없을 때 빈 ListResponse")
    void getLike_EmptyResult() {
        when(instrumentFinder.getLike("XYZ")).thenReturn(List.of());

        ListResponse<InstrumentOutput> result = instrumentService.getLike("XYZ");

        assertThat(result.getTotalElements()).isEqualTo(0);
        assertThat(result.getData()).isEmpty();
    }
}
