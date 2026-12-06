package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 집계용 피드백 1건 (계약서 v1.5.1-r3 §12). 메모·사용자 식별값은 없다.
 * 수집일·시간대는 근거 수집의 실제 collectedAt 으로 확정된 값이다.
 */
public final class FeedbackRow {
    public final UUID feedbackId;
    public final int sensorNo;
    /** KST 수집일 */
    public final LocalDate collectionDate;
    /** 9·12·15·18 */
    public final int slotStartHour;
    public final FeltTemp feltTemp;
    public final FeltHumidity feltHumidity;
    public final List<Issue> issues;

    public FeedbackRow(UUID feedbackId, int sensorNo, LocalDate collectionDate, int slotStartHour,
                       FeltTemp feltTemp, FeltHumidity feltHumidity, List<Issue> issues) {
        this.feedbackId = Objects.requireNonNull(feedbackId, "feedbackId");
        this.sensorNo = sensorNo;
        this.collectionDate = Objects.requireNonNull(collectionDate, "collectionDate");
        this.slotStartHour = slotStartHour;
        this.feltTemp = Objects.requireNonNull(feltTemp, "feltTemp");
        this.feltHumidity = Objects.requireNonNull(feltHumidity, "feltHumidity");
        this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
    }
}
