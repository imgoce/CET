package com.opensrc.cet.pet;

import com.opensrc.cet.data.Costumes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 계약 r6.2 §11 뽑기·착용 규칙 (서버 draw_costume 과 같은 판정).
 * 매회 30개, 미보유 또는 0~2성 스킨이 후보, 후보가 있는 등급끼리 SSR 5 : SR 25 : R 70,
 * 같은 스킨은 0성 → 1 → 2 → 3성으로 자동 상승, 50종 모두 3성이면 ALL_OWNED.
 */
public final class PetCostumes {
    public static final long DRAW_COST = 30;
    public static final int BUNDLE_DRAWS = 11;
    public static final long BUNDLE_COST = 10 * DRAW_COST;

    private PetCostumes() {}

    public static long nextDrawCost(long drawCount) {
        if (drawCount < 0) throw new IllegalArgumentException("drawCount");
        return DRAW_COST;
    }

    /** 이번 추첨 후보 (미보유 또는 3성 미만) */
    public static List<String> candidates(Map<String, Integer> stars) {
        List<String> out = new ArrayList<>();
        for (String code : Costumes.ALL) {
            Integer s = stars.get(code);
            if (s == null || s < Costumes.MAX_STARS) out.add(code);
        }
        return out;
    }

    /** 남아 있는 첫 획득과 성급 상승의 합. */
    public static int remainingDraws(Map<String, Integer> stars) {
        int remaining = 0;
        for (String code : candidates(stars)) {
            Integer current = stars.get(code);
            remaining += Costumes.MAX_STARS - (current == null ? -1 : current);
        }
        return remaining;
    }

    /** 현재 상태에서 다음 1회 뽑기의 스킨별 확률. */
    public static Map<String, Double> costumeOdds(Map<String, Integer> stars) {
        List<String> candidates = candidates(stars);
        Map<String, Integer> sizes = new LinkedHashMap<>();
        for (String code : candidates) sizes.merge(Costumes.rarity(code), 1, Integer::sum);
        Map<String, Double> rarityOdds = rarityOdds(stars);
        Map<String, Double> odds = new LinkedHashMap<>();
        for (String code : Costumes.ALL) {
            String rarity = Costumes.rarity(code);
            odds.put(code, candidates.contains(code) ? rarityOdds.get(rarity) / sizes.get(rarity) : 0);
        }
        return odds;
    }

    /** 후보가 남은 등급만의 확률 (합 1). 후보가 없으면 빈 맵 */
    public static Map<String, Double> rarityOdds(Map<String, Integer> stars) {
        List<String> cand = candidates(stars);
        Map<String, Double> odds = new LinkedHashMap<>();
        int total = 0;
        for (String r : new String[] {Costumes.SSR, Costumes.SR, Costumes.R}) {
            if (hasRarity(cand, r)) total += Costumes.rarityWeight(r);
        }
        for (String r : new String[] {Costumes.SSR, Costumes.SR, Costumes.R}) {
            if (hasRarity(cand, r)) odds.put(r, Costumes.rarityWeight(r) / (double) total);
        }
        return odds;
    }

    private static boolean hasRarity(List<String> cand, String rarity) {
        for (String c : cand) if (rarity.equals(Costumes.rarity(c))) return true;
        return false;
    }

    public static PetActionError drawError(long level, long foodBalance, Map<String, Integer> stars) {
        if (foodBalance < 0) throw new IllegalArgumentException("foodBalance");
        if (PetGrowth.stageFor(level) != PetGrowth.Stage.ADULT) return PetActionError.LEVEL_LOCKED;
        if (candidates(stars).isEmpty()) return PetActionError.ALL_OWNED;
        if (foodBalance < DRAW_COST) return PetActionError.INSUFFICIENT_FOOD;
        return null;
    }

    /** 보유 목록만 있을 때(성급 기록 없음 = 0성) */
    public static Map<String, Integer> starsOf(Collection<String> owned, Map<String, Integer> stars) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String c : owned) {
            Integer s = stars == null ? null : stars.get(c);
            out.put(c, s == null ? 0 : s);
        }
        return out;
    }

    public static DrawResult draw(long level, long foodBalance, long drawCount, Map<String, Integer> stars) {
        return draw(level, foodBalance, drawCount, stars, ThreadLocalRandom.current());
    }

    public static DrawResult draw(long level, long foodBalance, long drawCount, Map<String, Integer> stars,
                                  Random random) {
        Map<String, Integer> next = new LinkedHashMap<>(stars);
        PetActionError error = drawError(level, foodBalance, stars);
        if (error != null) {
            return new DrawResult(foodBalance, drawCount, next, null, null, 0, 0, error);
        }
        Map<String, Double> odds = rarityOdds(stars);
        double pick = random.nextDouble();
        String rarity = null;
        for (Map.Entry<String, Double> e : odds.entrySet()) {
            rarity = e.getKey();
            if (pick < e.getValue()) break;
            pick -= e.getValue();
        }
        List<String> pool = new ArrayList<>();
        for (String c : candidates(stars)) if (rarity.equals(Costumes.rarity(c))) pool.add(c);
        String drawn = pool.get(random.nextInt(pool.size()));
        int after = next.containsKey(drawn) ? Math.min(Costumes.MAX_STARS, next.get(drawn) + 1) : 0;
        next.put(drawn, after);
        return new DrawResult(foodBalance - DRAW_COST, drawCount + 1, next, drawn, rarity, after, DRAW_COST, null);
    }

    public static EquipResult equip(Collection<String> ownedCostumes, String equippedCostume,
                                   String selectedCostume) {
        if (selectedCostume != null && !Costumes.ALL.contains(selectedCostume)) {
            return new EquipResult(equippedCostume, PetActionError.INVALID_INPUT);
        }
        if (selectedCostume != null && !ownedCostumes.contains(selectedCostume)) {
            return new EquipResult(equippedCostume, PetActionError.NOT_OWNED);
        }
        return new EquipResult(selectedCostume, null);
    }

    public static final class DrawResult {
        public final long foodBalance;
        public final long drawCount;
        public final long nextDrawCost;
        /** 코드 → 성급 */
        public final Map<String, Integer> stars;
        public final String drawnCostume;
        public final String rarity;
        public final int starsAfter;
        public final long spentFood;
        public final PetActionError error;

        private DrawResult(long foodBalance, long drawCount, Map<String, Integer> stars, String drawnCostume,
                           String rarity, int starsAfter, long spentFood, PetActionError error) {
            this.foodBalance = foodBalance;
            this.drawCount = drawCount;
            this.nextDrawCost = DRAW_COST;
            this.stars = Collections.unmodifiableMap(stars);
            this.drawnCostume = drawnCostume;
            this.rarity = rarity;
            this.starsAfter = starsAfter;
            this.spentFood = spentFood;
            this.error = error;
        }
    }

    public static final class EquipResult {
        public final String equippedCostume;
        public final PetActionError error;

        private EquipResult(String equippedCostume, PetActionError error) {
            this.equippedCostume = equippedCostume;
            this.error = error;
        }
    }
}
