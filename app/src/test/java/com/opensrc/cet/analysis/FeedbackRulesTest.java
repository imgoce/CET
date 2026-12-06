package com.opensrc.cet.analysis;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.opensrc.cet.analysis.FeedbackRules.ErrorCode.*;
import static org.junit.Assert.*;

/**
 * 계약 v1.5.1-r3 §09: 같은 학생·수집일·센서·3시간대의 유효 근거 30건 이상이면 제출할 수 있다.
 * 10분 제한·하루 3건 제한은 없고, 하루 한도는 피드백 먹이 60개에만 적용된다.
 */
public class FeedbackRulesTest {
    /** 2026-11-24 00:00 KST */
    private static final Instant MIDNIGHT_KST = Instant.parse("2026-11-23T15:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 23);
    /** DAY 18~21시 시간대 안의 제출 시각 (20:30 KST) */
    private static final Instant IN_DAY = MIDNIGHT_KST.minusSeconds(3 * 3600 + 1800);
    private static final int SENSOR = 7;
    private static final int SLOT = 18;
    private static final int ENOUGH = 30;
    private static final UUID USER = UUID.randomUUID();
    private static final UUID FEEDBACK = UUID.randomUUID();
    private static final List<String> NONE = Collections.singletonList("NONE");

    @Test
    public void acceptsValidFeedbackAndPreservesNonBlankMemo() {
        FeedbackRules.Decision result = evaluate(ENOUGH, false, 0, IN_DAY, "HOT", "HUMID",
                Arrays.asList("NO_SHADE", "STRONG_WIND", "ODOR", "NO_SEAT", "OTHER"), " 메모 ");
        assertTrue(result.accepted());
        assertNull(result.errorCode);
        assertEquals(" 메모 ", result.normalizedMemo);
        assertEquals(12, result.awardedFood());
    }

    @Test
    public void rejectsForeignUncreditedTestAndMissingRecords() {
        List<Record> rows = evidence(ENOUGH - 1);
        rows.add(new Record(UUID.randomUUID(), true, true, at(19, 0), SENSOR));          // 다른 학생
        rows.add(new Record(USER, false, true, at(19, 1), SENSOR));                       // 기여 미인정
        rows.add(new Record(USER, true, false, at(19, 2), SENSOR));                       // 테스트 기록
        rows.add(new Record(USER, true, true, at(19, 3), SENSOR + 1));                    // 다른 센서
        rows.add(new Record(USER, true, true, at(15, 0), SENSOR));                        // 다른 시간대
        Set<UUID> ids = FeedbackRules.evidenceIds(USER, SENSOR, DAY, SLOT, rows);
        assertEquals(ENOUGH - 1, ids.size());
        assertEquals(NOT_ELIGIBLE, submitWith(ids.size()).errorCode);

        rows.add(new Record(USER, true, true, at(20, 59), SENSOR));                      // 30번째 유효 근거
        assertTrue(submitWith(FeedbackRules.evidenceIds(USER, SENSOR, DAY, SLOT, rows).size()).accepted());
    }

    @Test
    public void rejectsRecordWithoutOnSiteCollectionTime() {
        List<Record> rows = evidence(ENOUGH - 1);
        rows.add(new Record(USER, true, true, null, SENSOR));
        assertEquals(ENOUGH - 1, FeedbackRules.evidenceIds(USER, SENSOR, DAY, SLOT, rows).size());
    }

    @Test
    public void acceptsUntilKstMidnightAndRequiresThirtyEvidence() {
        // 10분 제한 없음: 같은 KST 수집일이면 자정 직전까지 제출할 수 있다
        assertTrue(evaluate(ENOUGH, false, 0, MIDNIGHT_KST.minusNanos(1), "OK", "OK", NONE, null).accepted());
        assertEquals(FEEDBACK_EXPIRED, evaluate(ENOUGH, false, 0, MIDNIGHT_KST, "OK", "OK", NONE, null).errorCode);
        assertEquals(NOT_ELIGIBLE, submitWith(ENOUGH - 1).errorCode);
        assertTrue(submitWith(ENOUGH).accepted());
    }

    @Test
    public void rejectsExistingFeedbackBeforeCheckingEvidence() {
        assertEquals(FEEDBACK_EXISTS, evaluate(0, true, 60, IN_DAY, "OK", "OK", NONE, null).errorCode);
    }

    @Test
    public void noDailySubmissionLimitOnlyDailyFoodCap() {
        // 하루 몇 건이든 제출은 된다. 먹이만 하루 60개 한도
        assertEquals(12, evaluate(ENOUGH, false, 48, IN_DAY, "OK", "OK", NONE, null).awardedFood());
        assertEquals(6, evaluate(ENOUGH, false, 54, IN_DAY, "OK", "OK", NONE, null).awardedFood());
        FeedbackRules.Decision capped = evaluate(ENOUGH, false, 60, IN_DAY, "OK", "OK", NONE, null);
        assertTrue(capped.accepted());
        assertEquals(0, capped.awardedFood());
        assertEquals(15, evaluate(60, false, 0, IN_DAY, "OK", "OK", NONE, null).awardedFood());
        assertEquals(18, evaluate(90, false, 0, IN_DAY, "OK", "OK", NONE, null).awardedFood());
    }

    @Test
    public void rejectsInvalidFeelingAndIssueInputs() {
        assertInvalid("DRY", "OK", NONE);
        assertInvalid("OK", "HOT", NONE);
        assertInvalid(null, "OK", NONE);
        assertInvalid("OK", null, NONE);
        assertInvalid("OK", "OK", null);
        assertInvalid("OK", "OK", Collections.emptyList());
        assertInvalid("OK", "OK", Collections.singletonList(null));
        assertInvalid("OK", "OK", Collections.singletonList("UNKNOWN"));
        assertInvalid("OK", "OK", Arrays.asList("ODOR", "ODOR"));
    }

    @Test
    public void acceptsNoneOnlyAsSingleIssue() {
        assertTrue(submitWith(ENOUGH).accepted());
        assertInvalid("OK", "OK", Arrays.asList("NONE", "ODOR"));
        assertInvalid("OK", "OK", Arrays.asList("NONE", "NONE"));
    }

    @Test
    public void countsUnicodeCodePointsAndNormalizesBlankMemo() {
        StringBuilder memo = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            memo.appendCodePoint(0x1F600);
        }
        String atLimit = memo.toString();
        assertEquals(atLimit, evaluate(ENOUGH, false, 0, IN_DAY, "OK", "OK", NONE, atLimit).normalizedMemo);
        assertEquals(INVALID_INPUT,
                evaluate(ENOUGH, false, 0, IN_DAY, "OK", "OK", NONE, atLimit + "가").errorCode);
        for (String blank : Arrays.asList(null, "", " \t\r\n 　")) {
            FeedbackRules.Decision result = evaluate(ENOUGH, false, 0, IN_DAY, "OK", "OK", NONE, blank);
            assertTrue(result.accepted());
            assertNull(result.normalizedMemo);
        }
    }

    // ── 도우미 ──────────────────────────────────────────────────

    private void assertInvalid(String temperature, String humidity, List<String> issues) {
        assertEquals(INVALID_INPUT,
                evaluate(ENOUGH, false, 0, IN_DAY, temperature, humidity, issues, null).errorCode);
    }

    private FeedbackRules.Decision submitWith(int evidenceCount) {
        return evaluate(evidenceCount, false, 0, IN_DAY, "OK", "OK", NONE, null);
    }

    private static FeedbackRules.Decision evaluate(int evidenceCount, boolean alreadySubmitted, int dailyFood,
            Instant submittedAt, String temperature, String humidity, List<String> issues, String memo) {
        return FeedbackRules.evaluate(FEEDBACK, USER, SENSOR, DAY, SLOT, evidenceCount, alreadySubmitted,
                dailyFood, temperature, humidity, issues, memo, submittedAt);
    }

    /** DAY 의 KST hour:minute */
    private static Instant at(int hour, int minute) {
        return DAY.atTime(hour, minute).atZone(FeedbackRules.KST).toInstant();
    }

    /** DAY 18~21시, 본인·인정·운영 기록 n건 */
    private static List<Record> evidence(int n) {
        List<Record> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rows.add(new Record(USER, true, true, at(18, 0).plusSeconds(10L * i), SENSOR));
        }
        return rows;
    }

    private static final class Record implements FeedbackRules.EvidenceRecord {
        private final UUID id = UUID.randomUUID();
        private final UUID owner;
        private final boolean credited;
        private final boolean production;
        private final Instant collectedAt;
        private final int sensorNo;

        Record(UUID owner, boolean credited, boolean production, Instant collectedAt, int sensorNo) {
            this.owner = owner;
            this.credited = credited;
            this.production = production;
            this.collectedAt = collectedAt;
            this.sensorNo = sensorNo;
        }

        @Override public UUID collectionId() { return id; }
        @Override public int sensorNo() { return sensorNo; }
        @Override public UUID ownerId() { return owner; }
        @Override public boolean credited() { return credited; }
        @Override public boolean production() { return production; }
        @Override public Instant collectedAt() { return collectedAt; }
    }
}
