package com.opensrc.cet.results;

import com.opensrc.cet.analysis.SiteAggregator;
import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.analysis.SiteAggregator.Status;
import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.FeedbackRow;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.Sample;
import com.opensrc.cet.data.SlotResponseCount;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 환경 개선 결과 화면의 데이터 (② 이승찬, AG-4·AG-5).
 *
 * <p>③의 getAnalysisInputs 결과를 ④의 {@link SiteAggregator#aggregateSites}에 그대로 넘긴다.
 * 중앙값·비율·후보 판정은 다시 계산하지 않는다 (계약서 §12). 목록과 상세가 같은 결과를 쓴다.
 */
public final class SiteResults {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 시간대 8개 (00·03·…·21시 시작, 3시간씩) */
    public static final int SLOTS_PER_SITE = 8;

    private SiteResults() {
    }

    /** 조회일(KST). 집계 기간은 이 날짜 포함 최근 14일 */
    public static LocalDate asOfDate(Instant now) {
        return now.atZone(KST).toLocalDate();
    }

    /** ④ 집계에 팀 DB 데이터 형식을 연결한다. 34곳 × 4구간 = 136개, 센서 번호·구간 순 */
    public static List<SiteSlot<Issue>> aggregate(LocalDate asOfDate, AnalysisInputs inputs) {
        // responseN·needsFeedback 은 ③ SQL 공통 집계 값을 그대로 쓴다 (34곳 × 4구간 전부 필요)
        return SiteAggregator.<Sample, FeedbackRow, SlotResponseCount, Issue>aggregateSites(asOfDate,
                inputs.samples, inputs.feedbacks, inputs.responseCounts,
                (a, s) -> a.addSample(s.sensorNo, s.measuredAt, s.temperatureC, s.humidityRh),
                (a, f) -> a.addFeedback(f.feedbackId, f.sensorNo, f.collectionDate, f.slotStartHour,
                        f.feltTemp.name(), f.feltHumidity.name(), f.issues),
                (a, c) -> a.addResponseCount(c.sensorNo, c.slotStartHour, c.responseN, c.needsFeedback));
    }

    /** 지점 하나의 4개 시간대 */
    public static final class SiteGroup {
        public final int sensorNo;
        /** 00·03·06·09·12·15·18·21시 순 */
        public final List<SiteSlot<Issue>> slots;
        public final int candidateSlots;
        public final int totalResponses;

        SiteGroup(int sensorNo, List<SiteSlot<Issue>> slots) {
            this.sensorNo = sensorNo;
            this.slots = Collections.unmodifiableList(new ArrayList<>(slots));
            int candidates = 0;
            int responses = 0;
            for (SiteSlot<Issue> slot : slots) {
                if (slot.status == Status.CANDIDATE) {
                    candidates++;
                }
                responses += slot.responseN;
            }
            this.candidateSlots = candidates;
            this.totalResponses = responses;
        }
    }

    /**
     * 지점별로 묶는다 (AG-4). candidatesOnly 면 점검 후보 시간대가 하나 이상인 지점만 남긴다.
     * 지점 순서는 센서 번호순이다.
     */
    public static List<SiteGroup> group(List<SiteSlot<Issue>> slots, boolean candidatesOnly) {
        List<SiteGroup> groups = new ArrayList<>();
        List<SiteSlot<Issue>> current = new ArrayList<>();
        int currentSensor = -1;
        for (SiteSlot<Issue> slot : slots) {
            if (slot.sensorNo != currentSensor && !current.isEmpty()) {
                addGroup(groups, currentSensor, current, candidatesOnly);
                current = new ArrayList<>();
            }
            currentSensor = slot.sensorNo;
            current.add(slot);
        }
        if (!current.isEmpty()) {
            addGroup(groups, currentSensor, current, candidatesOnly);
        }
        return Collections.unmodifiableList(groups);
    }

    /** 한 지점의 4개 시간대. 없으면 null */
    public static SiteGroup site(List<SiteSlot<Issue>> slots, int sensorNo) {
        for (SiteGroup group : group(slots, false)) {
            if (group.sensorNo == sensorNo) {
                return group;
            }
        }
        return null;
    }

    private static void addGroup(List<SiteGroup> groups, int sensorNo, List<SiteSlot<Issue>> slots,
                                 boolean candidatesOnly) {
        SiteGroup group = new SiteGroup(sensorNo, slots);
        if (!candidatesOnly || group.candidateSlots > 0) {
            groups.add(group);
        }
    }
}
