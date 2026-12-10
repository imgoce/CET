package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class DailyQuests {
  public final LocalDate day;
  public final int normal, shadow, firstFood, normalFood, shadowFood, feedbackFood;
  public final List<Integer> sites;
  public final Set<Integer> completedSites;

  public DailyQuests(LocalDate day, int normal, int shadow, int firstFood, int normalFood,
      int shadowFood, int feedbackFood, List<Integer> sites, List<Integer> completedSites) {
    this.day = day;
    this.normal = normal;
    this.shadow = shadow;
    this.firstFood = firstFood;
    this.normalFood = normalFood;
    this.shadowFood = shadowFood;
    this.feedbackFood = feedbackFood;
    this.sites = Collections.unmodifiableList(new ArrayList<>(sites));
    this.completedSites = Collections.unmodifiableSet(new HashSet<>(completedSites));
  }
}
