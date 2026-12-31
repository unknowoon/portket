package com.portket.app.domain;

import com.portket.app.constant.Currency;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 금전적 목표 (얼마를 언제까지). 자산 배분 목표를 다루는 {@link Goal} 과 별개 도메인.
 *
 * 카디널리티: 사용자당 N개 (이름 단위 유니크).
 * portfolio 는 nullable — 특정 포트폴리오에 묶거나 전체 자산에 대해 설정.
 *
 * 불변식:
 * - targetAmount > 0
 * - deadline 은 생성·수정 시점 today 이상
 * - (user_id, name) 유니크 — uq_financial_goal_user_name
 * - 다른 user 의 FinancialGoal 접근 불가
 */
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(
        name = "financial_goals",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_financial_goal_user_name",
                columnNames = {"user_id", "name"}
        )
)
public class FinancialGoal extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "portfolio_id")
    private Portfolio portfolio;

    @Column(length = 100, nullable = false)
    private String name;

    @Column(name = "target_amount", precision = 18, scale = 2, nullable = false)
    private BigDecimal targetAmount;

    @Enumerated(EnumType.STRING)
    @Column(length = 10, nullable = false)
    private Currency currency;

    @Column(nullable = false)
    private LocalDate deadline;

    @Column(name = "monthly_plan", precision = 18, scale = 2)
    private BigDecimal monthlyPlan;
}
