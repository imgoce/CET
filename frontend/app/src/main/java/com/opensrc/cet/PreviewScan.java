package com.opensrc.cet;

import android.os.SystemClock;
import com.opensrc.cet.analysis.CollectionWindowSelector;
import com.opensrc.cet.data.Measurement;
import java.time.Instant;
import java.util.*;

/** Synthetic foreground events only. Has no upload, feedback or reward dependency. */
final class PreviewScan {
  final CollectionWindowSelector<Measurement> selector =
      new CollectionWindowSelector<>(
          m -> m.sensorNo, m -> m.measuredAt, m -> m.collectedAt, m -> m.rssiDbm);
  boolean active, silent;
  long startClock;
  Instant wall;
  int tick, completed;
  String result = "아직 완료된 구간이 없어요.";
  final List<Measurement> samples = new ArrayList<>();
  final List<Measurement> visible = new ArrayList<>();

  void start(boolean silentMode) {
    silent = silentMode;
    active = true;
    startClock = SystemClock.elapsedRealtime();
    wall = Instant.now();
    tick = 0;
    completed = 0;
    samples.clear();
    visible.clear();
    result = "첫 구간의 신호를 기다리고 있어요.";
  }

  void stop() {
    if (active) {
      update();
      active = false;
      samples.clear();
      result += "\n수집 중지 · 남은 미완료 구간은 제외했어요.";
    }
  }

  void update() {
    if (!active) return;
    int seconds = (int) ((SystemClock.elapsedRealtime() - startClock) / 1000);
    while (tick < seconds) {
      if (!silent) {
        visible.clear();
        for (int no : new int[] {7, 31}) {
          Instant t = wall.plusSeconds(tick);
          int rssi = (no == 7 ? -55 : -69) - (tick % 4);
          Measurement m =
              new Measurement(
                  no,
                  "02:00:00:00:00:" + no,
                  t,
                  t,
                  rssi,
                  no == 7 ? Double.valueOf(23.4) : null,
                  no == 7 ? Double.valueOf(54) : null,
                  null,
                  620,
                  null,
                  null);
          samples.add(m);
          visible.add(m);
        }
      }
      tick++;
      if (tick % 10 == 0) {
        Instant end = wall.plusSeconds(tick);
        CollectionWindowSelector.Selection<Measurement> s =
            selector.select(end.minusSeconds(10), end, samples, (n, t) -> false).get();
        result =
            s.candidateSensorNo().isPresent()
                ? "구간 " + (tick / 10) + " 완료 · 후보 센서 " + s.candidateSensorNo().getAsInt()
                : "구간 " + (tick / 10) + " 완료 · 유효 후보 없음";
        completed++;
        samples.clear();
      }
    }
  }
}
