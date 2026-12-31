package com.portket.app.domain;

import com.portket.app.constant.PortfolioRiskProfile;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
// (user_id, name) 조합은 사용자별 유일해야 한다.
// ddl-auto: none 이므로 이 어노테이션은 실제 DB 제약을 만들지 않는다.
// 현재는 PortfolioService.validNameDup 의 read-then-throw 패턴으로만 보장되어
// 동시 INSERT race 에서 중복이 새어나갈 수 있다.
// DB-level UNIQUE 제약은 Flyway 기본 스키마에 포함한다.
@Table(
        name = "portfolios",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_portfolio_user_name",
                columnNames = {"user_id", "name"}
        )
)
public class Portfolio extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name="user_id", nullable=false)
    private User user;

    @Column(length=100, nullable=false)
    private String name;

    // 시각 메타. NULL 허용 — 기존 행 backfill 불필요.
    @Column(length = 8)
    private String emoji;

    @Column(length = 32)
    private String color;

    // 도메인 무결성: ck_portfolio_risk_profile CHECK 제약과 enum 값 일치
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_profile", length = 32)
    private PortfolioRiskProfile riskProfile;

    // 0~100. ck_portfolio_risk_score CHECK 제약으로 범위 강제
    @Column(name = "risk_score")
    private Integer riskScore;

    @OneToMany(mappedBy = "portfolio", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<PortfolioTag> portfolioTags = new ArrayList<>();

    @OneToMany(mappedBy = "portfolio", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<PortfolioInstrument> portfolioInstruments = new ArrayList<>();

    /**
     * 시각 메타 부분 갱신. null 인 인자는 기존 값 보존 — PATCH 의미와 일치.
     */
    public void updateVisualMeta(String emoji, String color,
                                 PortfolioRiskProfile riskProfile, Integer riskScore) {
        if (emoji != null)        this.emoji = emoji;
        if (color != null)        this.color = color;
        if (riskProfile != null)  this.riskProfile = riskProfile;
        if (riskScore != null)    this.riskScore = riskScore;
    }

    /**
     * id 기반 라우팅 시 이름 변경. 호출 측이 (user_id, name) 중복 검증을 선행한 뒤 호출해야 한다.
     */
    public void rename(String newName) {
        this.name = newName;
    }
}