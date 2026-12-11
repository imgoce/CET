package com.opensrc.cet.db;

import android.os.Handler;
import android.os.Looper;

import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.DrawResult;
import com.opensrc.cet.data.DailyQuests;
import com.opensrc.cet.data.EquipResult;
import com.opensrc.cet.data.FeedResult;
import com.opensrc.cet.data.FeedbackInput;
import com.opensrc.cet.data.FeedbackResult;
import com.opensrc.cet.data.FeedbackSlots;
import com.opensrc.cet.data.FeedbackBoard;
import com.opensrc.cet.data.FeedbackFeed;
import com.opensrc.cet.data.FieldQuests;
import com.opensrc.cet.data.QuestPrompt;
import com.opensrc.cet.data.Ranking;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.data.SiteEnvironment;
import com.opensrc.cet.data.UserState;
import com.opensrc.cet.net.HttpTransport;
import com.opensrc.cet.net.HttpUrlConnectionTransport;

import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.SlotResponseCount;
import com.opensrc.cet.results.SiteResults;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * {@link TeamDb}의 Supabase 구현 (③ 곽예찬). backend/ 의 SQL 함수를 HTTP 로 호출한다.
 *
 * <pre>
 * TeamDb db = new SupabaseTeamDb(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, false);
 * TeamDb testDb = new SupabaseTeamDb(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, true); // 테스트 모드
 * </pre>
 *
 * <ul>
 *   <li>요청은 백그라운드 스레드에서 보내고, 콜백은 메인 스레드에서 부른다.</li>
 *   <li>DB가 돌려준 계약서 오류 코드는 {@link TeamDbErrorCode}로 바꾼다 (retryable = false).</li>
 *   <li>네트워크 실패·서버 오류(5xx)는 DB_UNAVAILABLE (retryable = true). 같은 ID로 다시 보내면 된다.</li>
 *   <li>테스트 모드 인스턴스는 commitCollection 을 테스트 저장 공간에만 기록한다 (DC-7).</li>
 * </ul>
 */
public final class SupabaseTeamDb implements TeamDb {

    /** JSON 응답을 결과 객체로 바꾸는 함수 */
    interface Parser<T> {
        T parse(JSONObject json) throws JSONException;
    }

    /** 현장 사진 버킷 (계약서 r4 §09). 키 = '{userId}/{feedbackId}.jpg' */
    static final String PHOTO_BUCKET = "feedback-photos";

    private final String rpcBaseUrl;
    /** Storage 쓰기 주소: …/storage/v1/object/feedback-photos/ */
    private final String photoObjectUrl;
    /** Storage 공개 읽기 주소: …/storage/v1/object/public/feedback-photos/ */
    private final String photoPublicUrl;
    private final String apiKey;
    private final boolean testMode;
    private final HttpTransport transport;
    private final Executor networkExecutor;
    private final Executor callbackExecutor;

    public SupabaseTeamDb(String supabaseUrl, String publishableKey, boolean testMode) {
        this(supabaseUrl, publishableKey, testMode, new HttpUrlConnectionTransport(),
                Executors.newFixedThreadPool(2), new MainThreadExecutor());
    }

    /** 테스트용: 통로와 스레드를 바꿔 끼울 수 있다 */
    SupabaseTeamDb(String supabaseUrl, String publishableKey, boolean testMode, HttpTransport transport,
                   Executor networkExecutor, Executor callbackExecutor) {
        String base = Objects.requireNonNull(supabaseUrl, "supabaseUrl");
        String root = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.rpcBaseUrl = root + "/rest/v1/rpc/";
        this.photoObjectUrl = root + "/storage/v1/object/" + PHOTO_BUCKET + "/";
        this.photoPublicUrl = root + "/storage/v1/object/public/" + PHOTO_BUCKET + "/";
        this.apiKey = Objects.requireNonNull(publishableKey, "publishableKey");
        this.testMode = testMode;
        this.transport = Objects.requireNonNull(transport, "transport");
        this.networkExecutor = Objects.requireNonNull(networkExecutor, "networkExecutor");
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor, "callbackExecutor");
    }

    // ── §08 닉네임 접속 ───────────────────────────────────────────

    @Override
    public void registerUser(UUID requestId, String nickname, Callback<UserState> callback) {
        call("register_user", params -> params
                .put("p_request_id", requestId.toString())
                .put("p_nickname", nickname), TeamDbJson::userState, callback);
    }

    @Override
    public void loginByNickname(String nickname, Callback<UserState> callback) {
        call("login_by_nickname", params -> params.put("p_nickname", nickname), TeamDbJson::userState, callback);
    }

    @Override
    public void getUserState(UUID userId, Callback<UserState> callback) {
        call("get_user_state", params -> params.put("p_user_id", userId.toString()), TeamDbJson::userState, callback);
    }

    // ── §06 수집 / §09 피드백 ────────────────────────────────────

    @Override
    public void commitCollection(CollectionInput input, Callback<CollectionResult> callback) {
        call("commit_collection", params -> params
                .put("p_input", TeamDbJson.collectionInput(input))
                .put("p_test", testMode), TeamDbJson::collectionResult, callback);
    }

    @Override
    public void getFeedbackSlots(UUID userId, int sensorNo, Callback<FeedbackSlots> callback) {
        call("get_feedback_slots", params -> params
                .put("p_user_id", userId.toString())
                .put("p_sensor_no", sensorNo), TeamDbJson::feedbackSlots, callback);
    }

    @Override
    public void submitFeedback(FeedbackInput input, Callback<FeedbackResult> callback) {
        call("submit_feedback", params -> params.put("p_input", TeamDbJson.feedbackInput(input)),
                TeamDbJson::feedbackResult, callback);
    }

    /** 사진 키: 한 글(피드백 UUID)당 한 장. 교체·재시도는 같은 키를 덮어쓴다 (게시 전까지) */
    public static String photoKey(UUID userId, UUID feedbackId) {
        return userId + "/" + feedbackId + ".jpg";
    }

    @Override
    public void uploadFeedbackPhoto(UUID userId, UUID feedbackId, byte[] jpeg, Callback<String> callback) {
        Objects.requireNonNull(callback, "callback");
        String key = photoKey(userId, feedbackId);
        networkExecutor.execute(() -> {
            TeamDbResult<String> result;
            try {
                Map<String, String> headers = storageHeaders();
                headers.put("Content-Type", "image/jpeg");
                headers.put("x-upsert", "true");
                HttpTransport.Response response = transport.sendBytes("POST", photoObjectUrl + key, headers, jpeg);
                result = response.status >= 200 && response.status < 300
                        ? TeamDbResult.success(key) : TeamDbResult.<String>failure(storageError(response));
            } catch (IOException e) {
                result = TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE, "사진을 올리지 못했어요: " + e.getMessage(), true);
            }
            TeamDbResult<String> done = result;
            callbackExecutor.execute(() -> callback.onResult(done));
        });
    }

    @Override
    public void deleteFeedbackPhoto(String photoKey, Callback<Boolean> callback) {
        Objects.requireNonNull(callback, "callback");
        networkExecutor.execute(() -> {
            TeamDbResult<Boolean> result;
            try {
                HttpTransport.Response response = transport.send("DELETE", photoObjectUrl + photoKey, storageHeaders(), null);
                result = response.status >= 200 && response.status < 300
                        ? TeamDbResult.success(true) : TeamDbResult.<Boolean>failure(storageError(response));
            } catch (IOException e) {
                result = TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE, e.getMessage(), true);
            }
            TeamDbResult<Boolean> done = result;
            callbackExecutor.execute(() -> callback.onResult(done));
        });
    }

    /** Storage 오류: 5xx·연결 문제는 재시도 가능, 그 밖(정책 거부·형식)은 입력 오류 */
    static TeamDbError storageError(HttpTransport.Response response) {
        String message = "";
        try {
            message = new JSONObject(response.body).optString("message", "");
        } catch (JSONException ignored) {
            // 본문이 JSON 이 아니면 상태 코드로만 판단
        }
        if (response.status >= 500 || response.status == 408 || response.status == 429) {
            return new TeamDbError(TeamDbErrorCode.DB_UNAVAILABLE, "사진 저장소 오류 (" + response.status + ") " + message, true);
        }
        return new TeamDbError(TeamDbErrorCode.INVALID_INPUT, "사진을 저장할 수 없어요 (" + response.status + ") " + message, false);
    }

    private Map<String, String> storageHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("apikey", apiKey);
        return headers;
    }

    // ── §10·07·12 조회 ───────────────────────────────────────────

    @Override
    public void getSiteEnvironment(int sensorNo, Callback<SiteEnvironment> callback) {
        call("get_site_environment", params -> params.put("p_sensor_no", sensorNo),
                TeamDbJson::siteEnvironment, callback);
    }

    @Override
    public void getShadowSites(Callback<ShadowSites> callback) {
        call("get_shadow_sites", params -> params, TeamDbJson::shadowSites, callback);
    }

    @Override
    public void getAnalysisInputs(LocalDate asOfDate, Callback<AnalysisInputs> callback) {
        call("get_analysis_inputs", params -> params.put("p_as_of_date", asOfDate.toString()),
                TeamDbJson::analysisInputs, callback);
    }

    @Override
    public void getFeedbackBoard(int sensorNo, int slotStartHour, LocalDate collectionDate,
                                 Callback<FeedbackBoard> callback) {
        call("get_feedback_board", params -> params
                .put("p_sensor_no", sensorNo)
                .put("p_slot_start_hour", slotStartHour)
                .put("p_collection_date", collectionDate == null ? JSONObject.NULL : collectionDate.toString()),
                json -> withSummary(TeamDbJson.feedbackBoard(json, photoPublicUrl), sensorNo, slotStartHour), callback);
    }

    @Override
    public void getFeedbackFeed(Integer sensorNo, Integer slotStartHour, Issue issue, boolean ascending,
                                FeedbackFeed.Entry after, Callback<FeedbackFeed> callback) {
        call("get_feedback_feed_v2", params -> params
                .put("p_sensor_no", sensorNo == null ? JSONObject.NULL : sensorNo)
                .put("p_slot_start_hour", slotStartHour == null ? JSONObject.NULL : slotStartHour)
                .put("p_issue", issue == null ? JSONObject.NULL : issue.name())
                .put("p_ascending", ascending)
                .put("p_after_date", after == null ? JSONObject.NULL : after.collectionDate.toString())
                .put("p_after_hour", after == null ? JSONObject.NULL : after.slotStartHour)
                .put("p_after_submitted_at", after == null ? JSONObject.NULL : after.post.submittedAt.toString())
                .put("p_after_id", after == null ? JSONObject.NULL : after.post.feedbackId.toString()),
                json -> TeamDbJson.feedbackFeed(json, photoPublicUrl), callback);
    }

    /**
     * 게시판 summary: 같은 스냅샷의 분석 입력을 ⑤ aggregateSites(SiteResults.aggregate)에 넣고
     * 요청한 센서·시간대 한 칸을 고른다. 날짜 필터는 분석 입력에 적용하지 않는다 (계약서 §12).
     */
    static FeedbackBoard withSummary(FeedbackBoard board, int sensorNo, int slotStartHour) {
        // 서버는 이 센서의 8행만 준다. ⑤ 집계는 34×8행을 모두 요구하므로 나머지는 0건으로 채운다
        // (요청한 한 칸만 쓰므로 결과에 영향 없음)
        List<SlotResponseCount> counts = new ArrayList<>(board.analysis.responseCounts);
        Set<Integer> present = new HashSet<>();
        for (SlotResponseCount c : counts) present.add(c.sensorNo * 100 + c.slotStartHour);
        for (int sensor = 1; sensor <= 34; sensor++) {
            for (int hour : com.opensrc.cet.analysis.FeedbackRules.SLOT_STARTS) {
                if (!present.contains(sensor * 100 + hour)) counts.add(new SlotResponseCount(sensor, hour, 0, true));
            }
        }
        AnalysisInputs full = new AnalysisInputs(board.analysis.samples, board.analysis.feedbacks, counts);
        for (SiteSlot<Issue> slot : SiteResults.aggregate(board.asOfDate, full)) {
            if (slot.sensorNo == sensorNo && slot.slotStartHour == slotStartHour) {
                return board.withSummary(slot);
            }
        }
        return board;
    }

    @Override
    public void getFieldQuests(Callback<FieldQuests> callback) {
        call("get_field_quests", params -> params, TeamDbJson::fieldQuests, callback);
    }

    @Override
    public void claimQuestPrompt(UUID userId, LocalDate collectionDate, int sensorNo, int slotStartHour,
                                 Callback<QuestPrompt> callback) {
        call("claim_quest_prompt", params -> params
                .put("p_user_id", userId.toString())
                .put("p_collection_date", collectionDate.toString())
                .put("p_sensor_no", sensorNo)
                .put("p_slot_start_hour", slotStartHour), TeamDbJson::questPrompt, callback);
    }

    // ── §11 먹이·장식·랭킹 ───────────────────────────────────────

    @Override
    public void feedPet(UUID userId, UUID requestId, Callback<FeedResult> callback) {
        call("feed_pet", params -> params
                .put("p_user_id", userId.toString())
                .put("p_request_id", requestId.toString()), TeamDbJson::feedResult, callback);
    }

    @Override
    public void drawCostume(UUID userId, UUID requestId, Callback<DrawResult> callback) {
        call("draw_costume", params -> params
                .put("p_user_id", userId.toString())
                .put("p_request_id", requestId.toString()), TeamDbJson::drawResult, callback);
    }

    @Override
    public void drawCostumeBundle(UUID userId, UUID requestId, Callback<DrawResult> callback) {
        call("draw_costume_bundle", params -> params
                .put("p_user_id", userId.toString())
                .put("p_request_id", requestId.toString()), TeamDbJson::drawBundleResult, callback);
    }

    @Override
    public void equipCostume(UUID userId, UUID requestId, String costume, Callback<EquipResult> callback) {
        call("equip_costume", params -> params
                .put("p_user_id", userId.toString())
                .put("p_request_id", requestId.toString())
                .put("p_costume", costume == null ? JSONObject.NULL : costume), TeamDbJson::equipResult, callback);
    }

    @Override
    public void getDailyQuests(UUID userId, Callback<DailyQuests> callback) {
        call("get_daily_quests", params -> params.put("p_user_id", userId.toString()),
                TeamDbJson::dailyQuests, callback);
    }

    @Override
    public void getRanking(UUID userId, Callback<Ranking> callback) {
        call("get_ranking", params -> params.put("p_user_id", userId.toString()), TeamDbJson::ranking, callback);
    }

    // ── 공통 처리 ─────────────────────────────────────────────────

    /** 요청 파라미터를 채우는 함수 */
    interface ParamsBuilder {
        JSONObject fill(JSONObject params) throws JSONException;
    }

    private <T> void call(String function, ParamsBuilder params, Parser<T> parser, Callback<T> callback) {
        Objects.requireNonNull(callback, "callback");
        networkExecutor.execute(() -> {
            TeamDbResult<T> result = invoke(function, params, parser);
            callbackExecutor.execute(() -> callback.onResult(result));
        });
    }

    /** 동기 호출. 백그라운드 스레드에서만 부른다 (단위 테스트는 직접 부른다). */
    <T> TeamDbResult<T> invoke(String function, ParamsBuilder params, Parser<T> parser) {
        String body;
        try {
            body = params.fill(new JSONObject()).toString();
        } catch (JSONException | RuntimeException e) {
            return TeamDbResult.failure(TeamDbErrorCode.INVALID_INPUT, "요청을 만들 수 없습니다: " + e.getMessage(), false);
        }

        HttpTransport.Response response;
        try {
            response = transport.send("POST", rpcBaseUrl + function, headers(), body);
        } catch (IOException e) {
            return TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE, "DB에 연결할 수 없습니다: " + e.getMessage(), true);
        }

        if (response.status >= 200 && response.status < 300) {
            try {
                return TeamDbResult.success(parser.parse(new JSONObject(response.body)));
            } catch (JSONException | RuntimeException e) {
                return TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE,
                        "응답을 해석할 수 없습니다: " + e.getMessage(), false);
            }
        }
        return TeamDbResult.failure(toError(response));
    }

    /** HTTP 오류 응답 → 계약서 오류 코드 */
    static TeamDbError toError(HttpTransport.Response response) {
        String message = "";
        String details = "";
        try {
            JSONObject json = new JSONObject(response.body);
            message = json.optString("message", "");
            details = json.isNull("details") ? "" : json.optString("details", "");
        } catch (JSONException ignored) {
            // 본문이 JSON 이 아니면 상태 코드로만 판단
        }

        for (TeamDbErrorCode code : TeamDbErrorCode.values()) {
            if (code.name().equals(message)) {
                return new TeamDbError(code, details.isEmpty() ? message : details, false);
            }
        }
        if (response.status >= 500 || response.status == 408) {
            return new TeamDbError(TeamDbErrorCode.DB_UNAVAILABLE, "DB 서버 오류 (" + response.status + ") " + message, true);
        }
        return new TeamDbError(TeamDbErrorCode.INVALID_INPUT, "요청 오류 (" + response.status + ") " + message, false);
    }

    private Map<String, String> headers() {
        Map<String, String> headers = new HashMap<>();
        headers.put("apikey", apiKey);
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Accept", "application/json");
        return headers;
    }

    /** 콜백을 Android 메인 스레드에서 실행 */
    private static final class MainThreadExecutor implements Executor {
        private final Handler handler = new Handler(Looper.getMainLooper());

        @Override
        public void execute(Runnable command) {
            handler.post(command);
        }
    }
}
