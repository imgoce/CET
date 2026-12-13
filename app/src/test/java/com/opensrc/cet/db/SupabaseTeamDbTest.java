package com.opensrc.cet.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.FeedResult;
import com.opensrc.cet.data.FeedbackInput;
import com.opensrc.cet.data.FeedbackResult;
import com.opensrc.cet.data.FeedbackSlots;
import com.opensrc.cet.data.FieldQuests;
import com.opensrc.cet.data.FeedbackBoard;
import com.opensrc.cet.data.QuestPrompt;
import com.opensrc.cet.data.FeltHumidity;
import com.opensrc.cet.data.FeltTemp;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.GrantReason;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PetStage;
import com.opensrc.cet.data.PublicRoute;
import com.opensrc.cet.data.SiteEnvironment;
import com.opensrc.cet.data.UserState;
import com.opensrc.cet.net.HttpTransport;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

/** 미리 정한 응답으로 요청 형식·응답 해석·오류 코드 변환을 확인한다 (인터넷 불필요). */
public class SupabaseTeamDbTest {

    /** 마지막 요청을 기록하고 정해진 응답을 돌려주는 가짜 통로 */
    private static final class FakeTransport implements HttpTransport {
        String url;
        String body;
        Map<String, String> headers;
        String method;
        byte[] bytes;
        Response response;
        IOException failure;

        @Override
        public Response sendBytes(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            this.method = method;
            this.bytes = body;
            return send(method, url, headers, null);
        }

        @Override
        public Response send(String method, String url, Map<String, String> headers, String body) throws IOException {
            this.url = url;
            this.body = body;
            this.headers = headers;
            if (failure != null) throw failure;
            return response;
        }
    }

    private final FakeTransport http = new FakeTransport();

    private SupabaseTeamDb db(boolean testMode) {
        return new SupabaseTeamDb("https://example.supabase.co/", "sb_publishable_test", testMode, http,
                Runnable::run, Runnable::run);
    }

    /** 콜백 결과를 받아 돌려준다 (가짜 스레드라 즉시 실행된다) */
    private static <D> TeamDbResult<D> await(java.util.function.Consumer<TeamDb.Callback<D>> call) {
        java.util.List<TeamDbResult<D>> box = new java.util.ArrayList<>();
        call.accept(box::add);
        return box.get(0);
    }

    @Test
    public void registerUser_요청형식과_UserState_해석() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"pet\": {\"level\": 1, \"stage\": \"EGG\", \"progress\": 0,"
                + " \"drawCount\": 0, \"foodBalance\": 0, \"nextDrawCost\": 50, \"ownedCostumes\": [],"
                + " \"equippedCostume\": null}, \"userId\": \"b64d28cf-c21e-4c63-8d21-28321a9b9e33\","
                + " \"nickname\": \"t27630\", \"normalTotal\": 0, \"shadowTotal\": 0, \"normalRemainder\": 0,"
                + " \"shadowRemainder\": 0}");
        UUID requestId = UUID.randomUUID();

        TeamDbResult<UserState> r = await(cb -> db(false).registerUser(requestId, "우왕이", cb));

        assertEquals("https://example.supabase.co/rest/v1/rpc/register_user", http.url);
        assertEquals("sb_publishable_test", http.headers.get("apikey"));
        JSONObject sent = new JSONObject(http.body);
        assertEquals(requestId.toString(), sent.getString("p_request_id"));
        assertEquals("우왕이", sent.getString("p_nickname"));

        assertTrue(r.ok);
        assertEquals("t27630", r.data.nickname);
        assertEquals(PetStage.EGG, r.data.pet.stage);
        assertEquals(50, r.data.pet.nextDrawCost);
        assertNull(r.data.pet.equippedCostume);
        assertTrue(r.data.pet.ownedCostumes.isEmpty());
    }

    @Test
    public void 계약서_오류코드는_그대로_변환_재시도불가() {
        http.response = new HttpTransport.Response(409, "{\"code\":\"PT409\",\"details\":\"이미 사용 중인 닉네임입니다\","
                + "\"hint\":null,\"message\":\"NICKNAME_TAKEN\"}");
        TeamDbResult<UserState> r = await(cb -> db(false).registerUser(UUID.randomUUID(), "dup", cb));

        assertFalse(r.ok);
        assertEquals(TeamDbErrorCode.NICKNAME_TAKEN, r.error.code);
        assertEquals("이미 사용 중인 닉네임입니다", r.error.message);
        assertFalse(r.error.retryable);
    }

    @Test
    public void DAILY_LIMIT_429도_계약서_코드로() {
        http.response = new HttpTransport.Response(429, "{\"message\":\"DAILY_LIMIT\",\"details\":\"x\"}");
        assertEquals(TeamDbErrorCode.DAILY_LIMIT, SupabaseTeamDb.toError(http.response).code);
    }

    @Test
    public void 네트워크_실패는_DB_UNAVAILABLE_재시도가능() {
        http.failure = new IOException("timeout");
        TeamDbResult<UserState> r = await(cb -> db(false).getUserState(UUID.randomUUID(), cb));

        assertFalse(r.ok);
        assertEquals(TeamDbErrorCode.DB_UNAVAILABLE, r.error.code);
        assertTrue(r.error.retryable);
    }

    @Test
    public void 서버_5xx는_DB_UNAVAILABLE_재시도가능() {
        TeamDbError e = SupabaseTeamDb.toError(new HttpTransport.Response(503, "Service Unavailable"));
        assertEquals(TeamDbErrorCode.DB_UNAVAILABLE, e.code);
        assertTrue(e.retryable);
    }

    @Test
    public void commitCollection_테스트모드와_요청JSON() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"grants\": [{\"food\": 2, \"reason\": \"FIRST_SENSOR_DAY\"}],"
                + " \"credited\": true, \"replayed\": false, \"foodBalance\": 2, \"collectionId\":"
                + " \"10000000-0000-4000-8000-000000000003\", \"isShadowBefore\": true, \"normalRemainder\": 0,"
                + " \"shadowRemainder\": 1, \"measurementAdded\": true}");
        Measurement m = new Measurement(31, "B8:27:EB:D3:40:06",
                Instant.parse("2026-11-23T03:00:00Z"), Instant.parse("2026-11-23T03:00:03Z"),
                -53, null, null, null, 715, 2, 200);
        CollectionInput in = new CollectionInput(
                UUID.fromString("10000000-0000-4000-8000-000000000003"),
                UUID.fromString("10000000-0000-4000-8000-000000000001"),
                UUID.fromString("10000000-0000-4000-8000-000000000004"),
                Instant.parse("2026-11-23T03:00:00Z"), 31, m, PublicRoute.TEMP_UNAVAILABLE, null);

        TeamDbResult<CollectionResult> r = await(cb -> db(true).commitCollection(in, cb));

        JSONObject sent = new JSONObject(http.body);
        assertTrue(sent.getBoolean("p_test"));
        JSONObject input = sent.getJSONObject("p_input");
        assertEquals("TEMP_UNAVAILABLE", input.getString("publicRoute"));
        assertTrue(input.isNull("publicId"));
        assertTrue(input.getJSONObject("measurement").isNull("temperatureC"));
        assertEquals(715, input.getJSONObject("measurement").getInt("eco2Ppm"));
        assertEquals("2026-11-23T03:00:03Z", input.getJSONObject("measurement").getString("collectedAt"));

        assertTrue(r.ok);
        assertTrue(r.data.credited);
        assertTrue(r.data.isShadowBefore);
        assertEquals(GrantReason.FIRST_SENSOR_DAY, r.data.grants.get(0).reason);
        assertEquals(2, r.data.grants.get(0).food);
        assertEquals(1, r.data.shadowRemainder);
    }

    @Test
    public void 시각은_Z와_플러스0000_형식을_모두_읽는다() {
        assertEquals(Instant.parse("2026-11-25T03:00:00Z"), TeamDbJson.instant("2026-11-25T03:00:00+00:00"));
        assertEquals(Instant.parse("2026-11-25T02:14:06.374415Z"), TeamDbJson.instant("2026-11-25T02:14:06.374415+00:00"));
        assertEquals(Instant.parse("2026-11-25T03:00:00Z"), TeamDbJson.instant("2026-11-25T03:00:00Z"));
    }

    @Test
    public void siteEnvironment_없는값은_null() {
        http.response = new HttpTransport.Response(200, "{\"eco2Ppm\": 715, \"sensorNo\": 31, \"siteName\": \"sensor 31\","
                + " \"humidityRh\": null, \"temperatureC\": null, \"eco2MeasuredAt\": \"2026-11-25T03:00:20+00:00\","
                + " \"tempMeasuredAt\": null, \"humidityMeasuredAt\": null}");
        TeamDbResult<SiteEnvironment> r = await(cb -> db(false).getSiteEnvironment(31, cb));

        assertTrue(r.ok);
        assertNull(r.data.temperatureC);
        assertNull(r.data.tempMeasuredAt);
        assertEquals(Integer.valueOf(715), r.data.eco2Ppm);
        assertEquals(Instant.parse("2026-11-25T03:00:20Z"), r.data.eco2MeasuredAt);
        assertNull(r.data.co2Ppm);
        assertNull(r.data.aqi);
        assertNull(r.data.tvocPpb);
        assertNull(r.data.lastObservedAt);
    }

    @Test
    public void siteEnvironment_상세_관측값을_읽는다() {
        http.response = new HttpTransport.Response(200, "{\"sensorNo\":7,\"siteName\":\"sensor 07\","
                + "\"humidityRh\":70,\"aqi\":0,\"tvocPpb\":200,\"eco2Ppm\":715,"
                + "\"lastObservedAt\":\"2026-12-11T03:49:00Z\"}");
        TeamDbResult<SiteEnvironment> course = await(cb -> db(false).getSiteEnvironment(7, cb));
        assertTrue(course.ok);
        assertEquals(Double.valueOf(70), course.data.humidityRh);
        assertEquals(Integer.valueOf(0), course.data.aqi);
        assertEquals(Integer.valueOf(200), course.data.tvocPpb);
        assertEquals(Integer.valueOf(715), course.data.eco2Ppm);
        assertEquals(Instant.parse("2026-12-11T03:49:00Z"), course.data.lastObservedAt);

        http.response = new HttpTransport.Response(200, "{\"sensorNo\":1,\"siteName\":\"sensor 01\",\"co2Ppm\":810}");
        TeamDbResult<SiteEnvironment> lab = await(cb -> db(false).getSiteEnvironment(1, cb));
        assertTrue(lab.ok);
        assertEquals(Integer.valueOf(810), lab.data.co2Ppm);
        assertNull(lab.data.eco2Ppm);
    }

    @Test
    public void feedPet_진화결과() {
        http.response = new HttpTransport.Response(200, "{\"pet\": {\"level\": 16, \"stage\": \"ADULT\", \"progress\": 0,"
                + " \"drawCount\": 0, \"foodBalance\": 199, \"nextDrawCost\": 50, \"ownedCostumes\": [],"
                + " \"equippedCostume\": null}, \"evolved\": true, \"replayed\": false, \"leveledUp\": true}");
        TeamDbResult<FeedResult> r = await(cb -> db(false).feedPet(UUID.randomUUID(), UUID.randomUUID(), cb));

        assertTrue(r.ok);
        assertTrue(r.data.evolved);
        assertEquals(PetStage.ADULT, r.data.pet.stage);
        assertEquals(199, r.data.pet.foodBalance);
    }

    @Test
    public void equipCostume_null이면_벗기기로_보낸다() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"pet\": {\"level\": 16, \"stage\": \"ADULT\", \"progress\": 0,"
                + " \"drawCount\": 1, \"foodBalance\": 1, \"nextDrawCost\": 51, \"ownedCostumes\": [\"STAR\"],"
                + " \"equippedCostume\": null}, \"replayed\": false}");
        TeamDbResult<com.opensrc.cet.data.EquipResult> r =
                await(cb -> db(false).equipCostume(UUID.randomUUID(), UUID.randomUUID(), null, cb));

        assertTrue(r.ok);

        assertTrue(new JSONObject(http.body).isNull("p_costume"));
    }

    @Test
    public void drawCostume_등급과_성급을_읽는다() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"pet\": {\"level\": 16, \"stage\": \"ADULT\", \"progress\": 0,"
                + " \"drawCount\": 2, \"foodBalance\": 26, \"nextDrawCost\": 30, \"ownedCostumes\": [\"STAR\", \"SPROUT\"],"
                + " \"costumeStars\": {\"STAR\": 1}, \"equippedCostume\": \"STAR\"},"
                + " \"drawnCostume\": \"STAR\", \"rarity\": \"SSR\", \"starsAfter\": 1, \"spentFood\": 30, \"replayed\": false}");
        TeamDbResult<com.opensrc.cet.data.DrawResult> r =
                await(cb -> db(false).drawCostume(UUID.randomUUID(), UUID.randomUUID(), cb));

        assertTrue(r.ok);
        assertEquals("SSR", r.data.rarity);
        assertEquals(1, r.data.starsAfter);
        assertEquals(30, r.data.pet.nextDrawCost);
        assertEquals(1, r.data.pet.stars("STAR"));
        assertEquals(0, r.data.pet.stars("SPROUT")); // 성급 기록이 없으면 0성
    }

    @Test
    public void drawCostumeBundle_서버의_결과_순서를_유지한다() throws Exception {
        org.json.JSONArray drops = new org.json.JSONArray();
        for (int i = 0; i < 11; i++) {
            drops.put(new JSONObject().put("drawnCostume", i == 10 ? "CHEF" : "STAR")
                    .put("rarity", i == 10 ? "R" : "SSR").put("starsAfter", i == 10 ? 0 : 1));
        }
        JSONObject pet = new JSONObject("{\"level\":16,\"stage\":\"ADULT\",\"progress\":0,"
                + "\"drawCount\":11,\"foodBalance\":72,\"nextDrawCost\":30,\"ownedCostumes\":[\"STAR\",\"CHEF\"]}");
        http.response = new HttpTransport.Response(200, new JSONObject().put("pet", pet)
                .put("draws", drops).put("spentFood", 300).put("replayed", true).toString());

        UUID request = UUID.randomUUID();
        TeamDbResult<com.opensrc.cet.data.DrawResult> r =
                await(cb -> db(false).drawCostumeBundle(UUID.randomUUID(), request, cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/draw_costume_bundle"));
        assertEquals(request.toString(), new JSONObject(http.body).getString("p_request_id"));
        assertTrue(r.ok);
        assertEquals(300, r.data.spentFood);
        assertEquals(72, r.data.pet.foodBalance);
        assertEquals(11, r.data.drops.size());
        assertEquals("STAR", r.data.drops.get(0).costume);
        assertEquals("CHEF", r.data.drops.get(10).costume);
        assertTrue(r.data.replayed);
    }

    @Test
    public void feedbackFeed_필터와_다음_페이지를_요청하고_수집일별_전체_건수를_읽는다() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"hasMore\":true,"
                + "\"dayCounts\":{\"2026-12-11\":37},\"posts\":[{"
                + "\"sensorNo\":7,\"siteName\":\"sensor 07\",\"collectionDate\":\"2026-12-11\","
                + "\"slotStartHour\":0,\"submittedAt\":\"2026-12-10T16:00:00Z\","
                + "\"feedbackId\":\"10000000-0000-4000-8000-000000000005\","
                + "\"evidenceCount\":1,\"feltTemp\":\"OK\",\"feltHumidity\":\"HUMID\","
                + "\"issues\":[\"NO_SEAT\"],\"memo\":\"쉼터가 부족해요\",\"photoKey\":\"example/photo.jpg\"}]}");
        TeamDbResult<com.opensrc.cet.data.FeedbackFeed> first =
                await(cb -> db(false).getFeedbackFeed(null, null, null, false, null, cb));
        JSONObject initial = new JSONObject(http.body);
        assertTrue(initial.isNull("p_sensor_no"));
        assertTrue(initial.isNull("p_slot_start_hour"));
        assertTrue(initial.isNull("p_issue"));
        assertTrue(initial.isNull("p_after_id"));
        assertTrue(http.url.endsWith("/rest/v1/rpc/get_feedback_feed_v2"));
        assertTrue(first.ok);
        assertTrue(first.data.hasMore);
        assertEquals(Long.valueOf(37), first.data.dayCounts.get(LocalDate.of(2026, 12, 11)));
        com.opensrc.cet.data.FeedbackFeed.Entry last = first.data.posts.get(0);
        assertTrue(last.post.photoUrl.endsWith("/example/photo.jpg"));

        await((TeamDb.Callback<com.opensrc.cet.data.FeedbackFeed> cb) ->
                db(false).getFeedbackFeed(7, 0, Issue.NO_SEAT, true, last, cb));
        JSONObject next = new JSONObject(http.body);
        assertEquals(7, next.getInt("p_sensor_no"));
        assertEquals(0, next.getInt("p_slot_start_hour"));
        assertEquals("NO_SEAT", next.getString("p_issue"));
        assertTrue(next.getBoolean("p_ascending"));
        assertEquals("2026-12-11", next.getString("p_after_date"));
        assertEquals(0, next.getInt("p_after_hour"));
        assertEquals(last.post.feedbackId.toString(), next.getString("p_after_id"));
    }

    // ── v1.5.1-r3 §09·§12 피드백 ──────────────────────────────────

    @Test
    public void submitFeedback_계약서_예시_요청과_응답() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"feedbackId\":\"10000000-0000-4000-8000-000000000005\","
                + " \"sensorNo\":1,\"collectionDate\":\"2026-12-06\",\"slotStartHour\":12,"
                + " \"submittedAt\":\"2026-12-06T09:00:00Z\",\"evidenceCount\":35,\"todayCount\":1,"
                + " \"awardedFood\":12,\"dailyFeedbackFoodGranted\":12,\"responseBefore\":9,\"responseAfter\":10,"
                + " \"grants\":[{\"reason\":\"FEEDBACK\",\"food\":12}],\"foodBalance\":20,\"replayed\":false}");
        FeedbackInput in = new FeedbackInput(
                UUID.fromString("10000000-0000-4000-8000-000000000005"),
                UUID.fromString("10000000-0000-4000-8000-000000000001"),
                1, LocalDate.parse("2026-12-06"), 12, FeltTemp.HOT, FeltHumidity.OK,
                Collections.singletonList(Issue.NO_SHADE), "오후에 그늘에서 쉴 곳이 부족했어요.");

        TeamDbResult<FeedbackResult> r = await(cb -> db(false).submitFeedback(in, cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/submit_feedback"));
        JSONObject sent = new JSONObject(http.body).getJSONObject("p_input");
        assertEquals(1, sent.getInt("sensorNo"));
        assertEquals("2026-12-06", sent.getString("collectionDate"));
        assertEquals(12, sent.getInt("slotStartHour"));
        assertFalse(sent.has("collectionId"));
        assertEquals("NO_SHADE", sent.getJSONArray("issues").getString(0));

        assertTrue(r.ok);
        assertEquals(35, r.data.evidenceCount);
        assertEquals(12, r.data.awardedFood);
        assertEquals(12, r.data.dailyFeedbackFoodGranted);
        assertEquals(9, r.data.responseBefore);
        assertEquals(10, r.data.responseAfter);
        assertEquals(LocalDate.parse("2026-12-06"), r.data.collectionDate);
        assertEquals(GrantReason.FEEDBACK, r.data.grants.get(0).reason);
        assertEquals(20, r.data.foodBalance);
    }

    @Test
    public void submitFeedback_지급0개면_grants가_비어있다() {
        http.response = new HttpTransport.Response(200, "{\"feedbackId\":\"10000000-0000-4000-8000-000000000006\","
                + " \"sensorNo\":2,\"collectionDate\":\"2026-12-06\",\"slotStartHour\":15,"
                + " \"submittedAt\":\"2026-12-06T07:00:00.123+00:00\",\"evidenceCount\":30,\"todayCount\":6,"
                + " \"awardedFood\":0,\"dailyFeedbackFoodGranted\":60,\"responseBefore\":3,\"responseAfter\":4,"
                + " \"grants\":[],\"foodBalance\":100,\"replayed\":true}");
        FeedbackInput in = new FeedbackInput(UUID.randomUUID(), UUID.randomUUID(), 2, LocalDate.parse("2026-12-06"),
                15, FeltTemp.OK, FeltHumidity.OK, Collections.singletonList(Issue.NONE), null);

        TeamDbResult<FeedbackResult> r = await(cb -> db(false).submitFeedback(in, cb));

        assertTrue(r.ok);
        assertEquals(0, r.data.awardedFood);
        assertTrue(r.data.grants.isEmpty());
        assertTrue(r.data.replayed);
    }

    @Test
    public void submitFeedback_근거부족은_NOT_ELIGIBLE() {
        http.response = new HttpTransport.Response(403, "{\"code\":\"PT403\",\"message\":\"NOT_ELIGIBLE\","
                + "\"details\":\"근거가 24/30건입니다. 6건 더 수집하면 작성할 수 있습니다\",\"hint\":null}");
        FeedbackInput in = new FeedbackInput(UUID.randomUUID(), UUID.randomUUID(), 1, LocalDate.parse("2026-12-06"),
                12, FeltTemp.HOT, FeltHumidity.OK, Collections.singletonList(Issue.NO_SHADE), null);

        TeamDbResult<FeedbackResult> r = await(cb -> db(false).submitFeedback(in, cb));

        assertFalse(r.ok);
        assertEquals(TeamDbErrorCode.NOT_ELIGIBLE, r.error.code);
    }

    @Test
    public void getFeedbackSlots_요청과_응답() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"collectionDate\":\"2026-12-06\",\"slots\":["
                + "{\"slotStartHour\":12,\"evidenceCount\":24,\"alreadySubmitted\":false,\"canSubmit\":false,\"previewFood\":0},"
                + "{\"slotStartHour\":15,\"evidenceCount\":35,\"alreadySubmitted\":false,\"canSubmit\":true,\"previewFood\":12}]}");
        UUID user = UUID.fromString("10000000-0000-4000-8000-000000000001");

        TeamDbResult<FeedbackSlots> r = await(cb -> db(false).getFeedbackSlots(user, 1, cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/get_feedback_slots"));
        JSONObject sent = new JSONObject(http.body);
        assertEquals(user.toString(), sent.getString("p_user_id"));
        assertEquals(1, sent.getInt("p_sensor_no"));

        assertTrue(r.ok);
        assertEquals(LocalDate.parse("2026-12-06"), r.data.collectionDate);
        assertEquals(2, r.data.slots.size());
        assertEquals(24, r.data.slots.get(0).evidenceCount);
        assertFalse(r.data.slots.get(0).canSubmit);
        assertTrue(r.data.slots.get(1).canSubmit);
        assertEquals(12, r.data.slots.get(1).previewFood);
    }

    @Test
    public void getFeedbackBoard_요청과_수집일별_글_분석입력() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"asOfDate\":\"2026-12-06\",\"siteName\":\"sensor 01\","
                + "\"days\":[{\"collectionDate\":\"2026-12-06\",\"posts\":["
                + "{\"feedbackId\":\"10000000-0000-4000-8000-000000000007\",\"submittedAt\":\"2026-12-06T09:00:00+00:00\","
                + "\"evidenceCount\":35,\"feltTemp\":\"HOT\",\"feltHumidity\":\"OK\",\"issues\":[\"NO_SHADE\"],\"memo\":null},"
                + "{\"feedbackId\":\"10000000-0000-4000-8000-000000000006\",\"submittedAt\":\"2026-12-06T08:30:00+00:00\","
                + "\"evidenceCount\":31,\"feltTemp\":\"OK\",\"feltHumidity\":\"OK\",\"issues\":[\"NONE\"],\"memo\":\"좋아요\"}]}],"
                + "\"analysis\":{\"samples\":[{\"sensorNo\":1,\"measuredAt\":\"2026-12-06T04:00:00+00:00\",\"temperatureC\":28.0,\"humidityRh\":null}],"
                + "\"feedbacks\":[{\"feedbackId\":\"10000000-0000-4000-8000-000000000007\",\"sensorNo\":1,\"collectionDate\":\"2026-12-06\","
                + "\"slotStartHour\":12,\"feltTemp\":\"HOT\",\"feltHumidity\":\"OK\",\"issues\":[\"NO_SHADE\"]},"
                + "{\"feedbackId\":\"10000000-0000-4000-8000-000000000006\",\"sensorNo\":1,\"collectionDate\":\"2026-12-06\","
                + "\"slotStartHour\":12,\"feltTemp\":\"OK\",\"feltHumidity\":\"OK\",\"issues\":[\"NONE\"]}],"
                + "\"responseCounts\":[{\"sensorNo\":1,\"slotStartHour\":12,\"responseN\":2,\"needsFeedback\":true}]}}");

        TeamDbResult<FeedbackBoard> r = await(cb -> db(false).getFeedbackBoard(1, 12, null, cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/get_feedback_board"));
        JSONObject sent = new JSONObject(http.body);
        assertEquals(1, sent.getInt("p_sensor_no"));
        assertEquals(12, sent.getInt("p_slot_start_hour"));
        assertTrue(sent.isNull("p_collection_date"));

        assertTrue(r.ok);
        assertEquals("sensor 01", r.data.siteName);
        assertEquals(1, r.data.days.size());
        assertEquals(2, r.data.days.get(0).posts.size());
        assertEquals(35, r.data.days.get(0).posts.get(0).evidenceCount);   // 18:00 글이 17:30 글 위
        assertEquals(null, r.data.days.get(0).posts.get(0).memo);
        assertEquals("좋아요", r.data.days.get(0).posts.get(1).memo);
        assertEquals(2, r.data.analysis.responseCounts.get(0).responseN);
        // summary: ⑤ 집계로 1번 센서 12~15시 한 칸 (응답 2건 중 불편 1건, 온도 중앙값 28.0)
        assertEquals(1, r.data.summary.sensorNo);
        assertEquals(12, r.data.summary.slotStartHour);
        assertEquals(2, r.data.summary.responseN);
        assertEquals(1, r.data.summary.uncomfortableN);
        assertEquals(28.0, r.data.summary.tempMedian, 1e-9);
    }

    @Test
    public void getFieldQuests_응답_10건_미만만_의뢰() {
        http.response = new HttpTransport.Response(200, "{\"asOfDate\":\"2026-12-06\",\"responseCounts\":["
                + "{\"sensorNo\":1,\"slotStartHour\":9,\"responseN\":0,\"needsFeedback\":true},"
                + "{\"sensorNo\":1,\"slotStartHour\":12,\"responseN\":9,\"needsFeedback\":true},"
                + "{\"sensorNo\":1,\"slotStartHour\":15,\"responseN\":10,\"needsFeedback\":false},"
                + "{\"sensorNo\":2,\"slotStartHour\":18,\"responseN\":2,\"needsFeedback\":true}]}");

        TeamDbResult<FieldQuests> r = await(cb -> db(false).getFieldQuests(cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/get_field_quests"));
        assertTrue(r.ok);
        assertEquals(LocalDate.parse("2026-12-06"), r.data.asOfDate);
        assertEquals(3, r.data.quests.size());
        assertEquals(12, r.data.quests.get(1).slotStartHour);
        assertEquals(9, r.data.quests.get(1).responseN);   // 10건이 된 15시는 빠진다
        assertEquals(2, r.data.quests.get(2).sensorNo);
    }

    @Test
    public void claimQuestPrompt_요청과_응답() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"show\":true,\"responseN\":2}");
        UUID user = UUID.fromString("10000000-0000-4000-8000-000000000001");

        TeamDbResult<QuestPrompt> r = await(cb -> db(false).claimQuestPrompt(
                user, LocalDate.parse("2026-12-06"), 7, 12, cb));

        assertTrue(http.url.endsWith("/rest/v1/rpc/claim_quest_prompt"));
        JSONObject sent = new JSONObject(http.body);
        assertEquals(user.toString(), sent.getString("p_user_id"));
        assertEquals("2026-12-06", sent.getString("p_collection_date"));
        assertEquals(7, sent.getInt("p_sensor_no"));
        assertEquals(12, sent.getInt("p_slot_start_hour"));
        assertTrue(r.ok);
        assertTrue(r.data.show);
        assertEquals(2, r.data.responseN);
    }

    @Test
    public void getAnalysisInputs_responseCounts와_수집일_시간대() {
        http.response = new HttpTransport.Response(200, "{\"samples\":[],"
                + "\"feedbacks\":[{\"feedbackId\":\"10000000-0000-4000-8000-000000000005\",\"sensorNo\":1,"
                + "\"collectionDate\":\"2026-12-06\",\"slotStartHour\":12,\"feltTemp\":\"HOT\","
                + "\"feltHumidity\":\"OK\",\"issues\":[\"NO_SHADE\"]}],"
                + "\"responseCounts\":[{\"sensorNo\":1,\"slotStartHour\":9,\"responseN\":0,\"needsFeedback\":true},"
                + "{\"sensorNo\":1,\"slotStartHour\":12,\"responseN\":10,\"needsFeedback\":false}]}");

        TeamDbResult<AnalysisInputs> r = await(cb -> db(false).getAnalysisInputs(LocalDate.parse("2026-12-06"), cb));

        assertTrue(r.ok);
        assertEquals(LocalDate.parse("2026-12-06"), r.data.feedbacks.get(0).collectionDate);
        assertEquals(12, r.data.feedbacks.get(0).slotStartHour);
        assertEquals(2, r.data.responseCounts.size());
        assertTrue(r.data.responseCounts.get(0).needsFeedback);
        assertEquals(10, r.data.responseCounts.get(1).responseN);
        assertFalse(r.data.responseCounts.get(1).needsFeedback);
    }

    // ── r4: 8개 시간대 · 근거 1건 · 사진 한 장 ──────────────────────────────

    @Test
    public void r4_사진_업로드는_사용자_피드백UUID_키로_덮어쓰기_허용() {
        http.response = new HttpTransport.Response(200, "{\"Key\":\"feedback-photos/x\"}");
        UUID user = UUID.fromString("10000000-0000-4000-8000-000000000001");
        UUID feedback = UUID.fromString("10000000-0000-4000-8000-000000000009");
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};

        TeamDbResult<String> r = await(cb -> db(false).uploadFeedbackPhoto(user, feedback, jpeg, cb));

        assertTrue(r.ok);
        assertEquals(user + "/" + feedback + ".jpg", r.data);
        assertEquals("https://example.supabase.co/storage/v1/object/feedback-photos/" + r.data, http.url);
        assertEquals("POST", http.method);
        assertEquals("image/jpeg", http.headers.get("Content-Type"));
        assertEquals("true", http.headers.get("x-upsert"));
        assertEquals("sb_publishable_test", http.headers.get("apikey"));
        assertEquals(4, http.bytes.length);
    }

    @Test
    public void r4_사진_업로드_실패는_재시도_가능_여부를_알려준다() {
        http.failure = new IOException("offline");
        TeamDbResult<String> offline = await(cb -> db(false).uploadFeedbackPhoto(UUID.randomUUID(), UUID.randomUUID(),
                new byte[] {1}, cb));
        assertFalse(offline.ok);
        assertEquals(TeamDbErrorCode.DB_UNAVAILABLE, offline.error.code);
        assertTrue(offline.error.retryable);

        http.failure = null;
        http.response = new HttpTransport.Response(403, "{\"message\":\"new row violates row-level security policy\"}");
        TeamDbResult<String> denied = await(cb -> db(false).uploadFeedbackPhoto(UUID.randomUUID(), UUID.randomUUID(),
                new byte[] {1}, cb));
        assertFalse(denied.ok);
        assertEquals(TeamDbErrorCode.INVALID_INPUT, denied.error.code);
        assertFalse(denied.error.retryable);
    }

    @Test
    public void r4_피드백_요청에_photoKey_와_시간대_0시() throws Exception {
        FeedbackInput in = new FeedbackInput(UUID.randomUUID(), UUID.randomUUID(), 7, LocalDate.parse("2026-12-10"), 0,
                FeltTemp.COLD, FeltHumidity.OK, Collections.singletonList(Issue.NONE), null, "u/f.jpg");
        JSONObject json = TeamDbJson.feedbackInput(in);
        assertEquals(0, json.getInt("slotStartHour"));
        assertEquals("u/f.jpg", json.getString("photoKey"));
        FeedbackInput noPhoto = new FeedbackInput(UUID.randomUUID(), UUID.randomUUID(), 7, LocalDate.parse("2026-12-10"), 21,
                FeltTemp.COLD, FeltHumidity.OK, Collections.singletonList(Issue.NONE), null);
        assertTrue(TeamDbJson.feedbackInput(noPhoto).isNull("photoKey"));
    }

    @Test
    public void r4_시간대_조회는_사진_포함_예상값도_읽는다() {
        http.response = new HttpTransport.Response(200, "{\"collectionDate\":\"2026-12-10\",\"slots\":["
                + "{\"slotStartHour\":0,\"evidenceCount\":1,\"alreadySubmitted\":false,\"canSubmit\":true,"
                + "\"previewFood\":3,\"previewFoodWithPhoto\":5}]}");
        TeamDbResult<FeedbackSlots> r = await(cb -> db(false).getFeedbackSlots(UUID.randomUUID(), 7, cb));
        assertTrue(r.ok);
        assertEquals(0, r.data.slots.get(0).slotStartHour);
        assertEquals(3, r.data.slots.get(0).previewFood(false));
        assertEquals(5, r.data.slots.get(0).previewFood(true));
    }

    @Test
    public void r4_게시판_00시_사진_URL과_8구간_요약() throws Exception {
        http.response = new HttpTransport.Response(200, "{\"asOfDate\":\"2026-12-10\",\"siteName\":\"sensor 07\","
                + "\"days\":[{\"collectionDate\":\"2026-12-10\",\"posts\":["
                + "{\"feedbackId\":\"10000000-0000-4000-8000-000000000007\",\"submittedAt\":\"2026-12-09T15:30:00+00:00\","
                + "\"evidenceCount\":1,\"feltTemp\":\"COLD\",\"feltHumidity\":\"OK\",\"issues\":[\"NONE\"],\"memo\":null,"
                + "\"photoKey\":\"u1/f7.jpg\"},"
                + "{\"feedbackId\":\"10000000-0000-4000-8000-000000000006\",\"submittedAt\":\"2026-12-09T15:10:00+00:00\","
                + "\"evidenceCount\":2,\"feltTemp\":\"OK\",\"feltHumidity\":\"OK\",\"issues\":[\"NONE\"],\"memo\":null,"
                + "\"photoKey\":null}]}],"
                + "\"analysis\":{\"samples\":[],\"feedbacks\":[],"
                + "\"responseCounts\":[{\"sensorNo\":7,\"slotStartHour\":0,\"responseN\":2,\"needsFeedback\":true}]}}");

        TeamDbResult<FeedbackBoard> r = await(cb -> db(false).getFeedbackBoard(7, 0, null, cb));

        assertTrue(r.ok);
        assertEquals(0, new JSONObject(http.body).getInt("p_slot_start_hour"));
        assertEquals("https://example.supabase.co/storage/v1/object/public/feedback-photos/u1/f7.jpg",
                r.data.days.get(0).posts.get(0).photoUrl);
        assertNull(r.data.days.get(0).posts.get(1).photoUrl);
        // "Unknown review slot" 없이 00–03시 요약이 나온다
        assertEquals(7, r.data.summary.sensorNo);
        assertEquals(0, r.data.summary.slotStartHour);
        assertEquals(2, r.data.summary.responseN);
    }
}
