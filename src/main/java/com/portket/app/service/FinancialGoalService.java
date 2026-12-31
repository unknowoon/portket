package com.portket.app.service;

import com.portket.app.domain.FinancialGoal;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.FinancialGoalInput;
import com.portket.app.dto.FinancialGoalOutput;
import com.portket.app.repository.FinancialGoalRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * 금전적 목표 CRUD. {@link FinancialGoal} 참조.
 *
 * 모든 메서드는 SecurityUtils 의 현재 사용자만 접근.
 * 시간 의존 검증(deadline >= today) 은 Clock 주입으로 결정성 확보.
 */
@Service
@RequiredArgsConstructor
public class FinancialGoalService {

    private final FinancialGoalRepository repository;
    private final PortfolioRepository portfolioRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<FinancialGoalOutput> list() {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        return repository.findByUserIdOrderByDeadlineAsc(userId).stream()
                .map(FinancialGoalOutput::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public FinancialGoalOutput get(Long id) {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        FinancialGoal goal = repository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "목표를 찾을 수 없습니다."));
        return FinancialGoalOutput.from(goal);
    }

    @Transactional
    public FinancialGoalOutput create(FinancialGoalInput input) {
        validate(input);
        User user = SecurityUtils.getCurrentUserOrThrow();

        repository.findByUserIdAndName(user.getId(), input.getName()).ifPresent(g -> {
            throw new BizException(ErrorCode.INVALID_INPUT, "이미 같은 이름의 목표가 있습니다.");
        });

        Portfolio portfolio = resolvePortfolio(user, input.getPortfolioName());

        FinancialGoal goal = FinancialGoal.builder()
                .user(user)
                .portfolio(portfolio)
                .name(input.getName())
                .targetAmount(input.getTargetAmount())
                .currency(input.getCurrency())
                .deadline(input.getDeadline())
                .monthlyPlan(input.getMonthlyPlan())
                .build();
        return FinancialGoalOutput.from(repository.save(goal));
    }

    @Transactional
    public FinancialGoalOutput update(Long id, FinancialGoalInput input) {
        validate(input);
        User user = SecurityUtils.getCurrentUserOrThrow();

        FinancialGoal goal = repository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "목표를 찾을 수 없습니다."));

        // 이름이 바뀌면 중복 확인. 같은 사용자 내 다른 행과 충돌 금지.
        if (!goal.getName().equals(input.getName())) {
            repository.findByUserIdAndName(user.getId(), input.getName()).ifPresent(other -> {
                throw new BizException(ErrorCode.INVALID_INPUT,
                        "이미 같은 이름의 목표가 있습니다.");
            });
        }

        Portfolio portfolio = resolvePortfolio(user, input.getPortfolioName());

        goal.setName(input.getName());
        goal.setPortfolio(portfolio);
        goal.setTargetAmount(input.getTargetAmount());
        goal.setCurrency(input.getCurrency());
        goal.setDeadline(input.getDeadline());
        goal.setMonthlyPlan(input.getMonthlyPlan());

        return FinancialGoalOutput.from(goal);
    }

    @Transactional
    public void delete(Long id) {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        FinancialGoal goal = repository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "목표를 찾을 수 없습니다."));
        repository.delete(goal);
    }

    private void validate(FinancialGoalInput input) {
        if (input.getTargetAmount() == null || input.getTargetAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(ErrorCode.INVALID_INPUT, "targetAmount 는 0 보다 커야 합니다");
        }
        LocalDate today = LocalDate.now(clock);
        if (input.getDeadline() == null || input.getDeadline().isBefore(today)) {
            throw new BizException(ErrorCode.INVALID_INPUT,
                    "deadline 은 오늘(" + today + ") 이상이어야 합니다");
        }
        if (input.getMonthlyPlan() != null && input.getMonthlyPlan().signum() < 0) {
            throw new BizException(ErrorCode.INVALID_INPUT, "monthlyPlan 은 음수일 수 없습니다");
        }
    }

    private Portfolio resolvePortfolio(User user, String portfolioName) {
        if (StringUtils.isEmpty(portfolioName)) return null;
        return portfolioRepository.findByUserAndName(user, portfolioName)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND,
                        "포트폴리오를 찾을 수 없습니다."));
    }
}
