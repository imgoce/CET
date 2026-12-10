package com.opensrc.cet.pet;

import com.opensrc.cet.data.Grant;
import com.opensrc.cet.data.GrantReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 계약 r6.2 §07·§09 보상표. 서버가 최종 지급하고 앱은 같은 값으로 미리 보여준다. */
public final class PetRewards {
    /** 본인 유효 근거 1건부터 제출 */
    public static final int MIN_FEEDBACK_EVIDENCE = 1;
    /** 사진 없이 제출한 글 */
    public static final int FEEDBACK_FOOD = 20;
    /** 현장 사진 한 장이 연결된 글 */
    public static final int FEEDBACK_FOOD_WITH_PHOTO = 30;
    /** 사진을 붙이면 늘어나는 양 (표시용) */
    public static final int PHOTO_BONUS = FEEDBACK_FOOD_WITH_PHOTO - FEEDBACK_FOOD;

    public static final int FIRST_SENSOR_DAY_FOOD = 5;
    public static final int NORMAL_FIVE_FOOD = 3;
    public static final int SHADOW_FIVE_FOOD = 10;

    private PetRewards() {}

    public static List<Grant> forCollection(boolean credited, boolean firstSensorDay,
                                            boolean isShadowBefore, boolean quotaReached) {
        if (!credited) return Collections.emptyList();

        List<Grant> grants = new ArrayList<>(2);
        if (firstSensorDay) grants.add(new Grant(GrantReason.FIRST_SENSOR_DAY, FIRST_SENSOR_DAY_FOOD));
        if (quotaReached) {
            grants.add(isShadowBefore ? new Grant(GrantReason.SHADOW_FIVE, SHADOW_FIVE_FOOD)
                    : new Grant(GrantReason.NORMAL_FIVE, NORMAL_FIVE_FOOD));
        }
        return Collections.unmodifiableList(grants);
    }

    public static List<Grant> forFeedback(int evidenceCount, boolean withPhoto) {
        int food = feedbackFood(evidenceCount, withPhoto);
        return food == 0 ? Collections.<Grant>emptyList()
                : Collections.singletonList(new Grant(GrantReason.FEEDBACK, food));
    }

    /** 근거 1건 이상이면 근거 수와 관계없이 20개, 사진 한 장이면 30개. 하루 상한 없음. 근거 0건은 0 */
    public static int feedbackFood(int evidenceCount, boolean withPhoto) {
        if (evidenceCount < 0) throw new IllegalArgumentException("Invalid evidence count");
        if (evidenceCount < MIN_FEEDBACK_EVIDENCE) return 0;
        return withPhoto ? FEEDBACK_FOOD_WITH_PHOTO : FEEDBACK_FOOD;
    }
}
