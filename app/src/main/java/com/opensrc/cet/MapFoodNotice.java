package com.opensrc.cet;

/** A confirmed reward starts its display time when the pet is visible on the map. */
final class MapFoodNotice {
  private static final long DURATION_MS = 2000;
  private long pending, amount, expiresAt;

  void add(long food) {
    if (food > 0) pending += food;
  }

  long visibleAmount(long now) {
    if (pending > 0) {
      amount = pending;
      pending = 0;
      expiresAt = now + DURATION_MS;
    }
    return now < expiresAt ? amount : 0;
  }

  long expiresAt() { return expiresAt; }
}
