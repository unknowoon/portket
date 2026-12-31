package com.portket.app.finder;

import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.Component;
import com.portket.app.dto.PortfolioMemberOutput;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.jooq.PortfolioJooqQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.portket.app.constant.ComponentType.INSTRUMENT;
import static com.portket.app.constant.ComponentType.TAG;

@Service
@RequiredArgsConstructor
public class PortfolioFinder {
    private final PortfolioJooqQuery jooqQuery;
    private final PortfolioRepository portfolioRepository;

    public PortfolioOutput get(String name, User user) {
        Portfolio portfolio = portfolioRepository.findByUserAndName(user, name).orElse(null);
        if (portfolio == null) {
            return null;
        }
        return toOutput(portfolio);
    }

    /**
     * 포트폴리오의 멤버(태그 + 종목) 통합 뷰.
     * portket 의 "한 리스트로 표시" 요구에 맞춰 kind/ref/weight 형태로 평탄화.
     */
    public List<PortfolioMemberOutput> getMembers(String name, User user) {
        Portfolio portfolio = portfolioRepository.findByUserAndName(user, name).orElse(null);
        if (portfolio == null) {
            return List.of();
        }
        List<PortfolioMemberOutput> members = new ArrayList<>();
        portfolio.getPortfolioTags().forEach(t -> members.add(PortfolioMemberOutput.builder()
                .kind(TAG).ref(t.getTag().getName()).weight(t.getWeight()).build()));
        portfolio.getPortfolioInstruments().forEach(i -> members.add(PortfolioMemberOutput.builder()
                .kind(INSTRUMENT).ref(i.getInstrument().getTicker()).weight(i.getWeight()).build()));
        return members;
    }

    public Portfolio validOwner(String name, User user) {
        return portfolioRepository.findByUserAndName(user, name)
                .orElseThrow(() -> new IllegalArgumentException("Not exist portfolio"));
    }

    public Portfolio validOwnerById(Long id, User user) {
        return portfolioRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new IllegalArgumentException("Not exist portfolio"));
    }

    public PortfolioOutput getById(Long id, User user) {
        Portfolio portfolio = portfolioRepository.findByIdAndUser(id, user).orElse(null);
        if (portfolio == null) {
            return null;
        }
        return toOutput(portfolio);
    }

    private PortfolioOutput toOutput(Portfolio portfolio) {
        List<Component> components = new ArrayList<>();
        portfolio.getPortfolioTags().forEach(c -> components.add(Component.builder()
                .componentType(TAG).name(c.getTag().getName()).weight(c.getWeight()).build()));
        portfolio.getPortfolioInstruments().forEach(c -> components.add(Component.builder()
                .componentType(INSTRUMENT).name(c.getInstrument().getName()).weight(c.getWeight()).build()));
        return PortfolioOutput.builder()
                .id(portfolio.getId())
                .name(portfolio.getName())
                .components(components)
                .emoji(portfolio.getEmoji())
                .color(portfolio.getColor())
                .riskProfile(portfolio.getRiskProfile())
                .riskScore(portfolio.getRiskScore())
                .build();
    }

    public List<PortfolioOutput> listPortfoliosWithName(String name, Long userId) {
        // JOOQ 결과는 id/name/components 만 채워져 있고 시각 메타는 비어 있다.
        // PORTFOLIOS 테이블에 emoji/color/risk_profile/risk_score 컬럼이 추가됐지만
        // generated-jooq 가 재생성되기 전까지 raw field 사용을 피하기 위해
        // PK 기반 findAllById 한 번으로 메타를 보강한다 (N+1 회피).
        List<PortfolioOutput> base = jooqQuery.listPortfoliosWithName(name, userId);
        if (base.isEmpty()) {
            return base;
        }

        List<Long> ids = base.stream().map(PortfolioOutput::getId).toList();
        Map<Long, Portfolio> metaMap = portfolioRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Portfolio::getId, Function.identity()));

        return base.stream()
                .map(o -> {
                    Portfolio p = metaMap.get(o.getId());
                    PortfolioOutput.PortfolioOutputBuilder b = PortfolioOutput.builder()
                            .id(o.getId())
                            .name(o.getName())
                            .components(o.getComponents());
                    if (p != null) {
                        b.emoji(p.getEmoji())
                         .color(p.getColor())
                         .riskProfile(p.getRiskProfile())
                         .riskScore(p.getRiskScore());
                    }
                    return b.build();
                })
                .toList();
    }

    public List<Portfolio> getListOwn(User user) {
        return portfolioRepository.findByUser(user);
    }
}
