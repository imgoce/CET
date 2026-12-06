package com.opensrc.cet.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/** 계약 v1.5.1-r3 §11 · 요구사항 CS-1, CS-2-1 */
public class PetCostumesTest {

    @Test
    public void 뽑기_비용은_50_더하기_성공횟수() {
        assertEquals(50, PetCostumes.nextDrawCost(0));
        assertEquals(51, PetCostumes.nextDrawCost(1));
        assertEquals(52, PetCostumes.nextDrawCost(2));
    }

    @Test
    public void 계약서_예시_먹이56개로_첫뽑기() {
        PetCostumes.DrawResult r = PetCostumes.draw(16, 56, 0, Collections.emptyList());

        assertNull(r.error);
        assertNotNull(r.drawnCostume);
        assertEquals(50, r.spentFood);
        assertEquals(6, r.foodBalance);
        assertEquals(1, r.drawCount);
        assertEquals(51, r.nextDrawCost);
    }

    @Test
    public void 먹이가_49개면_부족하고_아무것도_바뀌지_않는다() {
        PetCostumes.DrawResult r = PetCostumes.draw(16, 49, 0, Collections.emptyList());

        assertEquals(PetActionError.INSUFFICIENT_FOOD, r.error);
        assertEquals(49, r.foodBalance);
        assertEquals(0, r.drawCount);
        assertEquals(50, r.nextDrawCost);
    }

    @Test
    public void Lv15는_먹이가_충분해도_잠김() {
        assertEquals(PetActionError.LEVEL_LOCKED,
                PetCostumes.drawError(15, 1000, 0, Collections.emptyList()));
    }

    @Test
    public void 전부_보유하면_ALL_OWNED() {
        assertEquals(PetActionError.ALL_OWNED, PetCostumes.drawError(16, 1000, 4,
                Arrays.asList("SPROUT", "RIBBON", "STAR", "CROWN")));
    }
}
