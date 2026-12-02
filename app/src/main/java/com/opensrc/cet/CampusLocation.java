package com.opensrc.cet;

import android.location.Location;
import android.os.SystemClock;
import java.util.concurrent.TimeUnit;

/** Reject stale or out-of-order network fixes before placing the mascot. */
final class CampusLocation {
  private static final long MAX_AGE = TimeUnit.SECONDS.toNanos(60);
  private static final long GPS_PREFERENCE = TimeUnit.SECONDS.toNanos(12);

  static boolean fresh(Location fix) {
    if (fix == null || !Double.isFinite(fix.getLatitude()) || !Double.isFinite(fix.getLongitude())
        || Math.abs(fix.getLatitude()) > 90 || Math.abs(fix.getLongitude()) > 180) return false;
    long age = SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos();
    return age >= 0 && age <= MAX_AGE;
  }

  static boolean accept(Location old, Location next) {
    if (!fresh(next)) return false;
    if (!fresh(old)) return true;
    long elapsed = next.getElapsedRealtimeNanos() - old.getElapsedRealtimeNanos();
    if (elapsed < 0) return false;
    return elapsed >= GPS_PREFERENCE || !old.hasAccuracy() || !next.hasAccuracy()
        || next.getAccuracy() <= Math.max(old.getAccuracy() * 2, old.getAccuracy() + 25);
  }
}
