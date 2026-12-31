package com.portket.app.repository.jooq;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.dto.InstrumentListInqInput;
import com.portket.app.dto.InstrumentListInqOutput;
import com.portket.app.dto.http.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Result;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

import java.util.List;

import static com.portket.jooq.generated.Tables.INSTRUMENTS;

@Repository
@RequiredArgsConstructor
public class InstrumentJooqQuery {

    // JOOQ generated code 재생성 전까지 신규 분류 컬럼은 raw field 로 접근한다.
    // 재생성(./gradlew generateJooq -PjooqGenerate=true) 후에는 INSTRUMENTS.ASSET_CLASS 등으로 치환한다.
    private static final Field<String> ASSET_CLASS = DSL.field("asset_class", String.class);
    private static final Field<String> SECTOR      = DSL.field("sector", String.class);
    private static final Field<String> REGION      = DSL.field("region", String.class);

    private final DSLContext dsl;

    public PaginatedResponse<InstrumentListInqOutput> list(InstrumentListInqInput input) {

        int page = input.getPage();
        int size = input.getSize();
        int offset = (page - 1) * size;

        Condition condition = DSL.trueCondition();

        if (StringUtils.isNotBlank(input.getCountry())) {
            condition = condition.and(INSTRUMENTS.COUNTRY.eq(input.getCountry()));
        }
        if (StringUtils.isNotBlank(input.getMarket())) {
            condition = condition.and(INSTRUMENTS.MARKET.eq(input.getMarket()));
        }
        if (input.getAssetClass() != null) {
            condition = condition.and(ASSET_CLASS.eq(input.getAssetClass().name()));
        }
        if (input.getSector() != null) {
            condition = condition.and(SECTOR.eq(input.getSector().name()));
        }
        if (input.getRegion() != null) {
            condition = condition.and(REGION.eq(input.getRegion().name()));
        }

        int totalCount = dsl.selectCount().from(INSTRUMENTS).where(condition).fetchOneInto(Integer.class);

        Result<Record> records = dsl.select()
                .from(INSTRUMENTS)
                .where(condition)
                .limit(size)
                .offset(offset)
                .fetch();

        List<InstrumentListInqOutput> data = records.stream()
                .map(record -> InstrumentListInqOutput.builder()
                        .id(record.get(INSTRUMENTS.ID))
                        .name(record.get(INSTRUMENTS.NAME))
                        .ticker(record.get(INSTRUMENTS.TICKER))
                        .country(record.get(INSTRUMENTS.COUNTRY))
                        .market(record.get(INSTRUMENTS.MARKET))
                        .currency(record.get(INSTRUMENTS.CURRENCY))
                        .currentPrice(record.get(INSTRUMENTS.CURRENT_PRICE))
                        .assetClass(parseEnum(record.get(ASSET_CLASS), AssetClass.class))
                        .sector(parseEnum(record.get(SECTOR), Sector.class))
                        .region(parseEnum(record.get(REGION), Region.class))
                        .build()
                )
                .toList();

        int totalPage = (int) Math.ceil((double) totalCount / size);

        return PaginatedResponse.<InstrumentListInqOutput>builder().page(page).totalPage(totalPage).data(data).build();
    }

    private static <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        if (value == null || value.isBlank()) return null;
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
