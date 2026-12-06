package com.opensrc.cet.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * getAnalysisInputs 결과 (계약서 v1.5.1-r3 §12). 조회일 포함 최근 KST 14일의 운영 데이터.
 * 세 목록은 같은 DB 스냅샷에서 읽는다. 응답 수는 responseCounts 의 SQL 값을 그대로 쓴다.
 */
public final class AnalysisInputs {
    public final List<Sample> samples;
    public final List<FeedbackRow> feedbacks;
    /** 34곳 × 4시간대 공식 응답 수 */
    public final List<SlotResponseCount> responseCounts;

    public AnalysisInputs(List<Sample> samples, List<FeedbackRow> feedbacks,
                          List<SlotResponseCount> responseCounts) {
        this.samples = Collections.unmodifiableList(new ArrayList<>(samples));
        this.feedbacks = Collections.unmodifiableList(new ArrayList<>(feedbacks));
        this.responseCounts = Collections.unmodifiableList(new ArrayList<>(responseCounts));
    }
}
