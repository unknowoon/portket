package com.portket.app.domain;

import com.portket.app.constant.AmountKind;
import com.portket.app.constant.ExecutionLabel;
import com.portket.app.constant.IngestionRejectionReason;
import com.portket.app.constant.IngestionSourceChannel;
import com.portket.app.constant.IngestionSourceType;
import com.portket.app.constant.IngestionStatus;
import com.portket.app.constant.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * 거래 인입 후보 staging 엔티티.
 *
 * <p>자연키 {@code (user_id, raw_hash)} 는 정규화 후 SHA-256 hex 기반 멱등성 1차 방어선이다.
 * 같은 본문이 SMS/PUSH/KAKAO 채널로 중복 수신되어도 1건으로 흡수한다.
 *
 * <p>상태 전이: PENDING → CONFIRMED | REJECTED | MERGED | EXPIRED. 만료는 90일 미검수
 * 후보를 백그라운드 잡이 자동 전이한다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@EntityListeners(AuditingEntityListener.class)
@Table(
        name = "transaction_ingestion_candidates",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_transaction_ingestion_candidate_user_hash",
                columnNames = {"user_id", "raw_hash"}
        )
)
public class TransactionIngestionCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 후보의 소유 사용자. 검수·확정 권한 게이트는 컨트롤러 레이어가 이 값으로 검증한다. */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", length = 20, nullable = false)
    private IngestionSourceType sourceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_channel", length = 20, nullable = false)
    private IngestionSourceChannel sourceChannel;

    @Column(name = "source_timezone", length = 40, nullable = false)
    private String sourceTimezone;

    /** PII 마스킹 적용 후 본문. 응답 DTO 에는 절대 노출하지 않는다. */
    @Column(name = "raw_content", columnDefinition = "TEXT", nullable = false)
    private String rawContent;

    @Column(name = "raw_hash", length = 64, nullable = false)
    private String rawHash;

    @Column(name = "parser_version", length = 50, nullable = false)
    private String parserVersion;

    @Column(name = "ticker_or_name", length = 200)
    private String tickerOrName;

    /** 종목 해석 성공 시 instruments 외래키. 미해결 시 NULL + instrument_inbox_id 역참조. */
    @Column(name = "resolved_instrument_id")
    private Long resolvedInstrumentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", length = 15)
    private TransactionType transactionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_label", length = 15)
    private ExecutionLabel executionLabel;

    @Column(name = "quantity", precision = 14, scale = 4)
    private BigDecimal quantity;

    @Column(name = "unit_price_or_amount", precision = 14, scale = 2)
    private BigDecimal unitPriceOrAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "amount_kind", length = 20)
    private AmountKind amountKind;

    @Column(name = "fee_amount", precision = 14, scale = 2, nullable = false)
    private BigDecimal feeAmount;

    @Column(name = "tax_amount", precision = 14, scale = 2, nullable = false)
    private BigDecimal taxAmount;

    @Column(name = "transaction_currency", length = 3, nullable = false)
    private String transactionCurrency;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @Column(name = "confidence_score", precision = 3, scale = 2, nullable = false)
    private BigDecimal confidenceScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 15, nullable = false)
    private IngestionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_reason", length = 30)
    private IngestionRejectionReason rejectionReason;

    /** MERGED 시 흡수 대상 정식 거래 id. */
    @Column(name = "merged_into_transaction_id")
    private Long mergedIntoTransactionId;

    /** 종목 미해결 시 instrument_inbox staging 으로 흘려보낸 행의 역참조. */
    @Column(name = "instrument_inbox_id")
    private Long instrumentInboxId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** 부분 추출 사유 리스트. 검수 화면 보조 표시용. JSONB 직렬화는 서비스 레이어가 책임. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "extraction_warnings", columnDefinition = "jsonb")
    private String extractionWarnings;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    // ─── 도메인 상태 전이 메서드 ───

    /** 사용자가 PATCH 로 보정한 필드를 흡수. 호출 시점에 status=PENDING 이어야 한다. */
    public void amend(String tickerOrName,
                      Long resolvedInstrumentId,
                      TransactionType transactionType,
                      BigDecimal quantity,
                      BigDecimal unitPriceOrAmount,
                      BigDecimal feeAmount,
                      BigDecimal taxAmount,
                      String transactionCurrency,
                      LocalDateTime executedAt) {
        if (this.status != IngestionStatus.PENDING) {
            throw new IllegalStateException("PENDING 상태가 아닌 후보는 보정할 수 없습니다: " + this.status);
        }
        if (tickerOrName != null) this.tickerOrName = tickerOrName;
        if (resolvedInstrumentId != null) this.resolvedInstrumentId = resolvedInstrumentId;
        if (transactionType != null) this.transactionType = transactionType;
        if (quantity != null) this.quantity = quantity;
        if (unitPriceOrAmount != null) this.unitPriceOrAmount = unitPriceOrAmount;
        if (feeAmount != null) this.feeAmount = feeAmount;
        if (taxAmount != null) this.taxAmount = taxAmount;
        if (transactionCurrency != null) this.transactionCurrency = transactionCurrency;
        if (executedAt != null) this.executedAt = executedAt;
    }

    /** 정식 거래로 확정. 호출 전에 컨트롤러·서비스가 PENDING + resolved_instrument_id NOT NULL 게이트를 통과시켜야 한다. */
    public void confirm(Long createdTransactionId, Instant reviewedAt) {
        this.status = IngestionStatus.CONFIRMED;
        this.mergedIntoTransactionId = createdTransactionId;
        this.reviewedAt = reviewedAt;
    }

    public void reject(IngestionRejectionReason reason, Instant reviewedAt) {
        this.status = IngestionStatus.REJECTED;
        this.rejectionReason = reason;
        this.reviewedAt = reviewedAt;
    }

    /** 의미적 중복으로 기존 거래에 흡수. */
    public void mergeInto(Long targetTransactionId, Instant reviewedAt) {
        this.status = IngestionStatus.MERGED;
        this.rejectionReason = IngestionRejectionReason.DUPLICATE;
        this.mergedIntoTransactionId = targetTransactionId;
        this.reviewedAt = reviewedAt;
    }

    /** 만료 잡이 expires_at 경과 후보를 자동 전이. */
    public void expire(Instant reviewedAt) {
        this.status = IngestionStatus.REJECTED;
        this.rejectionReason = IngestionRejectionReason.EXPIRED;
        this.reviewedAt = reviewedAt;
    }
}
