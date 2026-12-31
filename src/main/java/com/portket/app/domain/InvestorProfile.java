package com.portket.app.domain;

import com.portket.app.constant.RiskLevel;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(
        name = "investor_profiles",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_investor_profiles_user_id",
                columnNames = {"user_id"}
        )
)
public class InvestorProfile extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "total_score", nullable = false)
    private int totalScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 15, nullable = false)
    private RiskLevel riskLevel;

    // Q1~Q5 답변 점수를 JSON 으로 보존. 예: {"AGE":3,"EXPERIENCE":2,...}
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private String answers;

    @Column(name = "assessed_at", nullable = false)
    private Instant assessedAt;
}
