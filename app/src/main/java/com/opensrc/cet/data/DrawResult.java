package com.opensrc.cet.data;

import java.util.Objects;

/** drawCostume 성공 결과 (계약서 §11). 재전송해도 다시 추첨하지 않는다. */
public final class DrawResult {
    public final PetState pet;
    public final String drawnCostume;
    public final long spentFood;
    public final boolean replayed;
    /** SSR / SR / R */
    public final String rarity;
    /** 이번 결과의 성급 0~3 (첫 획득 0) */
    public final int starsAfter;

    public DrawResult(PetState pet, String drawnCostume, long spentFood, boolean replayed) {
        this(pet, drawnCostume, Costumes.rarity(drawnCostume), pet.stars(drawnCostume), spentFood, replayed);
    }

    public DrawResult(PetState pet, String drawnCostume, String rarity, int starsAfter, long spentFood,
                      boolean replayed) {
        this.pet = Objects.requireNonNull(pet, "pet");
        this.drawnCostume = Objects.requireNonNull(drawnCostume, "drawnCostume");
        this.spentFood = spentFood;
        this.replayed = replayed;
        this.rarity = rarity == null ? Costumes.rarity(drawnCostume) : rarity;
        this.starsAfter = starsAfter;
    }
}
