package com.opensrc.cet;

import android.content.Context;
import android.content.SharedPreferences;
import com.opensrc.cet.analysis.SiteEnvironmentRules;
import com.opensrc.cet.data.*;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.db.TeamDbError;
import com.opensrc.cet.db.TeamDbErrorCode;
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
 */
final class FieldStore {
  /** error 가 null 이면 성공 */
  interface Done {
    void run(String error);
  }

  interface Drawn {
    void run(List<DrawResult.Drop> drops, String error);
  }

  /** 먹이 한 번의 결과. 성공이면 result != null */
  interface Fed {
    void run(com.opensrc.cet.data.FeedResult result, String error);
  }

  final SharedPreferences device;
  final ReviewField review;
  MapFoodNotice mapFoodNotice = new MapFoodNotice();
  private final Context context;
  final TeamDb db;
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
    if (active != null) {
      use(UUID.fromString(active), device.getString("activeName", ""));
      user = cachedUser();
      offline = user != null;
    }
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

  boolean offline;
  String cachedTime() {
    long at = account == null ? 0 : account.getLong("savedAt", 0);
    return at == 0 ? "저장된 펫 정보가 없어요." :
        "마지막 동기화 " + java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm")
            .withZone(ZoneId.of("Asia/Seoul")).format(Instant.ofEpochMilli(at));
  }

  private void cacheUser() {
    PetState p = user.pet;
    account.edit().putLong("level", p.level).putLong("progress", p.progress)
        .putLong("food", p.foodBalance).putLong("draws", p.drawCount).putLong("price", p.nextDrawCost)
        .putString("stage", p.stage.name()).putString("equipped", p.equippedCostume)
        .putStringSet("owned", new HashSet<>(p.ownedCostumes))
        .putString("stars", encodeStars(p.costumeStars))
        .putLong("normal", user.normalTotal).putLong("shadow", user.shadowTotal)
        .putInt("normalRem", user.normalRemainder).putInt("shadowRem", user.shadowRemainder)
        .putLong("savedAt", System.currentTimeMillis()).apply();
  }

  private UserState cachedUser() {
    if (!account.contains("savedAt")) return null;
    PetState p = new PetState(account.getLong("level", 1), account.getLong("progress", 0),
        account.getLong("food", 0), PetStage.valueOf(account.getString("stage", "EGG")),
        account.getLong("draws", 0), account.getLong("price", 50),
        new ArrayList<>(account.getStringSet("owned", Collections.emptySet())), account.getString("equipped", null),
        decodeStars(account.getString("stars", "")));
    return new UserState(id, nickname, p, account.getLong("normal", 0), account.getLong("shadow", 0),
        account.getInt("normalRem", 0), account.getInt("shadowRem", 0));
  }

  static String encodeStars(Map<String, Integer> stars) {
    StringBuilder s = new StringBuilder();
    for (Map.Entry<String, Integer> e : stars.entrySet()) {
      if (s.length() > 0) s.append(',');
      s.append(e.getKey()).append(':').append(e.getValue());
    }
    return s.toString();
  }

  static Map<String, Integer> decodeStars(String s) {
    Map<String, Integer> out = new java.util.LinkedHashMap<>();
    if (s == null || s.isEmpty()) return out;
    for (String part : s.split(",")) {
      int i = part.indexOf(':');
      if (i <= 0) continue;
      try { out.put(part.substring(0, i), Integer.parseInt(part.substring(i + 1))); } catch (NumberFormatException ignored) {}
    }
    return out;
  }

  private UUID pendingRequest(String action) {
    String previous = account.getString(action, null);
    if (previous != null) return UUID.fromString(previous);
    UUID request = UUID.randomUUID();
    account.edit().putString(action, request.toString()).apply();
    return request;
  }

  static java.time.LocalDate today() {
    return java.time.LocalDate.now(ZoneId.of("Asia/Seoul"));
  }

  boolean progressIsCurrent() {
    return account != null && today().toString().equals(account.getString("quotaDate", ""));
  }

  private void signedIn(UserState u) {
    if (!u.userId.equals(id)) {
      env = null;
      ranking = null;
    }
    use(u.userId, u.nickname);
    user = u;
    account.edit().putString("quotaDate", today().toString()).apply();
    offline = false;
    cacheUser();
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
    mapFoodNotice = new MapFoodNotice();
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
    long epoch = stateEpoch;
    db.getUserState(
        asked,
        r -> {
          if (!asked.equals(id)) return;
          if (r.ok && epoch != stateEpoch) {
            // 조회 중에 더 최신 변경 결과가 화면에 적용됐다. 이 응답은 그보다 오래됐을 수 있어 다시 읽는다
            refreshUser(done);
            return;
          }
          if (r.ok) {
            signedIn(r.data);
            done.run(null);
          } else {
            offline = r.error != null && r.error.retryable;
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

  void applyCollection(CollectionResult result) {
    if (result.replayed || user == null) {
      refreshUser(error -> onChange.run());
      return;
    }
    account.edit().putString("quotaDate", today().toString()).apply();
    stateEpoch++;
    UserState u = user;
    PetState p = u.pet;
    PetState updated = new PetState(p.level, p.progress, result.foodBalance, p.stage,
        p.drawCount, p.nextDrawCost, p.ownedCostumes, p.equippedCostume, p.costumeStars);
    user = new UserState(id, nickname, updated,
        u.normalTotal + (result.isShadowBefore ? 0 : 1), u.shadowTotal + (result.isShadowBefore ? 1 : 0),
        result.normalRemainder, result.shadowRemainder);
    cacheUser();
    refreshUser(error -> onChange.run());
  }

  /**
   * 화면에 적용한 서버 상태의 세대. 변경 응답을 적용할 때마다 올린다.
   * 그 전에 보낸 getUserState 응답이 늦게 와서 더 최신 잔액·펫을 덮어쓰지 않게 한다.
   */
  private long stateEpoch;

  /**
   * 먹이·뽑기·착용 성공 응답을 반영한다. 같은 requestId 의 재전송 응답(replayed)은 최초 처리 당시의
   * pet 이라 현재 잔액보다 오래됐을 수 있으므로 적용하지 않고 서버의 현재 상태를 다시 읽는다 (§14 재시도 규약).
   * 계정을 바꾼 뒤 도착한 응답은 then 을 부르지 않는다.
   */
  private void applyPetResult(UUID who, PetState pet, boolean replayed, Runnable then) {
    if (!who.equals(id)) return;
    if (!replayed) {
      setPet(pet);
      then.run();
      return;
    }
    refreshUser(error -> {
      if (who.equals(id)) then.run();
    });
  }

  private void setPet(PetState pet) {
    stateEpoch++;
    UserState u = state();
    user =
        new UserState(
            u.userId, u.nickname, pet, u.normalTotal, u.shadowTotal,
            u.normalRemainder, u.shadowRemainder);
    cacheUser();
  }

  // ---------- 먹이·뽑기·장착 (GR, CS) ----------

  String petNickname() {
    return account == null ? "우왕이" : account.getString("petNickname", "우왕이");
  }

  void setPetNickname(String name) {
    if (account != null) account.edit().putString("petNickname", name).apply();
  }

  // 먹이 탭은 대기 없이 바로 접수한다 (계약 r6.2 §11). 탭마다 새 requestId 를 만들어 순서대로 보내고,
  // 연결이 끊겨 응답을 못 받은 요청은 같은 ID 로 다시 보낸다(서버는 한 번만 반영).
  private final java.util.ArrayDeque<UUID> feedQueue = new java.util.ArrayDeque<>();
  private UUID feedQueueOwner;
  private boolean feedSending;

  private void loadFeedQueue() {
    if (id == null || id.equals(feedQueueOwner)) return;
    feedQueueOwner = id;
    feedQueue.clear();
    feedSending = false;
    String legacy = account.getString("feedRequest", null);
    if (legacy != null) feedQueue.add(UUID.fromString(legacy));
    for (String s : account.getString("feedQueue", "").split(",")) {
      if (!s.isEmpty() && !s.equals(legacy)) feedQueue.add(UUID.fromString(s));
    }
  }

  private void saveFeedQueue() {
    StringBuilder s = new StringBuilder();
    for (UUID u : feedQueue) { if (s.length() > 0) s.append(','); s.append(u); }
    account.edit().putString("feedQueue", s.toString()).remove("feedRequest").apply();
  }

  /** 접수했지만 아직 서버 결과를 받지 못한 먹이 탭 수 */
  int pendingFeeds() {
    loadFeedQueue();
    return feedQueue.size();
  }

  long availableFood() {
    return Math.max(0, state().pet.foodBalance - (review == null ? pendingFeeds() : 0));
  }

  /** 탭 한 번 = 새 요청 하나 */
  void feed(Fed done) {
    loadFeedQueue();
    feedQueue.add(UUID.randomUUID());
    saveFeedQueue();
    pumpFeeds(done);
  }

  /** 이전에 응답을 못 받은 요청이 있으면 같은 ID 로 다시 보낸다 */
  void resumeFeeds(Fed done) {
    if (db == null || id == null) return;
    loadFeedQueue();
    pumpFeeds(done);
  }

  private void pumpFeeds(Fed done) {
    if (feedSending || feedQueue.isEmpty()) return;
    feedSending = true;
    UUID who = id, request = feedQueue.peek();
    db.feedPet(
        who,
        request,
        r -> {
          if (!who.equals(id)) return;
          boolean retry = !r.ok && r.error != null && r.error.retryable;
          if (!retry) feedQueue.remove(request);
          if (!r.ok && !retry) feedQueue.clear(); // 먹이 부족 등: 뒤에 쌓인 탭도 처리할 수 없다
          saveFeedQueue();
          if (!r.ok) {
            feedSending = false;
            done.run(null, message(r.error));
            return;
          }
          HungerReminder.recordFeeding(context, who.toString(), System.currentTimeMillis());
          // 다음 탭은 이 결과(재전송이면 최신 상태 재조회)를 반영한 뒤 보낸다
          applyPetResult(who, r.data.pet, r.data.replayed, () -> {
            feedSending = false;
            done.run(r.data, null);
            pumpFeeds(done);
          });
        });
  }

  /** Shows each confirmed growth event once, including a response recovered by retry. */
  boolean claimGrowthNotice(FeedResult result) {
    String key = result.evolved ? "evolutionShown" : "levelUpShown";
    long level = result.pet.level;
    if (account.getLong(key, 0) >= level) return false;
    account.edit().putLong(key, level).apply();
    return true;
  }

  int pendingDrawCount() {
    if (review != null || account == null) return 0;
    if (account.contains("drawRequest")) return 1;
    return account.contains("drawBundleRequest") ? PetCostumes.BUNDLE_DRAWS : 0;
  }

  void draw(boolean bundle, Drawn done) {
    if (review != null) {
      drawTestOutfits(bundle ? PetCostumes.BUNDLE_DRAWS : 1, done);
      return;
    }
    int pending = pendingDrawCount();
    if (pending != 0 && pending != (bundle ? PetCostumes.BUNDLE_DRAWS : 1)) {
      done.run(null, "이전 뽑기 결과를 먼저 확인해 주세요.");
      return;
    }
    UUID who = id;
    String key = bundle ? "drawBundleRequest" : "drawRequest";
    UUID request = pendingRequest(key);
    TeamDb.Callback<DrawResult> callback = r -> {
      if (!who.equals(id)) return;
      if (r.ok || r.error == null
          || (!r.error.retryable && r.error.code != TeamDbErrorCode.DB_UNAVAILABLE)) {
        account.edit().remove(key).apply();
      }
      if (!r.ok) {
        done.run(null, message(r.error));
        return;
      }
      applyPetResult(who, r.data.pet, r.data.replayed, () -> done.run(r.data.drops, null));
    };
    if (bundle) db.drawCostumeBundle(who, request, callback);
    else db.drawCostume(who, request, callback);
  }

  private void drawTestOutfits(int count, Drawn done) {
    Set<String> owned = new HashSet<>(review.prefs.getStringSet("outfits", Collections.emptySet()));
    List<String> remaining = new ArrayList<>(Costumes.ALL);
    remaining.removeAll(owned);
    if (remaining.size() < count) {
      done.run(null, remaining.isEmpty() ? "테스트 의상을 모두 모았어요." : "10+1회 뽑기 후보가 부족해요.");
      return;
    }
    Collections.shuffle(remaining, java.util.concurrent.ThreadLocalRandom.current());
    List<DrawResult.Drop> drops = new ArrayList<>(count);
    for (String code : remaining.subList(0, count)) {
      owned.add(code);
      drops.add(new DrawResult.Drop(code, Costumes.rarity(code), 0));
    }
    review.prefs.edit().putStringSet("outfits", owned).apply();
    done.run(drops, null);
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
          applyPetResult(who, r.data.pet, r.data.replayed, () -> done.run(null));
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
    if (m.eco2Ppm == null) edit.remove("rx.eco2"); else edit.putInt("rx.eco2", m.eco2Ppm);
    edit.putLong("rx.displayAt", System.currentTimeMillis()).apply();
    onChange.run();
    if (device.getBoolean("airEffect", false) && m.eco2Ppm != null && m.eco2Ppm >= 1000)
      new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> onChange.run(), 2050);
  }

  private final Set<Integer> siteLookups = new HashSet<>();

  void observed(Measurement m) {
    String key = "siteName." + m.sensorNo;
    String cached = device.getString(key, null);
    received(m, cached == null ? "센서 " + m.sensorNo : cached);
    if (cached != null || !siteLookups.add(m.sensorNo)) return;
    UUID owner = id;
    db.getSiteEnvironment(m.sensorNo, result -> {
      siteLookups.remove(m.sensorNo);
      if (!result.ok) return;
      device.edit().putString(key, result.data.siteName).apply();
      if (owner.equals(id) && account.getInt("rx.sensor", 0) == m.sensorNo) {
        account.edit().putString("rx.site", result.data.siteName).apply();
        onChange.run();
      }
    });
  }

  SiteEnvironment lastReceived() {
    if (account == null || !account.contains("rx.at")) {
      return new SiteEnvironment(0, "", null, null, null, null, null, null);
    }
    Instant at = Instant.ofEpochMilli(account.getLong("rx.at", 0));
    String temp = account.getString("rx.temp", null), humidity = account.getString("rx.humidity", null);
    return new SiteEnvironment(account.getInt("rx.sensor", 0), account.getString("rx.site", ""),
        temp == null ? null : Double.valueOf(temp), at,
        humidity == null ? null : Double.valueOf(humidity), at, account.contains("rx.eco2") ? account.getInt("rx.eco2", 0) : null, at);
  }

  PetEnvironment petEnvironment() {
    SiteEnvironment e = lastReceived();
    if (e.sensorNo == 0) return PetEnvironment.resolve("MISSING", "MISSING");
    try {
      SiteEnvironmentRules r = new SiteEnvironmentRules(e.sensorNo);
      r.include(
          e.sensorNo, e.temperatureC, e.tempMeasuredAt, e.humidityRh, e.humidityMeasuredAt,
          e.eco2Ppm, e.eco2MeasuredAt);
      PetEnvironment base = PetEnvironment.resolve(r.temperatureState().name(), r.humidityState().name());
      return base.withCough(device.getBoolean("airEffect", false), e.eco2Ppm, Instant.ofEpochMilli(account.getLong("rx.displayAt", 0)));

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
      case LEVEL_LOCKED:
        return "성체가 되는 Lv.16에 열려요.";
      case ALL_OWNED:
        return "코스튬을 모두 모았어요.";
      case DRAW_BUNDLE_UNAVAILABLE:
        return "10+1회 뽑기 후보가 부족해요.";
      case NOT_OWNED:
        return "보유하지 않은 코스튬이에요.";
      case FEEDBACK_EXISTS: return "이 시간대에는 이미 의견을 등록했어요.";
      case FEEDBACK_EXPIRED: return "수집 당일에만 의견을 등록할 수 있어요.";
      case NOT_ELIGIBLE: return "이 시간대의 수집 근거가 부족해요.";
      case ID_CONFLICT: return "저장 결과가 달라졌어요. 화면을 다시 열어 확인해 주세요.";
      case DB_UNAVAILABLE:
        return "연결 실패, 다시 시도해 주세요.";
      default:
        return e.retryable ? "연결 실패, 다시 시도해 주세요." : "요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.";
    }
  }

  static String costumeName(String code) {
    return Costumes.name(code);
  }
}
