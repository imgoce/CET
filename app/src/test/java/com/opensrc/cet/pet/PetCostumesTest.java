package com.opensrc.cet.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.opensrc.cet.data.Costumes;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

/** 계약 v1.5.1-r6.2 §11 · 요구사항 CS-1, CS-2 */
public class PetCostumesTest {

    private static Map<String, Integer> all(int stars) {
        Map<String, Integer> m = new HashMap<>();
        for (String c : Costumes.ALL) m.put(c, stars);
        return m;
    }

    @Test
    public void 스킨은_50종_SSR10_SR15_R25_중복없음() {
        assertEquals(50, Costumes.ALL.size());
        assertEquals(50, new HashSet<>(Costumes.ALL).size());
        int ssr = 0, sr = 0, r = 0;
        for (String c : Costumes.ALL) {
            String k = Costumes.rarity(c);
            if (Costumes.SSR.equals(k)) ssr++;
            else if (Costumes.SR.equals(k)) sr++;
            else if (Costumes.R.equals(k)) r++;
        }
        assertEquals(10, ssr);
        assertEquals(15, sr);
        assertEquals(25, r);
    }

    @Test
    public void 기존_코드_표시_예시() {
        assertEquals("현장반장 우왕이", Costumes.name(Costumes.SPROUT));
        assertEquals("백설공주 우왕이", Costumes.name(Costumes.RIBBON));
        assertEquals("아이언 우왕", Costumes.name(Costumes.STAR));
        assertEquals("우왕 전하", Costumes.name(Costumes.CROWN));
        assertEquals("아카츠키 우왕이", Costumes.name("CLOUD_CLOAK"));
        assertEquals(Costumes.SSR, Costumes.rarity("CLOUD_CLOAK"));
        assertEquals(Costumes.SR, Costumes.rarity("DETECTIVE"));
        assertEquals(Costumes.R, Costumes.rarity("VARSITY"));
        assertEquals(Costumes.R, Costumes.rarity("STEALTH"));
    }

    @Test
    public void 뽑기_비용은_매회_30() {
        assertEquals(30, PetCostumes.nextDrawCost(0));
        assertEquals(30, PetCostumes.nextDrawCost(1));
        assertEquals(30, PetCostumes.nextDrawCost(99));
    }

    @Test
    public void 스킨별_확률은_3성을_제외하고_남은_등급에서_다시_나눈다() {
        Map<String, Integer> stars = all(3);
        stars.remove(Costumes.STAR);
        stars.put("CAPTAIN", 0);
        stars.put(Costumes.CROWN, 2);
        Map<String, Double> odds = PetCostumes.costumeOdds(stars);

        assertEquals(50, odds.size());
        assertEquals(5.0 / 30 / 2, odds.get(Costumes.STAR), 0.000001);
        assertEquals(5.0 / 30 / 2, odds.get("CAPTAIN"), 0.000001);
        assertEquals(25.0 / 30, odds.get(Costumes.CROWN), 0.000001);
        assertEquals(0, odds.get("ASTRONAUT"), 0);
        assertEquals(8, PetCostumes.remainingDraws(stars));
    }

    @Test
    public void 계약서_예시_먹이56개로_첫뽑기() {
        PetCostumes.DrawResult r = PetCostumes.draw(16, 56, 0, Collections.emptyMap());

        assertNull(r.error);
        assertNotNull(r.drawnCostume);
        assertEquals(30, r.spentFood);
        assertEquals(26, r.foodBalance);
        assertEquals(1, r.drawCount);
        assertEquals(30, r.nextDrawCost);
        assertEquals(0, r.starsAfter);
        assertEquals(Costumes.rarity(r.drawnCostume), r.rarity);
    }

    @Test
    public void 먹이가_29개면_부족하고_아무것도_바뀌지_않는다() {
        PetCostumes.DrawResult r = PetCostumes.draw(16, 29, 0, Collections.emptyMap());

        assertEquals(PetActionError.INSUFFICIENT_FOOD, r.error);
        assertEquals(29, r.foodBalance);
        assertEquals(0, r.drawCount);
    }

    @Test
    public void Lv15는_먹이가_충분해도_잠김() {
        assertEquals(PetActionError.LEVEL_LOCKED, PetCostumes.drawError(15, 1000, Collections.emptyMap()));
    }

    @Test
    public void 전부_3성이면_ALL_OWNED_차감없음() {
        PetCostumes.DrawResult r = PetCostumes.draw(16, 1000, 7, all(3));
        assertEquals(PetActionError.ALL_OWNED, r.error);
        assertEquals(1000, r.foodBalance);
        assertEquals(7, r.drawCount);
    }

    @Test
    public void 전부_보유해도_3성_미만이면_계속_뽑고_자동_승급() {
        Map<String, Integer> s = all(3);
        s.put("BUSINESS", 0);
        assertNull(PetCostumes.drawError(16, 1000, s));
        PetCostumes.DrawResult r = PetCostumes.draw(16, 1000, 0, s);
        assertEquals("BUSINESS", r.drawnCostume);
        assertEquals(1, r.starsAfter);
        r = PetCostumes.draw(16, r.foodBalance, r.drawCount, r.stars);
        assertEquals(2, r.starsAfter);
        r = PetCostumes.draw(16, r.foodBalance, r.drawCount, r.stars);
        assertEquals(3, r.starsAfter);
        assertEquals(PetActionError.ALL_OWNED, PetCostumes.drawError(16, 1000, r.stars));
    }

    @Test
    public void 기본_확률_5_25_70() {
        Map<String, Double> odds = PetCostumes.rarityOdds(Collections.emptyMap());
        assertEquals(.05, odds.get(Costumes.SSR), 1e-9);
        assertEquals(.25, odds.get(Costumes.SR), 1e-9);
        assertEquals(.70, odds.get(Costumes.R), 1e-9);
    }

    @Test
    public void R이_모두_3성이면_SSR_5대_SR_25로_재분배() {
        Map<String, Integer> s = new HashMap<>();
        for (String c : Costumes.ALL) if (Costumes.R.equals(Costumes.rarity(c))) s.put(c, 3);
        Map<String, Double> odds = PetCostumes.rarityOdds(s);
        assertFalse(odds.containsKey(Costumes.R));
        assertEquals(5 / 30.0, odds.get(Costumes.SSR), 1e-9);
        assertEquals(25 / 30.0, odds.get(Costumes.SR), 1e-9);

        Random rnd = new Random(7);
        int ssr = 0;
        for (int i = 0; i < 3000; i++) {
            PetCostumes.DrawResult r = PetCostumes.draw(16, 1000, 0, s, rnd);
            assertTrue(!Costumes.R.equals(r.rarity));
            if (Costumes.SSR.equals(r.rarity)) ssr++;
        }
        assertEquals(500, ssr, 80);
    }

    @Test
    public void 최대성급_스킨은_후보에서_제외() {
        Map<String, Integer> s = new HashMap<>();
        s.put("CLOUD_CLOAK", 3);
        assertFalse(PetCostumes.candidates(s).contains("CLOUD_CLOAK"));
        assertEquals(49, PetCostumes.candidates(s).size());
    }
}
