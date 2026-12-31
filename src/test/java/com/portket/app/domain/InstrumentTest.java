package com.portket.app.domain;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Instrument 분류 업데이트 단위 테스트")
class InstrumentTest {

    @Test
    @DisplayName("updateClassification - 3개 필드 모두 갱신")
    void updatesAllFields() {
        Instrument i = defaultInstrument();

        i.updateClassification(AssetClass.ETF, Sector.REAL_ESTATE, Region.US);

        assertThat(i.getAssetClass()).isEqualTo(AssetClass.ETF);
        assertThat(i.getSector()).isEqualTo(Sector.REAL_ESTATE);
        assertThat(i.getRegion()).isEqualTo(Region.US);
    }

    @Test
    @DisplayName("updateClassification - sector/region NULL 허용")
    void allowsNullSectorAndRegion() {
        Instrument i = defaultInstrument();

        i.updateClassification(AssetClass.CASH, null, null);

        assertThat(i.getAssetClass()).isEqualTo(AssetClass.CASH);
        assertThat(i.getSector()).isNull();
        assertThat(i.getRegion()).isNull();
    }

    @Test
    @DisplayName("updateClassification - assetClass NULL 은 예외")
    void rejectsNullAssetClass() {
        Instrument i = defaultInstrument();

        assertThatThrownBy(() -> i.updateClassification(null, Sector.TECHNOLOGY, Region.US))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Instrument defaultInstrument() {
        return Instrument.builder()
                .name("Apple")
                .ticker("AAPL")
                .country("US")
                .market("NASDAQ")
                .currency(Currency.USD)
                .currentPrice(new BigDecimal("100"))
                .assetClass(AssetClass.STOCK)
                .sector(Sector.TECHNOLOGY)
                .region(Region.US)
                .build();
    }
}
