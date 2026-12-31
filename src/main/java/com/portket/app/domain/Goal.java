package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(
        name = "goals",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_goals_user_id",
                columnNames = {"user_id"}
        )
)
public class Goal extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    // 향후 포트폴리오별 Goal 로 확장 시 NOT NULL 로 전환할 수 있도록 nullable 유지
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "portfolio_id")
    private Portfolio portfolio;

    // Map<AssetClass, BigDecimal> 의 JSON 표현. 값 합계 = 1.00 (100%).
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "target_allocation", columnDefinition = "jsonb", nullable = false)
    private String targetAllocation;

    @Column(name = "horizon_months", nullable = false)
    private int horizonMonths;
}
