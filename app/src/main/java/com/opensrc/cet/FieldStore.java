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
import com.opensrc.cet.pet.PetCostumes;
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
  final ReviewField review;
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

  FieldStore(Context c, boolean preview) {
    context = c.getApplicationContext();
    device = c.getSharedPreferences(preview ? "field_review_settings" : "device", 0);
    review = preview ? new ReviewField(c.getSharedPreferences("field_review_v151", 0)) : null;
    if (preview) {
      db = null;
      sensors = null;
      id = new UUID(0, 1);
      nickname = "테스트 탐사대";
      account = review.prefs;
      return;
    }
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
    return review != null || user != null;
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
    long reviewBalance = review == null ? 0 : review.prefs.getInt("daily", 0);
    String reviewOutfit = review == null ? null : review.prefs.getString("outfit", null);
    // A test outfit is shown on the adult sprite even without a team account.
    PetState empty = new PetState(reviewOutfit == null ? 1 : 16, 0, reviewBalance,
        reviewOutfit == null ? PetStage.EGG : PetStage.ADULT, 0,
        PetCostumes.nextDrawCost(0),
        review == null ? Collections.emptyList() : new ArrayList<>(review.prefs.getStringSet("outfits", Collections.emptySet())),
        reviewOutfit);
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

  void sampleOutfit(Drawn done) {
    if (review == null) throw new IllegalStateException("Test mode required");
    Set<String> owned = new HashSet<>(review.prefs.getStringSet("outfits", Collections.emptySet()));
    List<String> remaining = new ArrayList<>(Costumes.ALL);
    remaining.removeAll(owned);
    if (remaining.isEmpty()) {
      done.run(null, "테스트 의상을 모두 모았어요.");
      return;
    }
    String code = remaining.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(remaining.size()));
    owned.add(code);
    review.prefs.edit().putStringSet("outfits", owned).apply();
    done.run(code, null);
  }

  void equip(String code, Done done) {
    if (review != null) {
      if (code != null && !review.prefs.getStringSet("outfits", Collections.emptySet()).contains(code)) {
        done.run("먼저 테스트 뽑기로 획득해 주세요.");
        return;
      }
      review.prefs.edit().putString("outfit", code).apply();
      done.run(null);
      return;
    }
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

  // ---------- 수집 결과 반영 (RW-6·7, NF-2) ----------

  /**
   * 팀 DB 수집 저장 성공 응답의 잔액·잔여 횟수를 바로 반영한다 (저장 성공 후 1초 이내, NF-2).
   * 재생 응답(replayed)은 최초 당시 값일 수 있어 서버에서 다시 읽는다 (§13 재시도 규약).
   */
  void applyCollection(CollectionResult r) {
    if (r == null || user == null) return;
    if (r.replayed) {
      refreshUser(error -> { if (error == null) onChange.run(); });
      return;
    }
    PetState p = user.pet;
    user = new UserState(user.userId, user.nickname,
        new PetState(p.level, p.progress, r.foodBalance, p.stage, p.drawCount, p.nextDrawCost,
            p.ownedCostumes, p.equippedCostume),
        user.normalTotal + (r.credited && !r.isShadowBefore ? 1 : 0),
        user.shadowTotal + (r.credited && r.isShadowBefore ? 1 : 0),
        r.normalRemainder, r.shadowRemainder);
    onChange.run();
  }

  private void applyBalance(long foodBalance) {
    if (user == null) return;
    PetState p = user.pet;
    setPet(new PetState(p.level, p.progress, foodBalance, p.stage, p.drawCount, p.nextDrawCost,
        p.ownedCostumes, p.equippedCostume));
  }

  // ---------- 현장 피드백 (FB-1~3, RW-4·7) ----------

  interface Got<T> {
    void run(T data, String error);
  }

  /** FB-1: 이 센서에서 오늘 내 승인 기록이 있는 시간대와 근거 건수 */
  void feedbackSlots(int sensorNo, Got<FeedbackSlots> done) {
    UUID who = id;
    db.getFeedbackSlots(who, sensorNo, r -> {
      if (!who.equals(id)) return;
      done.run(r.ok ? r.data : null, r.ok ? null : message(r.error));
    });
  }

  private static String pendingKey(int sensorNo, java.time.LocalDate date, int hour) {
    return "fb.pending." + sensorNo + "." + date + "." + hour;
  }

  /**
   * FB-3: 제출. 같은 묶음(센서·수집일·시간대)을 다시 보내면 처음 발급한 feedbackId 를 재사용해
   * 응답 유실 뒤 재전송해도 글·지급이 한 번만 반영된다 (NF-6).
   */
  void submitFeedback(int sensorNo, java.time.LocalDate date, int hour, FeltTemp temp,
      FeltHumidity humidity, List<Issue> issues, String memo, Got<FeedbackResult> done) {
    UUID who = id;
    String key = pendingKey(sensorNo, date, hour);
    String saved = account.getString(key, null);
    UUID feedbackId = saved == null ? UUID.randomUUID() : UUID.fromString(saved);
    account.edit().putString(key, feedbackId.toString()).apply();
    FeedbackInput input;
    try {
      input = new FeedbackInput(feedbackId, who, sensorNo, date, hour, temp, humidity, issues, memo);
    } catch (IllegalArgumentException bad) {
      done.run(null, "입력값을 확인해 주세요.");
      return;
    }
    db.submitFeedback(input, r -> {
      if (!who.equals(id)) return;
      if (r.ok) {
        if (r.data.replayed) refreshUser(error -> onChange.run());
        else applyBalance(r.data.foodBalance);
        done.run(r.data, null);
      } else {
        // 서버가 거절한 요청은 다음에 새 UUID 로 보낸다. 연결 실패는 같은 UUID 로 재시도한다.
        if (!r.error.retryable) account.edit().remove(key).apply();
        done.run(null, message(r.error));
      }
    });
  }

  /** FB-4·AG-5: 게시판 (다른 학생 글 포함, summary 는 ⑤ 분석 결과) */
  void board(int sensorNo, int hour, Got<FeedbackBoard> done) {
    UUID who = id;
    db.getFeedbackBoard(sensorNo, hour, null, r -> {
      if (who != null && !who.equals(id)) return;
      done.run(r.ok ? r.data : null, r.ok ? null : message(r.error));
    });
  }

  // ---------- 현장 의뢰 (FQ-1·2) ----------

  private FieldQuests quests;

  FieldQuests quests() {
    return quests;
  }

  void loadQuests(Done done) {
    if (review != null) return;
    db.getFieldQuests(r -> {
      if (r.ok) quests = r.data;
      done.run(r.ok ? null : message(r.error));
    });
  }

  /** FQ-2-1: 서버가 이 학생의 첫 안내로 승인했을 때만 show=true */
  void claimQuest(java.time.LocalDate date, int sensorNo, int hour, Got<QuestPrompt> done) {
    UUID who = id;
    db.claimQuestPrompt(who, date, sensorNo, hour, r -> {
      if (!who.equals(id)) return;
      done.run(r.ok ? r.data : null, r.ok ? null : message(r.error));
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
    return review == null ? sensors.markers() : review.markers();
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
    if (review != null || n == 0) return;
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
    if (review != null) for (MapMarker m : review.markers()) {
      if (m.sensorNo == n) return new SiteEnvironment(n, "센서 " + n, m.temperatureC,
          m.lastSeenAt, null, null, null, null);
    }
    if (env != null && env.sensorNo == n) return env;
    return new SiteEnvironment(n, "센서 " + n, null, null, null, null, null, null);
  }

  // BLE 담당자가 완료 구간에서 선정한 마지막 수신값을 넘기는 UI 연결점.
  void received(Measurement m, String siteName) {
    if (account == null || m == null) return;
    SharedPreferences.Editor edit = account.edit().putInt("rx.sensor", m.sensorNo)
        .putString("rx.site", siteName).putLong("rx.at", m.collectedAt.toEpochMilli());
    edit.putString("rx.temp", m.temperatureC == null ? null : m.temperatureC.toString());
    edit.putString("rx.humidity", m.humidityRh == null ? null : m.humidityRh.toString());
    edit.apply();
    onChange.run();
  }

  SiteEnvironment lastReceived() {
    if (account == null || !account.contains("rx.at")) {
      return new SiteEnvironment(0, "", null, null, null, null, null, null);
    }
    Instant at = Instant.ofEpochMilli(account.getLong("rx.at", 0));
    String temp = account.getString("rx.temp", null), humidity = account.getString("rx.humidity", null);
    return new SiteEnvironment(account.getInt("rx.sensor", 0), account.getString("rx.site", ""),
        temp == null ? null : Double.valueOf(temp), at,
        humidity == null ? null : Double.valueOf(humidity), at, null, null);
  }

  PetEnvironment petEnvironment() {
    SiteEnvironment e = lastReceived();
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
      case FEEDBACK_EXPIRED:
        return "수집한 날에만 작성할 수 있어요. 오늘 다시 수집해 주세요.";
      case NOT_ELIGIBLE:
        return "근거가 30건 이상이어야 작성할 수 있어요.";
      case FEEDBACK_EXISTS:
        return "이 센서·시간대에는 이미 글을 썼어요.";
      case LEVEL_LOCKED:
        return "성체가 되는 Lv.16에 열려요.";
      case ALL_OWNED:
        return "코스튬을 모두 모았어요.";
      case NOT_OWNED:
        return "보유하지 않은 코스튬이에요.";
      case DB_UNAVAILABLE:
        return "연결 실패, 다시 시도해 주세요.";
      default:
        return e.retryable ? "연결 실패, 다시 시도해 주세요." : "요청을 처리하지 못했어요. (" + e.code + ")";
    }
  }

  static String costumeName(String code) {
    return Costumes.name(code);
  }
}
