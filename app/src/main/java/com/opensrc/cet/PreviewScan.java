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
  String result = "아직 완료된 구간이 없어요.";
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
    result = "첫 구간의 신호를 기다리고 있어요.";
  }

  void stop() {
    if (active) {
      update();
      active = false;
      result += "\n수집 중지 · 남은 미완료 구간은 제외했어요.";
    }
  }

  void reset() {
    active = false;
    visible.clear();
    completed = tick = 0;
    result = "아직 완료된 구간이 없어요.";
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
        result = "구간 " + (tick / 10) + " 완료 · 유효 신호 없음";
        for (Measurement m : visible) {
          if (m.sensorNo == nearestSensor) {
            result = "구간 " + (tick / 10) + " 완료 · 가까운 센서 " + nearestSensor;
            onReading.accept(m);
          }
        }
        completed++;
      }
    }
  }
}
