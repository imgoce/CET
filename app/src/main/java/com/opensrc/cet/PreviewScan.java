package com.opensrc.cet;

import android.os.SystemClock;
import com.opensrc.cet.data.Measurement;
import java.time.Instant;
import java.util.*;

/** Synthetic foreground events only. Has no upload, feedback or reward dependency. */
final class PreviewScan {
  java.util.function.Consumer<Measurement> onReading;
  private int nearestSensor;
  boolean active, silent;
  long startClock;
  Instant wall;
  int tick, completed;
  List<Integer> recentSensors = Collections.emptyList();
  Integer recentNearestSensor;
  final List<Measurement> visible = new ArrayList<>();

  void start(boolean silentMode, int nearestSensor) {
    this.nearestSensor = nearestSensor;
    silent = silentMode;
    active = true;
    startClock = SystemClock.elapsedRealtime();
    wall = Instant.now();
    tick = 0;
    completed = 0;
    visible.clear();
    recentSensors = Collections.emptyList();
    recentNearestSensor = null;
  }

  void stop() {
    if (active) {
      update();
      active = false;
    }
  }

  void reset() {
    active = false;
    visible.clear();
    completed = tick = 0;
    recentSensors = Collections.emptyList();
    recentNearestSensor = null;
  }

  void update() {
    if (!active) return;
    int seconds = (int) ((SystemClock.elapsedRealtime() - startClock) / 1000);
    while (tick < seconds) {
      if (!silent) {
        visible.clear();
        for (int no : new int[] {7, 15}) {
          Instant t = wall.plusSeconds(tick);
          int rssi = (no == 7 ? -55 : -69) - (tick % 4);
          Measurement m =
              new Measurement(
                  no,
                  "02:00:00:00:00:" + no,
                  t,
                  t,
                  rssi,
                  no == 7 ? 29.0 : 23.0,
                  no == 7 ? Double.valueOf(70) : null,
                  null,
                  620,
                  null,
                  null);
          visible.add(m);
        }
      }
      tick++;
      if (tick % 10 == 0) {
        recentSensors = new ArrayList<>();
        recentNearestSensor = null;
        for (Measurement m : visible) {
          recentSensors.add(m.sensorNo);
          if (m.sensorNo == nearestSensor) {
            recentNearestSensor = nearestSensor;
            onReading.accept(m);
          }
        }
        completed++;
      }
    }
  }
}
