package com.opensrc.cet.db;

import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.DrawResult;
import com.opensrc.cet.data.DailyQuests;
import com.opensrc.cet.data.EquipResult;
import com.opensrc.cet.data.FeedResult;
import com.opensrc.cet.data.FeedbackInput;
import com.opensrc.cet.data.FeedbackResult;
import com.opensrc.cet.data.FeedbackRow;
import com.opensrc.cet.data.FeedbackSlot;
import com.opensrc.cet.data.FeedbackSlots;
import com.opensrc.cet.data.FeedbackBoard;
import com.opensrc.cet.data.FeedbackFeed;
import com.opensrc.cet.data.BoardDay;
import com.opensrc.cet.data.BoardPost;
import com.opensrc.cet.data.FieldQuests;
import com.opensrc.cet.data.QuestPrompt;
import com.opensrc.cet.data.FeltHumidity;
import com.opensrc.cet.data.FeltTemp;
import com.opensrc.cet.data.Grant;
import com.opensrc.cet.data.GrantReason;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PetStage;
import com.opensrc.cet.data.PetState;
import com.opensrc.cet.data.RankRow;
import com.opensrc.cet.data.Ranking;
import com.opensrc.cet.data.Sample;
import com.opensrc.cet.data.SlotResponseCount;
import com.opensrc.cet.data.ShadowSite;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.data.SiteEnvironment;
import com.opensrc.cet.data.UserState;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 계약서 JSON ↔ Java 데이터 클래스 변환. Supabase 함수의 응답 필드 이름은 계약서와 같다.
 * 시각은 "2026-11-25T03:00:00Z" 와 "2026-11-25T03:00:00+00:00" 형식을 모두 읽는다.
 */
final class TeamDbJson {
    private TeamDbJson() {}

    // ── 요청 만들기 ─────────────────────────────────────────────

    static JSONObject collectionInput(CollectionInput in) throws JSONException {
        Measurement m = in.measurement;
        JSONObject measurement = new JSONObject()
                .put("sensorNo", m.sensorNo)
                .put("sensorMac", m.sensorMac)
                .put("measuredAt", m.measuredAt.toString())
                .put("collectedAt", m.collectedAt.toString())
                .put("rssiDbm", m.rssiDbm)
                .put("temperatureC", nullable(m.temperatureC))
                .put("humidityRh", nullable(m.humidityRh))
                .put("co2Ppm", nullable(m.co2Ppm))
                .put("eco2Ppm", nullable(m.eco2Ppm))
                .put("aqi", nullable(m.aqi))
                .put("tvocPpb", nullable(m.tvocPpb));
        return new JSONObject()
                .put("collectionId", in.collectionId.toString())
                .put("userId", in.userId.toString())
                .put("windowId", in.windowId.toString())
                .put("windowStartAt", in.windowStartAt.toString())
                .put("candidateSensorNo", in.candidateSensorNo == null ? JSONObject.NULL : in.candidateSensorNo)
                .put("measurement", measurement)
                .put("publicRoute", in.publicRoute.name())
                .put("publicId", nullable(in.publicId));
    }

    static JSONObject feedbackInput(FeedbackInput in) throws JSONException {
        JSONArray issues = new JSONArray();
        for (Issue issue : in.issues) {
            issues.put(issue.name());
        }
        return new JSONObject()
                .put("feedbackId", in.feedbackId.toString())
                .put("userId", in.userId.toString())
                .put("sensorNo", in.sensorNo)
                .put("collectionDate", in.collectionDate.toString())
                .put("slotStartHour", in.slotStartHour)
                .put("feltTemp", in.feltTemp.name())
                .put("feltHumidity", in.feltHumidity.name())
                .put("issues", issues)
                .put("memo", nullable(in.memo))
                .put("photoKey", nullable(in.photoKey));
    }

    private static Object nullable(Object value) {
        return value == null ? JSONObject.NULL : value;
    }

    // ── 응답 읽기 ───────────────────────────────────────────────

    static DailyQuests dailyQuests(JSONObject o) throws JSONException {
        return new DailyQuests(LocalDate.parse(o.getString("day")), o.getInt("normal"), o.getInt("shadow"),
                o.getInt("firstFood"), o.getInt("normalFood"), o.getInt("shadowFood"), o.getInt("feedbackFood"),
                sensorNumbers(o.getJSONArray("sites")), sensorNumbers(o.getJSONArray("completedSites")));
    }

    private static List<Integer> sensorNumbers(JSONArray array) throws JSONException {
        List<Integer> numbers = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) numbers.add(array.getInt(i));
        return numbers;
    }

    static UserState userState(JSONObject o) throws JSONException {
        return new UserState(
                UUID.fromString(o.getString("userId")),
                o.getString("nickname"),
                petState(o.getJSONObject("pet")),
                o.getLong("normalTotal"),
                o.getLong("shadowTotal"),
                o.getInt("normalRemainder"),
                o.getInt("shadowRemainder"));
    }

    static PetState petState(JSONObject o) throws JSONException {
        List<String> owned = new ArrayList<>();
        JSONArray arr = o.getJSONArray("ownedCostumes");
        for (int i = 0; i < arr.length(); i++) {
            owned.add(arr.getString(i));
        }
        // 계약 r6.2: 코드 → 0~3성. 없거나 예전 응답이면 0성
        java.util.Map<String, Integer> stars = new java.util.LinkedHashMap<>();
        JSONObject starObj = o.optJSONObject("costumeStars");
        if (starObj != null) {
            java.util.Iterator<String> keys = starObj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                stars.put(k, Math.max(0, Math.min(3, starObj.optInt(k, 0))));
            }
        }
        return new PetState(
                o.getLong("level"),
                o.getLong("progress"),
                o.getLong("foodBalance"),
                PetStage.valueOf(o.getString("stage")),
                o.getLong("drawCount"),
                o.getLong("nextDrawCost"),
                owned,
                optString(o, "equippedCostume"),
                stars);
    }

    static List<Grant> grants(JSONArray arr) throws JSONException {
        List<Grant> grants = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject g = arr.getJSONObject(i);
            grants.add(new Grant(GrantReason.valueOf(g.getString("reason")), g.getInt("food")));
        }
        return grants;
    }

    static CollectionResult collectionResult(JSONObject o) throws JSONException {
        return new CollectionResult(
                UUID.fromString(o.getString("collectionId")),
                o.getBoolean("credited"),
                o.getBoolean("isShadowBefore"),
                o.getBoolean("measurementAdded"),
                grants(o.getJSONArray("grants")),
                o.getLong("foodBalance"),
                o.getInt("normalRemainder"),
                o.getInt("shadowRemainder"),
                o.getBoolean("replayed"));
    }

    static FeedbackResult feedbackResult(JSONObject o) throws JSONException {
        return new FeedbackResult(
                UUID.fromString(o.getString("feedbackId")),
                o.getInt("sensorNo"),
                LocalDate.parse(o.getString("collectionDate")),
                o.getInt("slotStartHour"),
                instant(o.getString("submittedAt")),
                o.getInt("evidenceCount"),
                o.getInt("todayCount"),
                o.getInt("awardedFood"),
                o.getInt("dailyFeedbackFoodGranted"),
                o.getInt("responseBefore"),
                o.getInt("responseAfter"),
                grants(o.getJSONArray("grants")),
                o.getLong("foodBalance"),
                o.getBoolean("replayed"));
    }

    static FeedbackSlots feedbackSlots(JSONObject o) throws JSONException {
        List<FeedbackSlot> slots = new ArrayList<>();
        JSONArray arr = o.getJSONArray("slots");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.getJSONObject(i);
            slots.add(new FeedbackSlot(
                    s.getInt("slotStartHour"),
                    s.getInt("evidenceCount"),
                    s.getBoolean("alreadySubmitted"),
                    s.getBoolean("canSubmit"),
                    s.getInt("previewFood"),
                    s.optInt("previewFoodWithPhoto", s.getInt("previewFood"))));
        }
        return new FeedbackSlots(LocalDate.parse(o.getString("collectionDate")), slots);
    }

    static SiteEnvironment siteEnvironment(JSONObject o) throws JSONException {
        return new SiteEnvironment(
                o.getInt("sensorNo"),
                o.getString("siteName"),
                optDouble(o, "temperatureC"),
                optInstant(o, "tempMeasuredAt"),
                optDouble(o, "humidityRh"),
                optInstant(o, "humidityMeasuredAt"),
                optInt(o, "eco2Ppm"),
                optInstant(o, "eco2MeasuredAt"),
                optInt(o, "co2Ppm"),
                optInt(o, "aqi"),
                optInt(o, "tvocPpb"),
                optInstant(o, "lastObservedAt"));
    }

    static ShadowSites shadowSites(JSONObject o) throws JSONException {
        List<ShadowSite> sites = new ArrayList<>();
        JSONArray arr = o.optJSONArray("sites");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.getJSONObject(i);
                sites.add(new ShadowSite(s.getInt("sensorNo"), s.getLong("uniqueMeasurements")));
            }
        }
        return new ShadowSites(sites, optInstant(o, "updatedAt"));
    }

    static AnalysisInputs analysisInputs(JSONObject o) throws JSONException {
        List<Sample> samples = new ArrayList<>();
        JSONArray s = o.getJSONArray("samples");
        for (int i = 0; i < s.length(); i++) {
            JSONObject row = s.getJSONObject(i);
            samples.add(new Sample(
                    row.getInt("sensorNo"),
                    instant(row.getString("measuredAt")),
                    optDouble(row, "temperatureC"),
                    optDouble(row, "humidityRh")));
        }
        List<FeedbackRow> feedbacks = new ArrayList<>();
        JSONArray f = o.getJSONArray("feedbacks");
        for (int i = 0; i < f.length(); i++) {
            JSONObject row = f.getJSONObject(i);
            List<Issue> issues = new ArrayList<>();
            JSONArray arr = row.getJSONArray("issues");
            for (int j = 0; j < arr.length(); j++) {
                issues.add(Issue.valueOf(arr.getString(j)));
            }
            feedbacks.add(new FeedbackRow(
                    UUID.fromString(row.getString("feedbackId")),
                    row.getInt("sensorNo"),
                    LocalDate.parse(row.getString("collectionDate")),
                    row.getInt("slotStartHour"),
                    FeltTemp.valueOf(row.getString("feltTemp")),
                    FeltHumidity.valueOf(row.getString("feltHumidity")),
                    issues));
        }
        return new AnalysisInputs(samples, feedbacks, responseCounts(o));
    }

    /** 공통 SQL 집계 행 (responseCounts 가 없으면 빈 목록) */
    static List<SlotResponseCount> responseCounts(JSONObject o) throws JSONException {
        List<SlotResponseCount> counts = new ArrayList<>();
        JSONArray c = o.optJSONArray("responseCounts");
        if (c != null) {
            for (int i = 0; i < c.length(); i++) {
                JSONObject row = c.getJSONObject(i);
                counts.add(new SlotResponseCount(
                        row.getInt("sensorNo"),
                        row.getInt("slotStartHour"),
                        row.getInt("responseN"),
                        row.getBoolean("needsFeedback")));
            }
        }
        return counts;
    }

    // ── §12 게시판 ─────────────────────────────────────────────

    static FeedbackBoard feedbackBoard(JSONObject o) throws JSONException {
        return feedbackBoard(o, null);
    }

    /**
     * @param photoBaseUrl 사진 키 앞에 붙일 공개 열람 주소 (끝에 '/'). null 이면 키를 그대로 둔다.
     *                     서버가 photoUrl 을 직접 주면 그 값을 쓴다.
     */
    static FeedbackBoard feedbackBoard(JSONObject o, String photoBaseUrl) throws JSONException {
        List<BoardDay> days = new ArrayList<>();
        JSONArray d = o.getJSONArray("days");
        for (int i = 0; i < d.length(); i++) {
            JSONObject day = d.getJSONObject(i);
            List<BoardPost> posts = new ArrayList<>();
            JSONArray p = day.getJSONArray("posts");
            for (int j = 0; j < p.length(); j++) {
                posts.add(boardPost(p.getJSONObject(j), photoBaseUrl));
            }
            days.add(new BoardDay(LocalDate.parse(day.getString("collectionDate")), posts));
        }
        return new FeedbackBoard(LocalDate.parse(o.getString("asOfDate")), o.getString("siteName"),
                days, analysisInputs(o.getJSONObject("analysis")));
    }

    static FeedbackFeed feedbackFeed(JSONObject o, String photoBaseUrl) throws JSONException {
        JSONArray rows = o.getJSONArray("posts");
        JSONObject counts = o.getJSONObject("dayCounts");
        List<FeedbackFeed.Entry> posts = new ArrayList<>();
        Map<LocalDate, Long> dayCounts = new HashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            LocalDate day = LocalDate.parse(row.getString("collectionDate"));
            posts.add(new FeedbackFeed.Entry(row.getInt("sensorNo"), row.getString("siteName"),
                    day, row.getInt("slotStartHour"), boardPost(row, photoBaseUrl)));
            if (!dayCounts.containsKey(day)) dayCounts.put(day, counts.getLong(day.toString()));
        }
        return new FeedbackFeed(posts, o.getBoolean("hasMore"), dayCounts);
    }

    private static BoardPost boardPost(JSONObject post, String photoBaseUrl) throws JSONException {
        List<Issue> issues = new ArrayList<>();
        JSONArray arr = post.getJSONArray("issues");
        for (int i = 0; i < arr.length(); i++) issues.add(Issue.valueOf(arr.getString(i)));
        return new BoardPost(UUID.fromString(post.getString("feedbackId")),
                instant(post.getString("submittedAt")), post.getInt("evidenceCount"),
                FeltTemp.valueOf(post.getString("feltTemp")),
                FeltHumidity.valueOf(post.getString("feltHumidity")), issues,
                optString(post, "memo"), photoUrl(post, photoBaseUrl));
    }

    private static String photoUrl(JSONObject post, String photoBaseUrl) throws JSONException {
        String url = optString(post, "photoUrl");
        if (url != null && !url.isEmpty()) return url;
        String key = optString(post, "photoKey");
        if (key == null || key.isEmpty()) return null;
        return photoBaseUrl == null ? key : photoBaseUrl + key;
    }

    // ── §12 현장 의뢰 ──────────────────────────────────────────

    static FieldQuests fieldQuests(JSONObject o) throws JSONException {
        return FieldQuests.select(LocalDate.parse(o.getString("asOfDate")), responseCounts(o));
    }

    static QuestPrompt questPrompt(JSONObject o) throws JSONException {
        return new QuestPrompt(o.getBoolean("show"), o.getInt("responseN"));
    }

    static FeedResult feedResult(JSONObject o) throws JSONException {
        return new FeedResult(petState(o.getJSONObject("pet")),
                o.getBoolean("leveledUp"), o.getBoolean("evolved"), o.getBoolean("replayed"));
    }

    static DrawResult drawResult(JSONObject o) throws JSONException {
        PetState pet = petState(o.getJSONObject("pet"));
        String code = o.getString("drawnCostume");
        return new DrawResult(pet, code, optString(o, "rarity"),
                o.has("starsAfter") ? o.getInt("starsAfter") : pet.stars(code),
                o.getLong("spentFood"), o.getBoolean("replayed"));
    }

    static DrawResult drawBundleResult(JSONObject o) throws JSONException {
        JSONArray rows = o.getJSONArray("draws");
        if (rows.length() != com.opensrc.cet.pet.PetCostumes.BUNDLE_DRAWS) {
            throw new JSONException("Expected 11 skin draw results");
        }
        List<DrawResult.Drop> drops = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            drops.add(new DrawResult.Drop(row.getString("drawnCostume"), row.getString("rarity"),
                    row.getInt("starsAfter")));
        }
        return new DrawResult(petState(o.getJSONObject("pet")), drops,
                o.getLong("spentFood"), o.getBoolean("replayed"));
    }

    static EquipResult equipResult(JSONObject o) throws JSONException {
        return new EquipResult(petState(o.getJSONObject("pet")), o.getBoolean("replayed"));
    }

    static Ranking ranking(JSONObject o) throws JSONException {
        List<RankRow> top = new ArrayList<>();
        JSONArray arr = o.getJSONArray("top");
        for (int i = 0; i < arr.length(); i++) {
            top.add(rankRow(arr.getJSONObject(i)));
        }
        return new Ranking(top, rankRow(o.getJSONObject("me")));
    }

    private static RankRow rankRow(JSONObject o) throws JSONException {
        return new RankRow(o.getInt("rank"), o.getString("nickname"),
                o.getLong("level"), o.getLong("progress"), PetStage.valueOf(o.getString("stage")));
    }

    // ── null 을 허용하는 값 읽기 ─────────────────────────────────

    static Instant instant(String text) {
        return OffsetDateTime.parse(text).toInstant();
    }

    private static Instant optInstant(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : instant(o.getString(key));
    }

    private static Double optDouble(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getDouble(key);
    }

    private static Integer optInt(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getInt(key);
    }

    private static String optString(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getString(key);
    }
}
