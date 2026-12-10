package com.opensrc.cet.pet;

import com.opensrc.cet.data.Grant;
import com.opensrc.cet.data.GrantReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PetRewards {
    /** 계약 r4: 본인 유효 근거 1건부터 제출 */
    public static final int MIN_FEEDBACK_EVIDENCE = 1;
    /** 글에 사진 한 장이 연결되면 더하는 먹이 */
    public static final int PHOTO_BONUS = 2;
    public static final int DAILY_FEEDBACK_FOOD_LIMIT = 60;

    private PetRewards() {}

    public static List<Grant> forCollection(boolean credited, boolean firstSensorDay,
                                            boolean isShadowBefore, boolean quotaReached) {
        if (!credited) return Collections.emptyList();

        List<Grant> grants = new ArrayList<>(2);
        if (firstSensorDay) grants.add(new Grant(GrantReason.FIRST_SENSOR_DAY, 2));
        if (quotaReached) {
            grants.add(isShadowBefore ? new Grant(GrantReason.SHADOW_FIVE, 2)
                    : new Grant(GrantReason.NORMAL_FIVE, 1));
        }
        return Collections.unmodifiableList(grants);
    }

    public static List<Grant> forFeedback(int evidenceCount, int dailyFeedbackFoodGranted) {
        return forFeedback(evidenceCount, false, dailyFeedbackFoodGranted);
    }

    /**
     * 피드백 실제 지급 (§09 r4). min(기본 보상 + 사진 보너스, 60 − 당일 받은 피드백 먹이).
     * 근거 0건이거나 한도를 모두 받았으면 빈 목록(지급 0개)이다.
     */
    public static List<Grant> forFeedback(int evidenceCount, boolean withPhoto, int dailyFeedbackFoodGranted) {
        int food = feedbackFood(evidenceCount, withPhoto, dailyFeedbackFoodGranted);
        return food == 0 ? Collections.<Grant>emptyList()
                : Collections.singletonList(new Grant(GrantReason.FEEDBACK, food));
    }

    /** 근거 N건의 기본 보상: 1~29건 3 + floor(3N/10), 30~59건 12, 60~89건 15, 90건 이상 18, 0건 0 */
    public static int feedbackBaseFood(int evidenceCount) {
        if (evidenceCount < 0) throw new IllegalArgumentException("Invalid evidence count");
        if (evidenceCount >= 90) return 18;
        if (evidenceCount >= 60) return 15;
        if (evidenceCount >= 30) return 12;
        if (evidenceCount >= MIN_FEEDBACK_EVIDENCE) return 3 + 3 * evidenceCount / 10;
        return 0;
    }

    /** 지금 제출할 때의 실제 지급량 (예상값과 같은 식) */
    public static int feedbackFood(int evidenceCount, boolean withPhoto, int dailyFeedbackFoodGranted) {
        if (evidenceCount < 0 || dailyFeedbackFoodGranted < 0 || dailyFeedbackFoodGranted > DAILY_FEEDBACK_FOOD_LIMIT) {
            throw new IllegalArgumentException("Invalid evidence count or daily food");
        }
        if (evidenceCount < MIN_FEEDBACK_EVIDENCE) return 0;
        int base = feedbackBaseFood(evidenceCount) + (withPhoto ? PHOTO_BONUS : 0);
        return Math.max(0, Math.min(base, DAILY_FEEDBACK_FOOD_LIMIT - dailyFeedbackFoodGranted));
    }

    /**
     * 더 수집하면 실제 지급이 늘어날 수 있는가. 현재 지급이 (최대 기본 보상 + 사진)과 남은 한도 중 작은 값보다 작을 때만 참.
     * 남은 한도 때문에 지급이 막혀 있으면 증가 안내를 숨긴다.
     */
    public static boolean moreEvidenceRaisesFood(int currentFood, boolean withPhoto, int remainingDailyFood) {
        int ceiling = Math.min(18 + (withPhoto ? PHOTO_BONUS : 0), Math.max(0, remainingDailyFood));
        return currentFood < ceiling;
    }
}
