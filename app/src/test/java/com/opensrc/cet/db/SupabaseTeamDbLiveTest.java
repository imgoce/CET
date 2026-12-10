package com.opensrc.cet.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.FeedResult;
import com.opensrc.cet.data.FeedbackInput;
import com.opensrc.cet.data.FeedbackResult;
import com.opensrc.cet.data.FeedbackSlot;
import com.opensrc.cet.data.FeedbackSlots;
import com.opensrc.cet.data.FieldQuests;
import com.opensrc.cet.data.FeedbackBoard;
import com.opensrc.cet.data.BoardPost;
import com.opensrc.cet.data.Quest;
import com.opensrc.cet.data.QuestPrompt;
import com.opensrc.cet.data.FeltHumidity;
import com.opensrc.cet.data.FeltTemp;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;
import com.opensrc.cet.data.Ranking;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.data.SiteEnvironment;
import com.opensrc.cet.data.UserState;
import com.opensrc.cet.net.HttpUrlConnectionTransport;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.UUID;

/**
 * 실제 Supabase 에 연결해 계약서 §13 "첫 공동 시연" 흐름을 확인한다.
 * 환경 변수 SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY 가 있을 때만 실행된다 (없으면 건너뜀).
 * 테스트 사용자(닉네임 j로 시작)가 운영 DB 에 생기므로 dev_reset.sql 로 정리한다.
 */
public class SupabaseTeamDbLiveTest {

    private static <T> T ok(TeamDbResult<T> r) {
        assertTrue("실패: " + r.error, r.ok);
        return r.data;
    }

    @Test
    public void 첫_공동_시연_흐름() {
        String url = System.getenv("SUPABASE_URL");
        String key = System.getenv("SUPABASE_PUBLISHABLE_KEY");
        assumeTrue("SUPABASE_URL/SUPABASE_PUBLISHABLE_KEY 없음 → 건너뜀", url != null && key != null);

        SupabaseTeamDb db = new SupabaseTeamDb(url, key, false, new HttpUrlConnectionTransport(),
                Runnable::run, Runnable::run);

        // 1. 신규 닉네임
        String nickname = "j" + (100000 + new java.util.Random().nextInt(900000));
        UserState user = ok(db.invoke("register_user", p -> p
                .put("p_request_id", UUID.randomUUID().toString()).put("p_nickname", nickname), TeamDbJson::userState));
        assertEquals(0, user.pet.foodBalance);

        // 2. 한 일반 센서에서 같은 KST 3시간대(12~15시)에 30개 구간을 인정받는다 → 첫 5 + 5회 보상 6×3 = 23 (r6.2)
        //    commit_collection 은 수집 시각을 현재와 비교하지 않으므로 아무 때나 실행할 수 있다.
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        Instant base = today.atTime(12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant()
                .plusSeconds(60L * new java.util.Random().nextInt(150));
        CollectionInput firstInput = null;
        CollectionResult last = null;
        for (int k = 0; k < 30; k++) {
            Instant start = base.plusSeconds(10L * k);
            Measurement m = new Measurement(20, "B8:27:EB:00:00:20", start, start.plusSeconds(2),
                    -60, 21.5, null, 700, null, null, null);
            CollectionInput in = new CollectionInput(UUID.randomUUID(), user.userId, UUID.randomUUID(), start,
                    20, m, PublicRoute.UPLOADED, 1000L + k);
            if (k == 0) firstInput = in;
            last = ok(db.invoke("commit_collection", p -> p
                    .put("p_input", TeamDbJson.collectionInput(in)).put("p_test", false), TeamDbJson::collectionResult));
            assumeTrue("sensor 20 이 지금 음영지역이라 시연 숫자가 달라짐 → 건너뜀", !last.isShadowBefore);
            assertTrue("구간 " + k + " 기여 인정", last.credited);
        }
        assertEquals(23, last.foodBalance);

        // 3. 같은 수집 재전송 → 그대로 23
        final CollectionInput again = firstInput;
        CollectionResult replay = ok(db.invoke("commit_collection", p -> p
                .put("p_input", TeamDbJson.collectionInput(again)).put("p_test", false), TeamDbJson::collectionResult));
        assertTrue(replay.replayed);

        // 4. 시간대 조회 → 12시대 근거 30건, 제출 가능, 예상 20개(사진 30개)
        FeedbackSlots slots = ok(db.invoke("get_feedback_slots", p -> p
                .put("p_user_id", user.userId.toString()).put("p_sensor_no", 20), TeamDbJson::feedbackSlots));
        assertEquals(today, slots.collectionDate);
        FeedbackSlot noon = slots.slots.get(0);
        assertEquals(12, noon.slotStartHour);
        assertEquals(30, noon.evidenceCount);
        assertTrue(noon.canSubmit);
        assertEquals(20, noon.previewFood);
        assertEquals(30, noon.previewFoodWithPhoto);   // r6.2: 사진 한 장이면 30

        // 5. 피드백 제출 → 20개, 잔액 43, 응답 수 +1
        FeedbackInput fb = new FeedbackInput(UUID.randomUUID(), user.userId, 20, today, 12,
                FeltTemp.HOT, FeltHumidity.OK, Collections.singletonList(Issue.NO_SHADE), null);
        FeedbackResult feedback = ok(db.invoke("submit_feedback", p -> p
                .put("p_input", TeamDbJson.feedbackInput(fb)), TeamDbJson::feedbackResult));
        assertEquals(30, feedback.evidenceCount);
        assertEquals(20, feedback.awardedFood);
        assertEquals(43, feedback.foodBalance);
        assertEquals(feedback.responseBefore + 1, feedback.responseAfter);

        // 6. 같은 피드백 재전송 → 처음 결과, 같은 묶음에 새 UUID → FEEDBACK_EXISTS
        FeedbackResult fbReplay = ok(db.invoke("submit_feedback", p -> p
                .put("p_input", TeamDbJson.feedbackInput(fb)), TeamDbJson::feedbackResult));
        assertTrue(fbReplay.replayed);
        assertEquals(43, fbReplay.foodBalance);
        FeedbackInput dup = new FeedbackInput(UUID.randomUUID(), user.userId, 20, today, 12,
                FeltTemp.OK, FeltHumidity.OK, Collections.singletonList(Issue.NONE), null);
        TeamDbResult<FeedbackResult> exists = db.invoke("submit_feedback", p -> p
                .put("p_input", TeamDbJson.feedbackInput(dup)), TeamDbJson::feedbackResult);
        assertEquals(TeamDbErrorCode.FEEDBACK_EXISTS, exists.error.code);

        // 7. 다른 폰에서 같은 닉네임으로 접속 → 43
        UserState other = ok(db.invoke("login_by_nickname", p -> p.put("p_nickname", nickname), TeamDbJson::userState));
        assertEquals(user.userId, other.userId);
        assertEquals(43, other.pet.foodBalance);

        // 8. 먹이 주기, 랭킹, 조회
        FeedResult feed = ok(db.invoke("feed_pet", p -> p.put("p_user_id", user.userId.toString())
                .put("p_request_id", UUID.randomUUID().toString()), TeamDbJson::feedResult));
        assertEquals(42, feed.pet.foodBalance);

        // 8-1. 사진 글: 15시대 근거 1건 → 사진 한 장 30개. 같은 UUID 재전송은 글·사진·보상 1번
        Instant late = today.atTime(15, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant()
                .plusSeconds(60L * new java.util.Random().nextInt(150));
        Measurement m15 = new Measurement(20, "B8:27:EB:00:00:20", late, late.plusSeconds(2),
                -60, 21.5, null, 700, null, null, null);
        CollectionInput in15 = new CollectionInput(UUID.randomUUID(), user.userId, UUID.randomUUID(), late,
                20, m15, PublicRoute.UPLOADED, 2000L);
        assertTrue(ok(db.invoke("commit_collection", p -> p
                .put("p_input", TeamDbJson.collectionInput(in15)).put("p_test", false), TeamDbJson::collectionResult)).credited);
        UUID photoPost = UUID.randomUUID();
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, (byte) 0xFF, (byte) 0xD9};
        TeamDbResult<String>[] uploaded = new TeamDbResult[1];
        db.uploadFeedbackPhoto(user.userId, photoPost, jpeg, r -> uploaded[0] = r);
        String photoKey = ok(uploaded[0]);
        assertEquals(user.userId + "/" + photoPost + ".jpg", photoKey);
        FeedbackInput withPhoto = new FeedbackInput(photoPost, user.userId, 20, today, 15,
                FeltTemp.OK, FeltHumidity.OK, Collections.singletonList(Issue.NONE), null, photoKey);
        FeedbackResult photoResult = ok(db.invoke("submit_feedback", p -> p
                .put("p_input", TeamDbJson.feedbackInput(withPhoto)), TeamDbJson::feedbackResult));
        assertEquals(1, photoResult.evidenceCount);
        assertEquals(30, photoResult.awardedFood);
        assertEquals(72, photoResult.foodBalance);
        assertEquals(photoResult.responseBefore + 1, photoResult.responseAfter);   // 사진은 응답 수에 더하지 않는다
        FeedbackResult photoReplay = ok(db.invoke("submit_feedback", p -> p
                .put("p_input", TeamDbJson.feedbackInput(withPhoto)), TeamDbJson::feedbackResult));
        assertTrue(photoReplay.replayed);
        assertEquals(72, photoReplay.foodBalance);
        //    게시된 사진은 지울 수 없다
        TeamDbResult<Boolean>[] deleted = new TeamDbResult[1];
        db.deleteFeedbackPhoto(photoKey, r -> deleted[0] = r);
        assertFalse(deleted[0].ok);
        TeamDbResult<FeedbackBoard>[] photoBoard = new TeamDbResult[1];
        db.getFeedbackBoard(20, 15, today, r -> photoBoard[0] = r);
        BoardPost photoPostRow = null;
        for (BoardPost post : ok(photoBoard[0]).days.get(0).posts) if (post.feedbackId.equals(photoPost)) photoPostRow = post;
        assertNotNull(photoPostRow);
        assertEquals(1, photoPostRow.evidenceCount);
        assertNotNull("다른 학생도 열 수 있는 사진 URL", photoPostRow.photoUrl);
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(photoPostRow.photoUrl).openConnection();
            assertEquals(200, c.getResponseCode());
            c.disconnect();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }

        Ranking ranking = ok(db.invoke("get_ranking", p -> p.put("p_user_id", user.userId.toString()), TeamDbJson::ranking));
        assertEquals(nickname, ranking.me.nickname);

        SiteEnvironment env = ok(db.invoke("get_site_environment", p -> p.put("p_sensor_no", 20), TeamDbJson::siteEnvironment));
        assertNotNull(env.temperatureC);

        ShadowSites shadow = ok(db.invoke("get_shadow_sites", p -> p, TeamDbJson::shadowSites));
        assertEquals(5, shadow.sites.size());

        AnalysisInputs inputs = ok(db.invoke("get_analysis_inputs", p -> p.put("p_as_of_date", today.toString()),
                TeamDbJson::analysisInputs));
        assertFalse(inputs.feedbacks.isEmpty());
        assertEquals(34 * 8, inputs.responseCounts.size());   // r4: 34곳 × 8구간

        FeedbackBoard board = ok(db.invoke("get_feedback_board", p -> p.put("p_sensor_no", 20)
                .put("p_slot_start_hour", 12).put("p_collection_date", today.toString()), TeamDbJson::feedbackBoard));
        assertEquals(today, board.days.get(0).collectionDate);
        boolean mine = false;
        for (BoardPost post : board.days.get(0).posts) mine |= post.feedbackId.equals(fb.feedbackId);
        assertTrue("내 글이 게시판에 보인다", mine);
        assertEquals(8, board.analysis.responseCounts.size());

        // 9. 현장 의뢰: 목록은 응답 10건 미만만, 지난 날짜 안내는 show=false
        FieldQuests quests = ok(db.invoke("get_field_quests", p -> p, TeamDbJson::fieldQuests));
        assertEquals(today, quests.asOfDate);
        for (Quest q : quests.quests) assertTrue(q.responseN < 10);
        QuestPrompt past = ok(db.invoke("claim_quest_prompt", p -> p.put("p_user_id", user.userId.toString())
                .put("p_collection_date", today.minusDays(1).toString()).put("p_sensor_no", 20)
                .put("p_slot_start_hour", 12), TeamDbJson::questPrompt));
        assertFalse(past.show);
        //    지금이 시간대 안이고 그 시간대 의뢰가 있으면: 첫 요청만 true, 다른 폰의 같은 키는 false
        int hour = java.time.ZonedDateTime.now(ZoneId.of("Asia/Seoul")).getHour();
        {   // r4: 하루 8구간 모두 의뢰 대상 (자정~새벽 포함)
            int slot = hour / 3 * 3;
            for (Quest q : quests.quests) {
                if (q.slotStartHour != slot) continue;
                QuestPrompt first = ok(db.invoke("claim_quest_prompt", p -> p.put("p_user_id", user.userId.toString())
                        .put("p_collection_date", today.toString()).put("p_sensor_no", q.sensorNo)
                        .put("p_slot_start_hour", slot), TeamDbJson::questPrompt));
                QuestPrompt second = ok(db.invoke("claim_quest_prompt", p -> p.put("p_user_id", user.userId.toString())
                        .put("p_collection_date", today.toString()).put("p_sensor_no", q.sensorNo)
                        .put("p_slot_start_hour", slot), TeamDbJson::questPrompt));
                assertTrue(first.show);
                assertFalse(second.show);
                break;
            }
        }

        // 10. 오류 코드
        TeamDbResult<UserState> missing = db.invoke("login_by_nickname", p -> p.put("p_nickname", "없는_" + nickname),
                TeamDbJson::userState);
        assertEquals(TeamDbErrorCode.NICKNAME_NOT_FOUND, missing.error.code);
    }
}
