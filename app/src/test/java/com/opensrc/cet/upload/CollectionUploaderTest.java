package com.opensrc.cet.upload;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.db.TeamDbErrorCode;
import com.opensrc.cet.db.TeamDbResult;
import com.opensrc.cet.publicapi.PublicApiClient;
import com.opensrc.cet.publicapi.UploadResult;

import org.junit.Test;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 계약서 v1.5.1-r3 §05 업로드·예외 경로 */
public class CollectionUploaderTest {

    private static final Instant T = Instant.parse("2026-12-06T03:00:00Z");

    // ── 가짜 부품 ───────────────────────────────────────────────

    private final Deque<UploadResult> publicReplies = new ArrayDeque<>();
    private int publicCalls;
    private final Deque<TeamDbResult<CollectionResult>> dbReplies = new ArrayDeque<>();
    private final List<CollectionInput> committed = new ArrayList<>();
    private final List<Duration> delays = new ArrayList<>();
    private final PendingStore store = new PendingStore.InMemory();
    private final List<CollectionUploader.Outcome> outcomes = new ArrayList<>();
    private final List<CollectionResult> results = new ArrayList<>();
    private Instant now = T.plusSeconds(10);

    private final CollectionUploader.PublicUploader publicApi = (m, device, cb) -> {
        publicCalls++;
        cb.onResult(publicReplies.removeFirst());
    };
    private final CollectionUploader.Committer committer = (input, cb) -> {
        committed.add(input);
        cb.onResult(dbReplies.removeFirst());
    };
    private final CollectionUploader.Scheduler scheduler = (task, delay) -> {
        delays.add(delay);
        task.run();
    };
    private final CollectionUploader.Listener listener = (record, outcome, result, error) -> {
        outcomes.add(outcome);
        results.add(result);
    };

    private CollectionUploader uploader(boolean testMode) {
        Clock clock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        return new CollectionUploader(publicApi, committer, store, scheduler, clock, testMode);
    }

    // UploadResult 의 생성 메서드는 패키지 전용이라 리플렉션으로 만든다
    private static UploadResult upload(String factory, Object arg) {
        try {
            Method m = UploadResult.class.getDeclaredMethod(factory,
                    arg instanceof Long ? long.class : String.class);
            m.setAccessible(true);
            return (UploadResult) m.invoke(null, arg);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static TeamDbResult<CollectionResult> saved() {
        return TeamDbResult.success(new CollectionResult(UUID.randomUUID(), true, false, true,
                new ArrayList<>(), 8, 1, 0, false));
    }

    private static CollectionInput draft(int sensorNo) {
        Measurement m = new Measurement(sensorNo, "B8:27:EB:00:00:20", T, T.plusSeconds(2), -60,
                sensorNo == 31 ? null : 21.5, null, sensorNo == 31 ? null : 700,
                sensorNo == 31 ? 715 : null, null, null);
        return new CollectionInput(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), T,
                sensorNo, m, PublicRoute.UPLOADED, null);
    }

    // ── 사례 ────────────────────────────────────────────────────

    @Test
    public void 공용_성공_후_같은_UUID와_공용id로_팀DB_저장() {
        publicReplies.add(upload("success", 123L));
        dbReplies.add(saved());
        CollectionInput d = draft(20);

        uploader(false).submit(d, "phone-1", listener);

        assertEquals(CollectionUploader.Outcome.SAVED, outcomes.get(0));
        assertEquals(d.collectionId, committed.get(0).collectionId);
        assertEquals(PublicRoute.UPLOADED, committed.get(0).publicRoute);
        assertEquals(Long.valueOf(123), committed.get(0).publicId);
        assertTrue(store.all().isEmpty());
    }

    @Test
    public void 센서31은_공용_생략_TEMP_UNAVAILABLE() {
        dbReplies.add(saved());

        uploader(false).submit(draft(31), "phone-1", listener);

        assertEquals(0, publicCalls);
        assertEquals(PublicRoute.TEMP_UNAVAILABLE, committed.get(0).publicRoute);
        assertNull(committed.get(0).publicId);
    }

    @Test
    public void 테스트모드는_공용요청_0건() {
        dbReplies.add(saved());

        uploader(true).submit(draft(20), "phone-1", listener);

        assertEquals(0, publicCalls);
        assertNull(committed.get(0).publicId);
        assertEquals(CollectionUploader.Outcome.SAVED, outcomes.get(0));
    }

    @Test
    public void 전송전_실패는_5초_간격_3회_재시도_후_대기열() {
        for (int i = 0; i < 4; i++) publicReplies.add(upload("notSent", "연결 실패"));

        uploader(false).submit(draft(20), "phone-1", listener);

        assertEquals(4, publicCalls);   // 처음 1번 + 재시도 3번
        assertEquals(3, delays.size());
        assertEquals(Duration.ofSeconds(5), delays.get(0));
        assertEquals(CollectionUploader.Outcome.QUEUED_PUBLIC, outcomes.get(0));
        assertEquals(PendingCollection.State.NEED_PUBLIC, store.all().get(0).state);
        assertTrue(committed.isEmpty());
    }

    @Test
    public void 재시도_중_성공하면_저장() {
        publicReplies.add(upload("notSent", "연결 실패"));
        publicReplies.add(upload("success", 77L));
        dbReplies.add(saved());

        uploader(false).submit(draft(20), "phone-1", listener);

        assertEquals(2, publicCalls);
        assertEquals(Long.valueOf(77), committed.get(0).publicId);
        assertEquals(CollectionUploader.Outcome.SAVED, outcomes.get(0));
    }

    @Test
    public void 응답_유실은_보류하고_자동으로_다시_보내지_않는다() {
        publicReplies.add(upload("unknown", "응답 시간 초과"));
        CollectionUploader u = uploader(false);

        u.submit(draft(20), "phone-1", listener);
        u.retryPending(listener);

        assertEquals(1, publicCalls);
        assertEquals(CollectionUploader.Outcome.PUBLIC_UNKNOWN, outcomes.get(0));
        assertEquals(1, outcomes.size());
        assertEquals(PendingCollection.State.PUBLIC_UNKNOWN, store.all().get(0).state);
    }

    @Test
    public void 공용_입력_오류는_버린다() {
        publicReplies.add(upload("inputError", "temp 숫자 아님"));

        uploader(false).submit(draft(20), "phone-1", listener);

        assertEquals(CollectionUploader.Outcome.PUBLIC_INPUT_ERROR, outcomes.get(0));
        assertTrue(store.all().isEmpty());
        assertTrue(committed.isEmpty());
    }

    @Test
    public void 팀DB만_실패하면_같은_UUID와_공용id로_팀DB만_재시도() {
        publicReplies.add(upload("success", 123L));
        dbReplies.add(TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE, "timeout", true));
        dbReplies.add(saved());
        CollectionUploader u = uploader(false);
        CollectionInput d = draft(20);

        u.submit(d, "phone-1", listener);
        assertEquals(CollectionUploader.Outcome.QUEUED_TEAM_DB, outcomes.get(0));
        assertEquals(PendingCollection.State.NEED_TEAM_DB, store.all().get(0).state);

        u.retryPending(listener);

        assertEquals(1, publicCalls);                     // 공용은 다시 부르지 않는다
        assertEquals(2, committed.size());
        assertEquals(d.collectionId, committed.get(1).collectionId);
        assertEquals(Long.valueOf(123), committed.get(1).publicId);
        assertEquals(CollectionUploader.Outcome.SAVED, outcomes.get(1));
        assertTrue(store.all().isEmpty());
    }

    @Test
    public void 팀DB가_거절하면_버린다() {
        publicReplies.add(upload("success", 123L));
        dbReplies.add(TeamDbResult.failure(TeamDbErrorCode.INVALID_INPUT, "bad", false));

        uploader(false).submit(draft(20), "phone-1", listener);

        assertEquals(CollectionUploader.Outcome.REJECTED, outcomes.get(0));
        assertTrue(store.all().isEmpty());
    }

    @Test
    public void 수집후_24시간이_지나면_대기열에서_버린다() {
        publicReplies.add(upload("success", 123L));
        dbReplies.add(TeamDbResult.failure(TeamDbErrorCode.DB_UNAVAILABLE, "timeout", true));
        CollectionUploader u = uploader(false);
        u.submit(draft(20), "phone-1", listener);

        now = T.plusSeconds(2).plus(Duration.ofHours(24)).plusSeconds(1);
        u.retryPending(listener);

        assertEquals(1, committed.size());
        assertTrue(store.all().isEmpty());
        assertEquals(CollectionUploader.Outcome.EXPIRED, outcomes.get(outcomes.size() - 1));
    }

    @Test
    public void 이미_공용에_보낸_측정은_팀DB에만_같은_공용id로_저장한다() {
        dbReplies.add(saved());

        uploader(false).submitPublished(draft(20), "phone-1", PublicRoute.UPLOADED, 77L, listener);

        assertEquals(1, committed.size());
        assertEquals(Long.valueOf(77L), committed.get(0).publicId);
        assertEquals(PublicRoute.UPLOADED, committed.get(0).publicRoute);
        assertEquals(CollectionUploader.Outcome.SAVED, outcomes.get(0));
    }

    @Test
    public void 후보가_없으면_candidateSensorNo_null_그대로_전달() {
        publicReplies.add(upload("success", 5L));
        dbReplies.add(saved());
        CollectionInput d = draft(20);
        CollectionInput noCandidate = new CollectionInput(d.collectionId, d.userId, d.windowId, d.windowStartAt,
                null, d.measurement, PublicRoute.UPLOADED, null);

        uploader(false).submit(noCandidate, "phone-1", listener);

        assertNull(committed.get(0).candidateSensorNo);
    }

    @SuppressWarnings("unused")
    private static void typeCheck(TeamDb db, PublicApiClient client) {
        // 실제 부품을 그대로 끼울 수 있는지 컴파일 시점에 확인
        CollectionUploader.Committer c = db::commitCollection;
        CollectionUploader.PublicUploader p = client::upload;
    }
}
