package com.opensrc.cet.data;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * submitFeedback 성공 결과 (계약서 v1.5.1-r3 §14).
 * 지급 0개면 grants 는 빈 목록이고 awardedFood=0 이다. 응답 수는 그래도 1 늘어난다.
 */
public final class FeedbackResult {
    public final UUID feedbackId;
    public final int sensorNo;
    public final LocalDate collectionDate;
    public final int slotStartHour;
    public final Instant submittedAt;
    /** 제출 당시 확정한 근거 건수 (이후 더 수집해도 바뀌지 않는다) */
    public final int evidenceCount;
    /** 원래 제출일(KST)의 성공 글 수 */
    public final int todayCount;
    /** 이번 실제 지급량 (0 포함) */
    public final int awardedFood;
    /** 반영 직후 당일 피드백 먹이 누계 (0~60) */
    public final int dailyFeedbackFoodGranted;
    /** 같은 센서·시간대의 최근 14일 응답 수: 이 글 반영 직전·직후 */
    public final int responseBefore;
    public final int responseAfter;
    public final List<Grant> grants;
    public final long foodBalance;
    public final boolean replayed;

    public FeedbackResult(UUID feedbackId, int sensorNo, LocalDate collectionDate, int slotStartHour,
                          Instant submittedAt, int evidenceCount, int todayCount, int awardedFood,
                          int dailyFeedbackFoodGranted, int responseBefore, int responseAfter,
                          List<Grant> grants, long foodBalance, boolean replayed) {
        this.feedbackId = Objects.requireNonNull(feedbackId, "feedbackId");
        this.sensorNo = sensorNo;
        this.collectionDate = Objects.requireNonNull(collectionDate, "collectionDate");
        this.slotStartHour = slotStartHour;
        this.submittedAt = Objects.requireNonNull(submittedAt, "submittedAt");
        this.evidenceCount = evidenceCount;
        this.todayCount = todayCount;
        this.awardedFood = awardedFood;
        this.dailyFeedbackFoodGranted = dailyFeedbackFoodGranted;
        this.responseBefore = responseBefore;
        this.responseAfter = responseAfter;
        this.grants = Collections.unmodifiableList(new ArrayList<>(grants));
        this.foodBalance = foodBalance;
        this.replayed = replayed;
    }
}
