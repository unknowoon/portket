package com.portket.app.service;

import com.portket.app.constant.RiskLevel;
import com.portket.app.constant.RiskQuestion;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class RiskAssessmentService {

    private static final int MIN_ANSWER = 1;
    private static final int MAX_ANSWER = 4;

    private final InvestorProfileRepository investorProfileRepository;
    private final ObjectMapper objectMapper;

    @Transactional
    public InvestorProfile assess(Map<RiskQuestion, Integer> answers) {
        Map<RiskQuestion, Integer> validated = validateAnswers(answers);
        int totalScore = validated.values().stream().mapToInt(Integer::intValue).sum();
        RiskLevel riskLevel = RiskLevel.fromScore(totalScore);
        String answersJson = toJson(validated);

        User user = SecurityUtils.getCurrentUserOrThrow();
        Instant now = Instant.now();

        InvestorProfile profile = investorProfileRepository.findByUserId(user.getId())
                .orElse(null);

        if (profile == null) {
            profile = InvestorProfile.builder()
                    .user(user)
                    .totalScore(totalScore)
                    .riskLevel(riskLevel)
                    .answers(answersJson)
                    .assessedAt(now)
                    .build();
        } else {
            profile.setTotalScore(totalScore);
            profile.setRiskLevel(riskLevel);
            profile.setAnswers(answersJson);
            profile.setAssessedAt(now);
        }

        return investorProfileRepository.save(profile);
    }

    @Transactional(readOnly = true)
    public InvestorProfile getCurrentProfile() {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        return investorProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new BizException(ErrorCode.INVESTOR_PROFILE_NOT_FOUND, null));
    }

    private Map<RiskQuestion, Integer> validateAnswers(Map<RiskQuestion, Integer> answers) {
        if (answers == null || answers.size() != RiskQuestion.values().length) {
            throw new BizException(ErrorCode.INVALID_RISK_ANSWERS,
                    "문항 " + RiskQuestion.values().length + "개 모두 응답해야 합니다.");
        }
        Map<RiskQuestion, Integer> normalized = new EnumMap<>(RiskQuestion.class);
        for (RiskQuestion q : RiskQuestion.values()) {
            Integer score = answers.get(q);
            if (score == null) {
                throw new BizException(ErrorCode.INVALID_RISK_ANSWERS,
                        "누락된 문항: " + q.name());
            }
            if (score < MIN_ANSWER || score > MAX_ANSWER) {
                throw new BizException(ErrorCode.INVALID_RISK_ANSWERS,
                        q.name() + " 점수는 1~4 범위여야 합니다: " + score);
            }
            normalized.put(q, score);
        }
        return normalized;
    }

    private String toJson(Map<RiskQuestion, Integer> answers) {
        try {
            return objectMapper.writeValueAsString(answers);
        } catch (JsonProcessingException e) {
            log.error("답변을 저장하지 못했습니다.");
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    // 저장된 answers JSON 을 Map 으로 되돌려줄 때 사용 (컨트롤러/DTO 변환용)
    public Map<RiskQuestion, Integer> parseAnswers(String answersJson) {
        try {
            return objectMapper.readValue(answersJson, new TypeReference<Map<RiskQuestion, Integer>>() {});
        } catch (JsonProcessingException e) {
            log.error("답변을 읽지 못했습니다.");
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }
}
