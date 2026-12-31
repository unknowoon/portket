package com.portket.app.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDate;

/**
 * collector(외부 Python 프로세스) 가 emit 한 종목 카탈로그 raw 행을 받아두는
 * staging 엔티티. ELT 의미를 보존하기 위해 raw_json 을 통째로 적재해두고,
 * 별도 트랜잭션에서 동작하는 머지 잡이 instruments 테이블로 반영한다.
 *
 * <p>자연키 (source, biz_date, ticker) 는 collector emit 의 멱등성 키와 1:1.
 * 같은 수집을 반복해도 같은 키로 충돌해 중복 적재되지 않는다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(
    name = "instrument_inbox",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_instrument_inbox_source_date_ticker",
        columnNames = {"source", "biz_date", "ticker"}
    )
)
public class InstrumentInbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** collector emit 의 source 그대로(KRX / NASDAQ / NYSE / AMEX). 머지 시 instruments.market 에 매핑. */
    @Column(length = 20, nullable = false)
    private String source;

    /** KST 영업일 라벨(스냅샷 의미론). 멱등성 키의 한 축. */
    @Column(name = "biz_date", nullable = false)
    private LocalDate bizDate;

    @Column(length = 20, nullable = false)
    private String ticker;

    @Column(length = 200, nullable = false)
    private String name;

    @Column(length = 3, nullable = false)
    private String currency;

    /** 미국 listing 은 보통 미제공 — NULL 허용. */
    @Column(length = 20)
    private String isin;

    /** collector emit 의 raw 객체 통째 보존. JSONB 컬럼. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_json", columnDefinition = "jsonb", nullable = false)
    private String rawJson;

    /** DB DEFAULT CURRENT_TIMESTAMP — JPA Auditing 으로도 채워지지만 DB 가 최후 안전망. */
    @CreatedDate
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    /** 머지 잡이 instruments 로 반영한 시각. NULL 이면 미머지. */
    @Column(name = "merged_at")
    private Instant mergedAt;

    /** 머지 잡이 이 행의 instruments 반영을 마쳤음을 표시. 같은 행을 두 번 머지하지 않도록. */
    public void markMerged(Instant at) {
        this.mergedAt = at;
    }
}
