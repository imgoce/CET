package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * submitFeedback 요청 (계약서 v1.5.1-r3 §09). 재시도할 때는 같은 feedbackId 를 쓴다.
 * 근거 건수와 보상은 서버가 직접 계산한다.
 */
public final class FeedbackInput {
    public final UUID feedbackId;
    public final UUID userId;
    public final int sensorNo;
    /** KST 수집일 (getFeedbackSlots 의 collectionDate) */
    public final LocalDate collectionDate;
    /** 0·3·6·9·12·15·18·21 */
    public final int slotStartHour;
    public final FeltTemp feltTemp;
    public final FeltHumidity feltHumidity;
    /** 1개 이상, 중복 없음. NONE 은 단독 선택 */
    public final List<Issue> issues;
    /** 최대 100자(코드포인트). 공백만 있으면 null 로 저장된다 */
    public final String memo;
    /** 첨부 사진 한 장의 저장 키 ('{userId}/{feedbackId}.jpg'). 미첨부면 null (계약서 r4 §09) */
    public final String photoKey;

    public FeedbackInput(UUID feedbackId, UUID userId, int sensorNo, LocalDate collectionDate,
                         int slotStartHour, FeltTemp feltTemp, FeltHumidity feltHumidity,
                         List<Issue> issues, String memo) {
        this(feedbackId, userId, sensorNo, collectionDate, slotStartHour, feltTemp, feltHumidity, issues, memo, null);
    }

    public FeedbackInput(UUID feedbackId, UUID userId, int sensorNo, LocalDate collectionDate,
                         int slotStartHour, FeltTemp feltTemp, FeltHumidity feltHumidity,
                         List<Issue> issues, String memo, String photoKey) {
        this.photoKey = photoKey;
        this.feedbackId = Objects.requireNonNull(feedbackId, "feedbackId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.sensorNo = sensorNo;
        this.collectionDate = Objects.requireNonNull(collectionDate, "collectionDate");
        this.slotStartHour = slotStartHour;
        this.feltTemp = Objects.requireNonNull(feltTemp, "feltTemp");
        this.feltHumidity = Objects.requireNonNull(feltHumidity, "feltHumidity");
        this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
        this.memo = memo;
    }
}
