package com.opensrc.cet.analysis;

import com.opensrc.cet.data.Grant;
import com.opensrc.cet.pet.PetRewards;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class FeedbackRules {
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int MAX_MEMO_CODE_POINTS = 100;
    private static final List<String> TEMPERATURES = Arrays.asList("COLD", "OK", "HOT");
    private static final List<String> HUMIDITIES = Arrays.asList("DRY", "OK", "HUMID");
    private static final List<String> ISSUES = Arrays.asList(
            "NONE", "NO_SHADE", "STRONG_WIND", "ODOR", "NO_SEAT", "OTHER");

    private FeedbackRules() {
    }

    public interface CollectionRecord {
        UUID ownerId();
        boolean credited();
        boolean production();
        Instant collectedAt();
    }

    public interface EvidenceRecord extends CollectionRecord {
        UUID collectionId();
        int sensorNo();
    }

    @Deprecated
    public interface History {
        CollectionRecord findCollection(UUID collectionId);
        boolean feedbackExists(UUID collectionId);
        int acceptedFeedbackCount(UUID userId, LocalDate kstSubmissionDate);
    }

    public enum ErrorCode {
        INVALID_INPUT, NOT_ELIGIBLE, FEEDBACK_EXPIRED, FEEDBACK_EXISTS, @Deprecated DAILY_LIMIT
    }

    /** 8개 구간 시작 시각 (KST 3시간씩, 시작 포함·끝 제외) */
    public static final int[] SLOT_STARTS = {0, 3, 6, 9, 12, 15, 18, 21};

    /** 0~23시 → 그 시각이 속한 구간 시작 (00:00 → 0, 23:59 → 21). 범위 밖이면 -1 */
    public static int slotStart(int kstHour) {
        return kstHour >= 0 && kstHour < 24 ? kstHour / 3 * 3 : -1;
    }

    public static boolean validSlot(int hour) {
        return hour >= 0 && hour == slotStart(hour);
    }

    public static Set<UUID> evidenceIds(UUID userId, int sensorNo, LocalDate collectionDate,
            int slotStartHour, Iterable<? extends EvidenceRecord> records) {
        if (userId == null || !SensorRegistry.isRegistered(sensorNo) || collectionDate == null
                || !validSlot(slotStartHour)) {
            throw new IllegalArgumentException("Invalid evidence group");
        }
        Set<UUID> ids = new LinkedHashSet<>();
        for (EvidenceRecord row : records) {
            if (row.sensorNo() != sensorNo || row.collectionId() == null || !ownedCredit(row, userId)) {
                continue;
            }
            ZonedDateTime local = row.collectedAt().atZone(KST);
            if (collectionDate.equals(local.toLocalDate()) && slotStartHour == slotStart(local.getHour())) {
                ids.add(row.collectionId());
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    public static Decision evaluateSlot(int sensorNo, LocalDate collectionDate, int slotStartHour,
            int evidenceCount, boolean alreadySubmitted, int dailyFeedbackFoodGranted, Instant submittedAt) {
        return evaluateSlot(sensorNo, collectionDate, slotStartHour, evidenceCount, false, alreadySubmitted,
                dailyFeedbackFoodGranted, submittedAt);
    }

    /** §09 r4: 근거 1건 이상이면 제출 가능. 사진 한 장이면 +2, 일일 60개 한도 */
    public static Decision evaluateSlot(int sensorNo, LocalDate collectionDate, int slotStartHour,
            int evidenceCount, boolean withPhoto, boolean alreadySubmitted, int dailyFeedbackFoodGranted,
            Instant submittedAt) {
        if (!SensorRegistry.isRegistered(sensorNo) || collectionDate == null || !validSlot(slotStartHour)
                || submittedAt == null || evidenceCount < 0 || dailyFeedbackFoodGranted < 0
                || dailyFeedbackFoodGranted > PetRewards.DAILY_FEEDBACK_FOOD_LIMIT) {
            return reject(ErrorCode.INVALID_INPUT);
        }
        if (!collectionDate.equals(submittedAt.atZone(KST).toLocalDate())) {
            return reject(ErrorCode.FEEDBACK_EXPIRED);
        }
        if (alreadySubmitted) {
            return reject(ErrorCode.FEEDBACK_EXISTS);
        }
        if (evidenceCount < PetRewards.MIN_FEEDBACK_EVIDENCE) {
            return reject(ErrorCode.NOT_ELIGIBLE);
        }
        return new Decision(null, null, PetRewards.forFeedback(evidenceCount, withPhoto, dailyFeedbackFoodGranted));
    }

    public static Decision evaluate(UUID feedbackId, UUID userId, int sensorNo, LocalDate collectionDate,
            int slotStartHour, int evidenceCount, boolean alreadySubmitted, int dailyFeedbackFoodGranted,
            String feltTemp, String feltHumidity, List<String> issues, String memo, Instant submittedAt) {
        if (feedbackId == null || userId == null || !validForm(feltTemp, feltHumidity, issues, memo)) {
            return reject(ErrorCode.INVALID_INPUT);
        }
        Decision slot = evaluateSlot(sensorNo, collectionDate, slotStartHour, evidenceCount,
                alreadySubmitted, dailyFeedbackFoodGranted, submittedAt);
        if (!slot.accepted()) return slot;
        String normalized = memo != null && memo.codePoints().allMatch(
                cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0x85) ? null : memo;
        return new Decision(null, normalized, slot.grants);
    }

    @Deprecated
    public static Decision evaluate(UUID feedbackId, UUID collectionId, UUID userId,
            String feltTemp, String feltHumidity, List<String> issues, String memo,
            Instant submittedAt, History history) {
        if (feedbackId == null || collectionId == null || userId == null || submittedAt == null
                || !validForm(feltTemp, feltHumidity, issues, memo)) {
            return reject(ErrorCode.INVALID_INPUT);
        }
        CollectionRecord record = history.findCollection(collectionId);
        if (!ownedCredit(record, userId)) return reject(ErrorCode.NOT_ELIGIBLE);
        if (!record.collectedAt().atZone(KST).toLocalDate().equals(submittedAt.atZone(KST).toLocalDate())) {
            return reject(ErrorCode.FEEDBACK_EXPIRED);
        }
        // 단일 수집 기록으로는 근거 부족
        return reject(history.feedbackExists(collectionId) ? ErrorCode.FEEDBACK_EXISTS : ErrorCode.NOT_ELIGIBLE);
    }

    private static boolean ownedCredit(CollectionRecord row, UUID userId) {
        return row != null && userId.equals(row.ownerId()) && row.credited() && row.production()
                && row.collectedAt() != null;
    }

    private static boolean validForm(String temp, String humidity, List<String> issues, String memo) {
        return validAnswers(temp, humidity, issues)
                && (memo == null || memo.codePointCount(0, memo.length()) <= MAX_MEMO_CODE_POINTS);
    }

    static int issueOrder(String issue) {
        return ISSUES.indexOf(issue);
    }

    static boolean validAnswers(String feltTemp, String feltHumidity, List<String> issues) {
        if (!TEMPERATURES.contains(feltTemp) || !HUMIDITIES.contains(feltHumidity)
                || issues == null || issues.isEmpty()) {
            return false;
        }
        Set<String> seen = new HashSet<>();
        for (String issue : issues) {
            if (!ISSUES.contains(issue) || !seen.add(issue)) {
                return false;
            }
        }
        return !seen.contains("NONE") || seen.size() == 1;
    }

    private static Decision reject(ErrorCode error) {
        return new Decision(error, null, Collections.emptyList());
    }

    public static final class Decision {
        public final ErrorCode errorCode;
        public final String normalizedMemo;
        public final List<Grant> grants;

        private Decision(ErrorCode errorCode, String normalizedMemo, List<Grant> grants) {
            this.errorCode = errorCode;
            this.normalizedMemo = normalizedMemo;
            this.grants = grants;
        }

        public boolean accepted() {
            return errorCode == null;
        }

        public int awardedFood() {
            return grants.isEmpty() ? 0 : grants.get(0).food;
        }
    }
}
