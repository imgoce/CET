package com.opensrc.cet.pet;

import static org.junit.Assert.assertEquals;

import com.opensrc.cet.data.Grant;
import org.junit.Test;

/** 계약 v1.5.1-r6.2 §07 수집 보상: 센서별 오늘 첫 기여 5, 일반 5회당 3, 음영 5회당 10 */
public class PetRewardsTest {

    private static int sum(Iterable<Grant> grants) {
        int s = 0;
        for (Grant g : grants) s += g.food;
        return s;
    }

    @Test
    public void 신규_사용자_같은_일반센서_30회는_23개() {
        int food = 0;
        for (int n = 1; n <= 30; n++) food += sum(PetRewards.forCollection(true, n == 1, false, n % 5 == 0));
        assertEquals(5 + 6 * 3, food);
    }

    @Test
    public void 음영_5회째는_10개_첫기여와_함께_지급() {
        assertEquals(15, sum(PetRewards.forCollection(true, true, true, true)));
        assertEquals(10, sum(PetRewards.forCollection(true, false, true, true)));
        assertEquals(0, sum(PetRewards.forCollection(false, true, true, true)));
    }

    @Test
    public void 피드백은_근거_1건부터_20_사진_30() {
        assertEquals(0, PetRewards.feedbackFood(0, true));
        assertEquals(20, PetRewards.feedbackFood(1, false));
        assertEquals(30, PetRewards.feedbackFood(1, true));
        assertEquals(20, PetRewards.feedbackFood(500, false));
    }
}
