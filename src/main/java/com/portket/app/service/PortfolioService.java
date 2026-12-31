package com.portket.app.service;

import com.portket.app.constant.ComponentType;
import com.portket.app.domain.*;
import com.portket.app.dto.*;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.finder.TagFinder;
import com.portket.app.repository.DividendRepository;
import com.portket.app.repository.FinancialGoalRepository;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.exception.BizException;
import com.portket.exception.PortfolioInputException;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.portket.app.constant.ComponentType.INSTRUMENT;
import static com.portket.app.constant.ComponentType.TAG;
import static com.portket.exception.ErrorCode.INVALID_REQUEST;
import static com.portket.exception.ErrorCode.NOT_NULL;

@Service
@RequiredArgsConstructor
public class PortfolioService {

    private final PortfolioRepository portfolioRepository;
    private final PortfolioFinder portfolioFinder;
    private final InstrumentFinder instrumentFinder;
    private final TagFinder tagFinder;
    private final HoldingRepository holdingRepository;
    private final TransactionRepository transactionRepository;
    private final GoalRepository goalRepository;
    private final FinancialGoalRepository financialGoalRepository;
    private final DividendRepository dividendRepository;

    @Transactional
    public void createPortfolio(PortfolioInput input) {

        // 첫 포트폴리오는 종목·태그 목표를 정하기 전에 만들 수 있다.
        // 자산군 배분 목표는 Goal에 별도로 저장하며 태그로 대신 만들지 않는다.
        if (!input.getComponents().isEmpty()) {
            validTotalWeight(input.getComponents());
        }

        User user = SecurityUtils.getCurrentUserOrThrow();

        validNameDup(input.getName());

        Portfolio portfolio = Portfolio.builder()
                .name(input.getName())
                .user(user)
                .build();

        addPortfolioComponent(input.getComponents(), portfolio, user);

        portfolioRepository.save(portfolio);
    }

    private void validNameDup(String name) {
        if (StringUtils.isEmpty(name)) {
            throw new BizException("필수입력", NOT_NULL, "");
        }
        User user = SecurityUtils.getCurrentUserOrThrow();
        portfolioRepository.findByUserAndName(user, name).ifPresent(portfolio -> {
            throw new IllegalArgumentException("Already exist portfolio");
        });
    }

    @Transactional
    public void updateWeight(PortfolioInput input) {

        validTotalWeight(input.getComponents());

        User user = SecurityUtils.getCurrentUserOrThrow();

        Portfolio portfolio = portfolioFinder.validOwner(input.getName(), user);

        portfolio.getPortfolioInstruments().clear();
        portfolio.getPortfolioTags().clear();
        portfolioRepository.saveAndFlush(portfolio);

        addPortfolioComponent(input.getComponents(), portfolio, user);
    }

    private void addPortfolioComponent(List<PortfolioComponentRequest> input, Portfolio portfolio, User user) {

        List<PortfolioTag> tags = new ArrayList<>();
        List<PortfolioInstrument> instruments = new ArrayList<>();

        input.forEach(
                component -> {

                    if (StringUtils.isEmpty(component.getComponentType().toString()) || !Arrays.asList(ComponentType.values()).contains(component.getComponentType())) {
                        throw new IllegalArgumentException("Not exist component type");
                    }
                    if (StringUtils.isEmpty(component.getName())) {
                        throw new IllegalArgumentException("Not exist component name");
                    }

                    if (TAG.equals(component.getComponentType())) {
                        Tag tag = tagFinder.validOwner(component.getName(), user);
                        PortfolioTag tagComponent = PortfolioTag.builder()
                                .portfolio(portfolio)
                                .tag(tag)
                                .weight(component.getWeight())
                                .build();
                        tags.add(tagComponent);
                    } else if (INSTRUMENT.equals(component.getComponentType())) {
                        Instrument instrument = instrumentFinder.validTicker(component.getName());

                        PortfolioInstrument instrumentComponent = PortfolioInstrument.builder()
                                .portfolio(portfolio)
                                .instrument(instrument)
                                .weight(component.getWeight())
                                .build();
                        instruments.add(instrumentComponent);
                    } else {
                        throw new IllegalArgumentException("Unknown component type: " + component.getComponentType());
                    }
                }
        );
        portfolio.getPortfolioInstruments().addAll(instruments);
        portfolio.getPortfolioTags().addAll(tags);
    }

    private static void validTotalWeight(List<PortfolioComponentRequest> input) {
        // 입력값 검증
        BigDecimal totalWeight = input.stream()
                .map(PortfolioComponentRequest::getWeight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalWeight.compareTo(BigDecimal.valueOf(100)) != 0) {
            throw PortfolioInputException.invalidTotalWeight();
        }
    }

    /**
     * 포트폴리오 시각 메타(emoji/color/riskProfile/riskScore) 부분 갱신.
     * 모든 필드가 null 이면 무의미한 호출이므로 거부한다.
     * Dirty checking 으로 트랜잭션 commit 시 UPDATE 발행 — save() 명시 호출 불필요.
     */
    @Transactional
    public void updateMeta(String name, PortfolioMetaInput input) {
        if (input.getEmoji() == null
                && input.getColor() == null
                && input.getRiskProfile() == null
                && input.getRiskScore() == null) {
            throw new IllegalArgumentException("At least one meta field must be provided");
        }
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwner(name, user);
        portfolio.updateVisualMeta(
                input.getEmoji(),
                input.getColor(),
                input.getRiskProfile(),
                input.getRiskScore()
        );
    }

    /**
     * id 기반 비중·이름 갱신.
     * 이름이 기존과 다르면 (user_id, new_name) 중복 검증 후 rename.
     * components 는 기존과 동일하게 전체 재구성.
     */
    @Transactional
    public void updateById(Long id, PortfolioInput input) {
        validTotalWeight(input.getComponents());
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwnerById(id, user);

        String newName = input.getName();
        if (newName != null && !newName.equals(portfolio.getName())) {
            if (StringUtils.isEmpty(newName)) {
                throw new BizException("필수입력", NOT_NULL, "");
            }
            portfolioRepository.findByUserAndName(user, newName).ifPresent(other -> {
                if (!other.getId().equals(id)) {
                    throw new IllegalArgumentException("Already exist portfolio");
                }
            });
            portfolio.rename(newName);
        }

        portfolio.getPortfolioInstruments().clear();
        portfolio.getPortfolioTags().clear();
        portfolioRepository.saveAndFlush(portfolio);

        addPortfolioComponent(input.getComponents(), portfolio, user);
    }

    @Transactional(readOnly = true)
    public DataResponse<PortfolioOutput> getById(Long id) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        PortfolioOutput data = portfolioFinder.getById(id, user);
        return DataResponse.<PortfolioOutput>builder().data(data).inqYn(data != null).build();
    }

    @Transactional(readOnly = true)
    public ListResponse<PortfolioMemberOutput> getMembers(String name) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        List<PortfolioMemberOutput> members = portfolioFinder.getMembers(name, user);
        return ListResponse.<PortfolioMemberOutput>builder()
                .data(members).totalElements(members.size()).build();
    }

    @Transactional
    public void deletePortfolio(String name) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwner(name, user);

        if (holdingRepository.existsByPortfolioAndQuantityNot(portfolio, BigDecimal.ZERO)) {
            throw new BizException(INVALID_REQUEST, "보유 수량이 남아 있는 포트폴리오는 삭제할 수 없습니다.");
        }
        if (transactionRepository.existsByPortfolio(portfolio)) {
            throw new BizException(INVALID_REQUEST, "거래 내역이 남아 있는 포트폴리오는 삭제할 수 없습니다.");
        }
        if (goalRepository.existsByPortfolio(portfolio) || financialGoalRepository.existsByPortfolio(portfolio)) {
            throw new BizException(INVALID_REQUEST, "목표가 연결된 포트폴리오는 삭제할 수 없습니다.");
        }
        if (dividendRepository.existsByPortfolio(portfolio)) {
            throw new BizException(INVALID_REQUEST, "배당 내역이 남아 있는 포트폴리오는 삭제할 수 없습니다.");
        }

        try {
            // 거래 삭제로 남은 0수량 집계만 정리한다. 검사 뒤 수량이 바뀐 행도 삭제하지 않는다.
            holdingRepository.deleteZeroQuantityByPortfolio(portfolio);
            portfolioRepository.delete(portfolio);
            // 동시 등록된 연관 데이터의 FK 충돌도 명시적으로 거절하고 정리를 함께 롤백한다.
            portfolioRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new BizException(INVALID_REQUEST, "연결된 데이터가 남아 있어 포트폴리오를 삭제할 수 없습니다.");
        }
    }

    @Transactional(readOnly = true)
    public ListResponse<PortfolioOutput> listPortfolio(String name) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        List<PortfolioOutput> output = portfolioFinder.listPortfoliosWithName(name, user.getId());
        return ListResponse.<PortfolioOutput>builder().data(output).totalElements(output.size()).build();
    }

    @Transactional(readOnly = true)
    public DataResponse<PortfolioOutput> get(String name) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        PortfolioOutput data = portfolioFinder.get(name, user);
        return DataResponse.<PortfolioOutput>builder().data(data).inqYn(data != null).build();
    }
}
