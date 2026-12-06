package com.opensrc.cet;

import android.content.Context;
import android.content.SharedPreferences;
import com.opensrc.cet.analysis.SiteEnvironmentRules;
import com.opensrc.cet.data.*;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.db.TeamDbError;
import com.opensrc.cet.db.TeamDbResult;
import com.opensrc.cet.map.SensorMapRepository;
import com.opensrc.cet.pet.HungerReminder;
import com.opensrc.cet.pet.PetEnvironment;
import java.text.Normalizer;
import java.time.*;
import java.util.*;

/**
 * 화면(①)이 쓰는 데이터 창구. frontend 브랜치의 LocalPreview(가짜 데이터)를 대신한다.
 *
 * <p>닉네임 접속·펫 상태·먹이·뽑기·장착·랭킹·선택 지점 환경값은 팀 DB(③ TeamDb)에서,
 * 센서 위치는 공용 API 1(② SensorMapRepository)에서 가져온다. 서버 결과는 나중에(메인 스레드)
 * 도착하므로 변경 함수는 {@link Done} 콜백으로 끝을 알린다.
 *
 * <p>실제 BLE 수집 코드가 아직 없어서 수집 화면과 그 수집에 붙는 현장 피드백은 기기 안의 모의
 * 기록(account)으로만 동작한다. 모의 피드백은 서버로 보내지 않고 먹이도 주지 않는다.
 */
final class FieldStore {
  /** error 가 null 이면 성공 */
  interface Done {
    void run(String error);
  }

  interface Drawn {
    void run(String costume, String error);
  }

  final SharedPreferences device;
  private final Context context;
  private final TeamDb db;
  private final SensorMapRepository sensors;
  SharedPreferences account;
  UUID id;
  private String nickname;
  private UserState user;
  private SiteEnvironment env;
  private Ranking ranking;
  private Runnable onChange = () -> {};
  /** 응답이 유실돼 다시 누른 등록은 같은 requestId 로 보내 중복 등록을 막는다 (US-1-3) */
  private final Map<String, UUID> registerRequests = new HashMap<>();

  FieldStore(Context c) {
    context = c.getApplicationContext();
    device = c.getSharedPreferences("device", 0);
    db = AppServices.teamDb();
    sensors = SensorMapRepository.get(c);
    String active = device.getString("active", null);
    if (active != null) use(UUID.fromString(active), device.getString("activeName", ""));
  }

  /** 서버에서 새 값이 도착했을 때 화면을 다시 그리게 한다 */
  void setOnChange(Runnable r) {
    onChange = r == null ? () -> {} : r;
  }

  private SharedPreferences prefs(UUID uuid) {
    return context.getSharedPreferences("user_" + uuid, 0);
  }

  private void use(UUID uuid, String name) {
    id = uuid;
    nickname = name;
    account = prefs(uuid);
    device.edit().putString("active", uuid.toString()).putString("activeName", name).apply();
  }

  private void signedIn(UserState u) {
    if (!u.userId.equals(id)) {
      env = null;
      ranking = null;
    }
    use(u.userId, u.nickname);
    user = u;
    HungerReminder.selectPet(context, u.userId.toString());
  }

  // ---------- 닉네임 접속 (US-1, US-2) ----------

  void enter(String input, boolean register, Done done) {
    String name =
        Normalizer.normalize(
            input.replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", ""), Normalizer.Form.NFC);
    int length = name.codePointCount(0, name.length());
    if (length < 2 || length > 10) {
      done.run("닉네임은 2~10자로 입력해 주세요.");
      return;
    }
    TeamDb.Callback<UserState> cb =
        r -> {
          if (!r.ok) {
            done.run(message(r.error));
            return;
          }
          registerRequests.remove(name);
          signedIn(r.data);
          done.run(null);
        };
    if (register) {
      UUID request = registerRequests.get(name);
      if (request == null) {
        request = UUID.randomUUID();
        registerRequests.put(name, request);
      }
      db.registerUser(request, name, cb);
    } else {
      db.loginByNickname(name, cb);
    }
  }

  void logout() {
    device.edit().remove("active").remove("activeName").apply();
    id = null;
    nickname = null;
    account = null;
    user = null;
    ranking = null;
  }

  boolean loaded() {
    return user != null;
  }

  /** 앱을 다시 켰을 때와 화면에 돌아왔을 때 서버의 최신 상태를 읽는다 */
  void refreshUser(Done done) {
    if (id == null) {
      done.run("로그인이 필요해요.");
      return;
    }
    UUID asked = id;
    db.getUserState(
        asked,
        r -> {
          if (!asked.equals(id)) return;
          if (r.ok) {
            signedIn(r.data);
            done.run(null);
          } else {
            done.run(message(r.error));
          }
        });
  }

  /** 서버 값을 아직 못 받았으면 닉네임과 기본 펫을 보여준다 */
  UserState state() {
    if (user != null) return user;
    PetState empty =
        new PetState(1, 0, 0, PetStage.EGG, 0, 24, Collections.emptyList(), null);
    return new UserState(
        id == null ? new UUID(0, 0) : id, nickname == null ? "" : nickname, empty, 0, 0, 0, 0);
  }

  private void setPet(PetState pet) {
    UserState u = state();
    user =
        new UserState(
            u.userId, u.nickname, pet, u.normalTotal, u.shadowTotal,
            u.normalRemainder, u.shadowRemainder);
  }

  // ---------- 먹이·뽑기·장착 (GR, CS) ----------

  void feed(Done done) {
    UUID who = id;
    db.feedPet(
        who,
        UUID.randomUUID(),
        r -> {
          if (!who.equals(id)) return;
          if (!r.ok) {
            done.run(message(r.error));
            return;
          }
          setPet(r.data.pet);
          HungerReminder.recordFeeding(context, who.toString(), System.currentTimeMillis());
          done.run(null);
        });
  }

  void draw(Drawn done) {
    UUID who = id;
    db.drawCostume(
        who,
        UUID.randomUUID(),
        r -> {
          if (!who.equals(id)) return;
          if (!r.ok) {
            done.run(null, message(r.error));
            return;
          }
          setPet(r.data.pet);
          done.run(r.data.drawnCostume, null);
        });
  }

  void equip(String code, Done done) {
    UUID who = id;
    db.equipCostume(
        who,
        UUID.randomUUID(),
        code,
        r -> {
          if (!who.equals(id)) return;
          if (!r.ok) {
            done.run(message(r.error));
            return;
          }
          setPet(r.data.pet);
          done.run(null);
        });
  }

  // ---------- 랭킹 (RK) ----------

  /** 마지막으로 받은 랭킹. 아직 없으면 null 이고 서버에 요청한다 */
  Ranking ranking() {
    return ranking;
  }

  /** 랭킹 화면에 들어올 때마다 새로 읽게 한다 */
  void forgetRanking() {
    ranking = null;
  }

  void loadRanking(Done done) {
    UUID who = id;
    db.getRanking(
        who,
        r -> {
          if (!who.equals(id)) return;
          if (r.ok) ranking = r.data;
          done.run(r.ok ? null : message(r.error));
        });
  }

  // ---------- 센서 지점 (SM-2, SM-4, ES-1) ----------

  /** 공용 API 1 에서 받은 센서 (마지막 성공 응답은 기기에 저장돼 있다) */
  List<MapMarker> markers() {
    return sensors.markers();
  }

  SensorMapRepository sensorMap() {
    return sensors;
  }

  int selected() {
    return device.getInt("sensor", 0);
  }

  /** ES-1: 지도에서 고른 지점을 기기에 저장하고 다음 실행 때 복원한다 */
  void select(int number) {
    device.edit().putInt("sensor", number).apply();
    if (env != null && env.sensorNo != number) env = null;
    loadEnvironment();
  }

  /** 선택 지점의 팀 DB 환경값을 다시 읽는다. 도착하면 onChange 로 알린다 */
  void loadEnvironment() {
    int n = selected();
    if (n == 0) return;
    db.getSiteEnvironment(
        n,
        r -> {
          if (n != selected()) return;
          if (r.ok) {
            env = r.data;
            onChange.run();
          }
        });
  }

  SiteEnvironment environment() {
    int n = selected();
    if (n == 0) return new SiteEnvironment(0, "지점을 선택해 주세요", null, null, null, null, null, null);
    if (env != null && env.sensorNo == n) return env;
    return new SiteEnvironment(n, "센서 " + n, null, null, null, null, null, null);
  }

  PetEnvironment petEnvironment() {
    SiteEnvironment e = environment();
    if (e.sensorNo == 0) return PetEnvironment.resolve("MISSING", "MISSING");
    try {
      SiteEnvironmentRules r = new SiteEnvironmentRules(e.sensorNo);
      r.include(
          e.sensorNo, e.temperatureC, e.tempMeasuredAt, e.humidityRh, e.humidityMeasuredAt,
          e.eco2Ppm, e.eco2MeasuredAt);
      return PetEnvironment.resolve(r.temperatureState().name(), r.humidityState().name());
    } catch (IllegalArgumentException unregistered) {
      return PetEnvironment.resolve("MISSING", "MISSING");
    }
  }

  // ---------- 모의 수집·피드백 (BLE 수집 코드가 들어오면 실제 commitCollection·submitFeedback 으로 교체) ----------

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

  // 계약 v1.5.1-r3 §09: 피드백 단위 = (센서, KST 수집일, 3시간대 9·12·15·18시)
  int receiptSensor() {
    return account.getInt("receiptSensor", 0);
  }

  LocalDate receiptDate() {
    return Instant.ofEpochSecond(account.getLong("receiptAt", 0))
        .atZone(ZoneId.of("Asia/Seoul"))
        .toLocalDate();
  }

  /** 9·12·15·18, 시간대 밖이면 -1 */
  int receiptSlot() {
    int h =
        Instant.ofEpochSecond(account.getLong("receiptAt", 0))
            .atZone(ZoneId.of("Asia/Seoul"))
            .getHour();
    return h < 9 || h >= 21 ? -1 : 9 + (h - 9) / 3 * 3;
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
    if (!id.equals(f.userId)
        || f.sensorNo != receiptSensor()
        || !f.collectionDate.equals(receiptDate())
        || f.slotStartHour != receiptSlot()) return "수집 기록이 바뀌었어요.";
    if (f.issues.isEmpty()
        || (f.issues.size() > 1 && f.issues.contains(Issue.NONE))
        || (f.memo != null && f.memo.codePointCount(0, f.memo.length()) > 100))
      return "선택 항목과 메모를 확인해 주세요.";
    String dateKey = day();
    account
        .edit()
        .putBoolean("sent", true)
        .putInt(dateKey, account.getInt(dateKey, 0) + 1)
        .apply();
    return null;
  }

  // ---------- 공통 ----------

  static String message(TeamDbError e) {
    if (e == null) return "알 수 없는 오류가 났어요.";
    switch (e.code) {
      case NICKNAME_TAKEN:
        return "이미 등록된 닉네임이에요. 기존 닉네임으로 접속해 주세요.";
      case NICKNAME_NOT_FOUND:
        return "등록되지 않은 닉네임이에요.";
      case USER_NOT_FOUND:
        return "계정을 찾지 못했어요. 다시 접속해 주세요.";
      case INVALID_INPUT:
        return "입력값을 확인해 주세요.";
      case INSUFFICIENT_FOOD:
        return "먹이가 부족해요.";
      case LEVEL_LOCKED:
        return "성체가 되는 Lv.16에 열려요.";
      case ALL_OWNED:
        return "장식 4종을 모두 모았어요.";
      case NOT_OWNED:
        return "보유하지 않은 장식이에요.";
      case DB_UNAVAILABLE:
        return "연결 실패, 다시 시도해 주세요.";
      default:
        return e.retryable ? "연결 실패, 다시 시도해 주세요." : "요청을 처리하지 못했어요. (" + e.code + ")";
    }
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
