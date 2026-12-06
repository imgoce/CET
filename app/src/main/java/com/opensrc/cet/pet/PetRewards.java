package com.opensrc.cet.pet;

import com.opensrc.cet.data.Grant;
import com.opensrc.cet.data.GrantReason;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PetRewards {
    public static final int MIN_FEEDBACK_EVIDENCE = 30;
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
        if (evidenceCount < 0 || dailyFeedbackFoodGranted < 0 || dailyFeedbackFoodGranted > DAILY_FEEDBACK_FOOD_LIMIT) {
            throw new IllegalArgumentException("Invalid evidence count or daily food");
        }
        if (evidenceCount < MIN_FEEDBACK_EVIDENCE || dailyFeedbackFoodGranted == DAILY_FEEDBACK_FOOD_LIMIT) {
            return Collections.emptyList();
        }
        int baseFood = evidenceCount >= 90 ? 18 : evidenceCount >= 60 ? 15 : 12;
        int food = Math.min(baseFood, DAILY_FEEDBACK_FOOD_LIMIT - dailyFeedbackFoodGranted);
        return Collections.singletonList(new Grant(GrantReason.FEEDBACK, food));
    }
}
