package com.opensrc.cet;

import android.content.Context;
import android.content.SharedPreferences;
import com.opensrc.cet.analysis.SiteEnvironmentRules;
import com.opensrc.cet.data.*;
import com.opensrc.cet.pet.*;
import java.text.Normalizer;
import java.time.*;
import java.util.*;

/** Offline view data. Every user-specific change is kept under its own UUID. */
final class LocalPreview {
  final SharedPreferences device;
  private final Context context;
  SharedPreferences account;
  UUID id;
  final Instant fixtureTime;
  static final String DEMO = "탐사대장";
  static final int[] SENSORS = {7, 15, 31, 32, 18};
  static final double[][] POINTS = {
    {36.6301, 127.45605},
    {36.63038, 127.45755},
    {36.62896, 127.45558},
    {36.6290, 127.45745},
    {36.62752, 127.453162}
  };

  LocalPreview(Context c) {
    context = c;
    device = c.getSharedPreferences("device", 0);
    String t = device.getString("fixtureTime", null);
    fixtureTime = t == null ? Instant.now() : Instant.parse(t);
    if (t == null) device.edit().putString("fixtureTime", fixtureTime.toString()).apply();
    if (!device.contains("nickname." + DEMO)) {
      String demo = UUID.randomUUID().toString();
      device.edit().putString("nickname." + DEMO, demo).apply();
      prefs(demo)
          .edit()
          .putString("name", DEMO)
          .putInt("level", 16)
          .putInt("food", 112)
          .putInt("normal", 8)
          .putInt("shadow", 2)
          .apply();
    }
    String active = device.getString("active", null);
    if (active != null) use(active);
  }

  private SharedPreferences prefs(String uuid) {
    return context.getSharedPreferences("user_" + uuid, 0);
  }

  private void use(String uuid) {
    id = UUID.fromString(uuid);
    account = prefs(uuid);
    device.edit().putString("active", uuid).apply();
  }

  String enter(String input, boolean register) {
    String name =
        Normalizer.normalize(
            input.replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", ""), Normalizer.Form.NFC);
    int length = name.codePointCount(0, name.length());
    if (length < 2 || length > 10) return "닉네임은 2~10자로 입력해 주세요.";
    String key = "nickname." + name, uuid = device.getString(key, null);
    if (register && uuid != null) return "이미 등록된 닉네임이에요. 기존 닉네임으로 접속해 주세요.";
    if (!register && uuid == null) return "이 기기에 등록된 닉네임이 없어요.";
    if (uuid == null) {
      uuid = UUID.randomUUID().toString();
      prefs(uuid).edit().putString("name", name).apply();
      device.edit().putString(key, uuid).apply();
    }
    use(uuid);
    return null;
  }

  void logout() {
    device.edit().remove("active").apply();
    id = null;
    account = null;
  }

  UserState state() {
    int l = account.getInt("level", 1),
        n = account.getInt("normal", 0),
        s = account.getInt("shadow", 0);
    int draws = account.getInt("draws", 0);
    List<String> owned = new ArrayList<>();
    for (String code : Costumes.ALL) if (account.getBoolean("owns." + code, false)) owned.add(code);
    PetState pet =
        new PetState(
            l,
            account.getInt("progress", 0),
            account.getInt("food", 0),
            PetStage.valueOf(PetGrowth.stageFor(l).name()),
            draws,
            PetCostumes.nextDrawCost(draws),
            owned,
            account.getString("wear", null));
    return new UserState(id, account.getString("name", ""), pet, n, s, n % 5, s % 5);
  }

  void feed() {
    PetState p = state().pet;
    PetGrowth.FeedResult r = PetGrowth.feed(p.level, p.progress, p.foodBalance);
    if (r.error == null)
      account
          .edit()
          .putInt("level", (int) r.level)
          .putInt("progress", (int) r.progress)
          .putInt("food", (int) r.foodBalance)
          .apply();
  }

  String draw() {
    PetState p = state().pet;
    PetCostumes.DrawResult r =
        PetCostumes.draw(p.level, p.foodBalance, p.drawCount, p.ownedCostumes);
    if (r.error != null) return null;
    account
        .edit()
        .putInt("food", (int) r.foodBalance)
        .putInt("draws", (int) r.drawCount)
        .putBoolean("owns." + r.drawnCostume, true)
        .apply();
    return r.drawnCostume;
  }

  void equip(String code) {
    PetState p = state().pet;
    PetCostumes.EquipResult r = PetCostumes.equip(p.ownedCostumes, p.equippedCostume, code);
    if (r.error == null) account.edit().putString("wear", r.equippedCostume).apply();
  }

  int selected() {
    return device.getInt("sensor", 0);
  }

  void select(int number) {
    device.edit().putInt("sensor", number).apply();
  }

  SiteEnvironmentRules readings(int n) {
    SiteEnvironmentRules r = new SiteEnvironmentRules(n);
    Double temp = null, humidity = null;
    if (n == 7) {
      temp = 23.4;
      humidity = 54.0;
    } else if (n == 15) {
      temp = 22.1;
      humidity = 70.0;
    } else if (n == 18) temp = 29.0;
    r.include(
        n,
        temp,
        fixtureTime.minusSeconds(83),
        humidity,
        fixtureTime.minusSeconds(159),
        n == 18 ? null : Integer.valueOf(622),
        fixtureTime.minusSeconds(60));
    return r;
  }

  SiteEnvironment environment() {
    int n = selected();
    if (n == 0) return new SiteEnvironment(0, "지점을 선택해 주세요", null, null, null, null, null, null);
    return readings(n).toEnvironment("센서 " + n, SiteEnvironment::new);
  }

  PetEnvironment petEnvironment() {
    if (selected() == 0) return PetEnvironment.resolve("MISSING", "MISSING");
    SiteEnvironmentRules r = readings(selected());
    return PetEnvironment.resolve(r.temperatureState().name(), r.humidityState().name());
  }

  String feedbackProblem(long now) {
    long at = account.getLong("receiptAt", 0);
    if (at == 0) return "피드백을 남길 승인 수집 기록이 없어요.";
    if (account.getBoolean("sent", false)) return "이 수집 기록에는 이미 피드백을 남겼어요.";
    if (now < at || now - at > 600) return "수집 후 10분이 지나 입력 시간이 끝났어요.";
    if (countToday() >= 3) return "오늘 남길 수 있는 피드백 3건을 모두 사용했어요.";
    return null;
  }

  void makeReceipt() {
    account
        .edit()
        .putString("receipt", UUID.randomUUID().toString())
        .putLong("receiptAt", Instant.now().getEpochSecond())
        .putInt("receiptSensor", selected() == 0 ? 7 : selected())
        .putBoolean("sent", false)
        .apply();
  }

  private String day() {
    return "submitted." + LocalDate.now(ZoneId.of("Asia/Seoul"));
  }

  int countToday() {
    return account.getInt(day(), 0);
  }

  String submit(FeedbackInput f) {
    String problem = feedbackProblem(Instant.now().getEpochSecond());
    if (problem != null) return problem;
    if (!id.equals(f.userId) || !f.collectionId.toString().equals(account.getString("receipt", "")))
      return "수집 기록이 바뀌었어요.";
    if (f.issues.isEmpty()
        || (f.issues.size() > 1 && f.issues.contains(Issue.NONE))
        || (f.memo != null && f.memo.codePointCount(0, f.memo.length()) > 100))
      return "선택 항목과 메모를 확인해 주세요.";
    String dateKey = day();
    account
        .edit()
        .putBoolean("sent", true)
        .putInt(dateKey, account.getInt(dateKey, 0) + 1)
        .putInt("food", account.getInt("food", 0) + 5)
        .putString(
            "feedback." + f.collectionId,
            f.feltTemp
                + "|"
                + f.feltHumidity
                + "|"
                + f.issues
                + "|"
                + (f.memo == null ? "" : f.memo))
        .apply();
    return null;
  }

  PetRanking.Result ranking() {
    List<PetRanking.Entry> users = new ArrayList<>();
    for (Map.Entry<String, ?> e : device.getAll().entrySet()) {
      if (!e.getKey().startsWith("nickname.")) continue;
      String uuid = (String) e.getValue();
      SharedPreferences a = prefs(uuid);
      users.add(
          new PetRanking.Entry(
              uuid, a.getString("name", ""), a.getInt("level", 1), a.getInt("progress", 0)));
    }
    for (int i = 0; i < 50; i++)
      users.add(
          new PetRanking.Entry(
              "fixture" + i, String.format(Locale.ROOT, "연습대원%02d", i + 1), 2 + i / 3, i % 3));
    return PetRanking.calculate(users, id.toString());
  }

  static String costumeName(String code) {
    if (code == null) return "기본 모습";
    switch (code) {
      case "SPROUT":
        return "새싹";
      case "RIBBON":
        return "리본";
      case "STAR":
        return "별";
      case "CROWN":
        return "왕관";
      default:
        return code;
    }
  }
}
