package com.opensrc.cet;

import android.content.SharedPreferences;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.BoardPost;
import com.opensrc.cet.data.FeedbackFeed;
import com.opensrc.cet.data.FeltHumidity;
import com.opensrc.cet.data.FeltTemp;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import com.opensrc.cet.analysis.SiteAggregator;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.results.ResultText;
import java.util.Collections;
import java.util.HashMap;
import java.util.UUID;
import java.util.List;
import java.util.Map;

/** Fixed, device-only scenario. Nothing in this class can call the team DB or public API. */
final class ReviewField {
  static final int[] SENSORS = {7, 15};
  static final int[] HOURS = com.opensrc.cet.analysis.FeedbackRules.SLOT_STARTS;
  static final ZoneId KST = ZoneId.of("Asia/Seoul");
  static final LocalDate DAY = LocalDate.of(2026, 12, 6);
  static final double LAT = 36.6296, LON = 127.4566;
  final SharedPreferences prefs;
  ReviewField(SharedPreferences prefs) { this.prefs = prefs; }

  static String slot(int hour) { return ResultText.slot(hour); }
  static String key(int sensor, int hour) { return "post." + sensor + "." + hour; }
  int evidence(int sensor, int hour) {
    if (sensor == 7) return hour == 0 ? 1 : hour == 9 ? 24 : hour == 12 ? 35 : hour == 21 ? 10 : 0;
    return sensor == 15 && hour == 12 ? 65 : 0;
  }
  boolean submitted(int sensor, int hour) { return prefs.contains(key(sensor, hour)); }
  int food(int sensor, int hour) { return food(sensor, hour, false); }
  /** r6.2: 근거 1건부터 작성, 사진 없이 20개·사진 한 장 30개, 하루 상한 없음 */
  int food(int sensor, int hour, boolean withPhoto) {
    if (submitted(sensor, hour)) return 0;
    return com.opensrc.cet.pet.PetRewards.feedbackFood(evidence(sensor, hour), withPhoto);
  }

  static final class Post {
    final LocalDate day;
    final Instant at;
    final int evidence;
    final String text;
    final boolean uncomfortable;
    final List<Issue> issues;
    Post(LocalDate day, Instant at, int evidence, String text, boolean uncomfortable, List<Issue> issues) {
      this.day = day; this.at = at; this.evidence = evidence;
      this.text = text; this.uncomfortable = uncomfortable; this.issues = issues;
    }
  }

  List<Post> posts(int sensor, int hour) {
    List<Post> out = new ArrayList<>();
    int seed = hour == 12 ? (sensor == 7 ? 9 : 2) : 0;
    for (int i = 0; i < seed; i++) {
      LocalDate day = DAY.minusDays(i / 3);
      Instant at = day.atTime(12, 40 - (i % 3) * 8).atZone(KST).toInstant();
      boolean hot = i % 2 == 0;
      out.add(new Post(day, at, 30 + i, hot
          ? "더워요 · 적당해요 · 그늘 없음\n햇빛을 피할 곳이 적었어요."
          : "적당해요 · 적당해요 · 개선 필요 없음", hot, Collections.singletonList(hot ? Issue.NO_SHADE : Issue.NONE)));
    }
    String k = key(sensor, hour);
    if (submitted(sensor, hour)) {
      List<Issue> issues = new ArrayList<>();
      for (Issue issue : Issue.values()) {
        if (prefs.getStringSet(k + ".issues", Collections.emptySet()).contains(issue.name())) issues.add(issue);
      }
      out.add(new Post(DAY, DAY.atTime(12, 50).atZone(KST).toInstant(), evidence(sensor, hour),
          prefs.getString(k, ""), prefs.getBoolean(k + ".uncomfortable", false), issues));
    }
    out.sort(Comparator.comparing((Post p) -> p.day).reversed()
        .thenComparing(p -> p.at, Comparator.reverseOrder()));
    return out;
  }

  FeedbackFeed feed(Integer sensorFilter, Integer hourFilter, Issue issueFilter, boolean ascending) {
    List<FeedbackFeed.Entry> entries = new ArrayList<>();
    Map<LocalDate, Long> dayCounts = new HashMap<>();
    for (int sensor : SENSORS) {
      if (sensorFilter != null && sensor != sensorFilter) continue;
      for (int hour : HOURS) {
        if (hourFilter != null && hour != hourFilter) continue;
        for (Post sample : posts(sensor, hour)) {
          if (issueFilter != null && !sample.issues.contains(issueFilter)) continue;
          String[] lines = sample.text.split("\n", 2);
          String[] feelings = lines[0].split(" · ", 3);
          FeltTemp temperature = feelings[0].equals("더워요") ? FeltTemp.HOT
              : feelings[0].equals("추워요") ? FeltTemp.COLD : FeltTemp.OK;
          String humidity = feelings.length > 1 ? feelings[1] : "";
          FeltHumidity moisture = humidity.equals("습해요") ? FeltHumidity.HUMID
              : humidity.equals("건조해요") ? FeltHumidity.DRY : FeltHumidity.OK;
          String key = sensor + ":" + hour + ":" + sample.at;
          BoardPost post = new BoardPost(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)),
              sample.at, sample.evidence, temperature, moisture, sample.issues,
              lines.length > 1 ? lines[1] : null);
          entries.add(new FeedbackFeed.Entry(sensor, "센서 " + sensor, sample.day, hour, post));
          dayCounts.merge(sample.day, 1L, Long::sum);
        }
      }
    }
    Comparator<FeedbackFeed.Entry> order = Comparator
        .comparing((FeedbackFeed.Entry entry) -> entry.collectionDate)
        .thenComparingInt(entry -> entry.slotStartHour)
        .thenComparing(entry -> entry.post.submittedAt)
        .thenComparing(entry -> entry.post.feedbackId);
    entries.sort(ascending ? order : order.reversed());
    return new FeedbackFeed(entries, false, dayCounts);
  }

  String submit(int sensor, int hour, String text, boolean uncomfortable, List<Issue> issues) {
    return submit(sensor, hour, text, uncomfortable, issues, false);
  }
  String submit(int sensor, int hour, String text, boolean uncomfortable, List<Issue> issues, boolean withPhoto) {
    if (evidence(sensor, hour) < 1 || submitted(sensor, hour)) return "작성할 수 없는 시간대예요.";
    int before = posts(sensor, hour).size(), award = food(sensor, hour, withPhoto);
    String k = key(sensor, hour);
    java.util.Set<String> names = new java.util.HashSet<>();
    for (Issue issue : issues) names.add(issue.name());
    prefs.edit().putStringSet(k + ".issues", names).putString(k, text).putBoolean(k + ".uncomfortable", uncomfortable)
        .putInt("daily", prefs.getInt("daily", 0) + award).apply();
    return "테스트 지급 " + award + "개 · 응답 " + before + " → " + (before + 1) + "건";
  }

  SiteAggregator.SiteSlot<Issue> summary(int sensor, int hour, List<Post> posts) {
    // ③ SQL 과 같은 규칙: 34곳 × 8구간 전부의 응답 수를 넘긴다. 이 지점·시간대만 글 수, 나머지는 0건.
    // (예전에는 응답 수 없이 호출해 글이 0건인 시간대가 결과에서 빠지며 "Unknown review slot" 이 났다)
    List<int[]> counts = new ArrayList<>();
    for (int s = 1; s <= 34; s++) {
      for (int h : HOURS) {
        int n = s == sensor && h == hour ? posts.size() : 0;
        counts.add(new int[] {s, h, n});
      }
    }
    List<SiteAggregator.SiteSlot<Issue>> slots = SiteAggregator.aggregateSites(DAY,
        Collections.emptyList(), posts, counts, (aggregation, sample) -> {}, (aggregation, post) -> {
          Instant collected = post.day.atTime(hour, 0).atZone(KST).toInstant();
          UUID id = new UUID(sensor, post.at.toEpochMilli());
          aggregation.addFeedback(id, sensor, collected, post.uncomfortable ? "HOT" : "OK",
              "OK", post.issues);
        }, (aggregation, c) -> aggregation.addResponseCount(c[0], c[1], c[2], c[2] < 10));
    for (SiteAggregator.SiteSlot<Issue> slot : slots) {
      if (slot.sensorNo == sensor && slot.slotStartHour == hour) return slot;
    }
    throw new IllegalArgumentException("Unknown review slot");
  }

  List<MapMarker> markers() {
    Instant at = DAY.atTime(12, 45).atZone(KST).toInstant();
    return Arrays.asList(new MapMarker(7, LAT + .00019, LON, 29.0, 450, at, true, "mobile", true),
        new MapMarker(15, LAT, LON + .00047, 23.0, 410, at, true, "mobile", false));
  }
  boolean quest(int sensor) { return posts(sensor, 12).size() < 10; }

  int nearestQuest(double lat, double lon) {
    int closest = 0;
    double best = 50.0;
    for (MapMarker m : markers()) {
      if (!quest(m.sensorNo)) continue;
      float[] distance = new float[1];
      android.location.Location.distanceBetween(lat, lon, m.latitude, m.longitude, distance);
      // Markers are sorted by number, so an exact tie keeps the first.
      if (distance[0] <= 50 && (closest == 0 || distance[0] < best)) {
        closest = m.sensorNo;
        best = distance[0];
      }
    }
    return closest;
  }
}
