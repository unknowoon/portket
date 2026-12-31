package com.portket.app.constant;

public enum NotificationType {
    REBALANCING_SIGNAL,   // Goal 대비 자산군 편차가 기준치 초과
    DIVIDEND_RECEIVED,    // 배당 수령 이벤트
    GOAL_REACHED,         // 목표 수익률 도달 (향후)
    SYSTEM                // 시스템 공지
}
