package com.opensrc.cet.upload;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;

import org.junit.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 앱을 다시 켜도 대기열이 같은 UUID·공용 id 로 되살아나는지 (계약서 §05) */
public class SavedPendingStoreTest {

    /** SharedPreferences 대신 쓰는 메모리 칸 */
    private static final class Memory implements SavedPendingStore.Text {
        String value;

        @Override public String read() { return value; }

        @Override public void write(String v) { value = v; }
    }

    private static final Instant T = Instant.parse("2026-12-06T03:00:00Z");

    private static PendingCollection record(int sensorNo, Integer candidate, PendingCollection.State state,
                                            PublicRoute route, Long publicId) {
        Measurement m = new Measurement(sensorNo, "B8:27:EB:00:00:20", T, T.plusSeconds(2), -60,
                sensorNo == 31 ? null : 21.5, null, sensorNo == 31 ? null : 700,
                sensorNo == 31 ? 715 : null, sensorNo == 31 ? 2 : null, null);
        CollectionInput d = new CollectionInput(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), T,
                candidate, m, PublicRoute.UPLOADED, null);
        return new PendingCollection(d, "phone-1", state, route, publicId);
    }

    @Test
    public void 다시_켜면_같은_기록이_돌아온다() {
        Memory disk = new Memory();
        PendingCollection teamDbOnly = record(20, 20, PendingCollection.State.NEED_TEAM_DB, PublicRoute.UPLOADED, 123L);
        PendingCollection unknown = record(20, null, PendingCollection.State.PUBLIC_UNKNOWN, PublicRoute.UPLOADED, null);
        PendingCollection broken31 = record(31, 31, PendingCollection.State.NEED_TEAM_DB, PublicRoute.TEMP_UNAVAILABLE, null);

        SavedPendingStore first = new SavedPendingStore(disk);
        first.put(teamDbOnly);
        first.put(unknown);
        first.put(broken31);

        SavedPendingStore reopened = new SavedPendingStore(disk);   // 앱 재시작
        assertEquals(3, reopened.all().size());

        PendingCollection a = reopened.all().get(0);
        assertEquals(teamDbOnly.collectionId(), a.collectionId());
        assertEquals(teamDbOnly.draft.windowId, a.draft.windowId);
        assertEquals(PendingCollection.State.NEED_TEAM_DB, a.state);
        assertEquals(Long.valueOf(123), a.publicId);
        assertEquals(Integer.valueOf(20), a.draft.candidateSensorNo);
        assertEquals(T.plusSeconds(2), a.measurement().collectedAt);
        assertEquals(21.5, a.measurement().temperatureC, 0);

        PendingCollection b = reopened.all().get(1);
        assertEquals(PendingCollection.State.PUBLIC_UNKNOWN, b.state);
        assertNull(b.draft.candidateSensorNo);
        assertNull(b.publicId);

        PendingCollection c = reopened.all().get(2);
        assertEquals(PublicRoute.TEMP_UNAVAILABLE, c.route);
        assertNull(c.measurement().temperatureC);
        assertEquals(Integer.valueOf(715), c.measurement().eco2Ppm);
    }

    @Test
    public void 지운_기록은_다시_켜도_없다() {
        Memory disk = new Memory();
        PendingCollection r = record(20, 20, PendingCollection.State.NEED_PUBLIC, PublicRoute.UPLOADED, null);
        SavedPendingStore store = new SavedPendingStore(disk);
        store.put(r);
        store.remove(r.collectionId());

        assertTrue(new SavedPendingStore(disk).all().isEmpty());
    }

    @Test
    public void 상태가_바뀌면_덮어쓴다() {
        Memory disk = new Memory();
        PendingCollection r = record(20, 20, PendingCollection.State.NEED_PUBLIC, PublicRoute.UPLOADED, null);
        SavedPendingStore store = new SavedPendingStore(disk);
        store.put(r);
        store.put(r.with(PendingCollection.State.NEED_TEAM_DB, PublicRoute.UPLOADED, 99L));

        SavedPendingStore reopened = new SavedPendingStore(disk);
        assertEquals(1, reopened.all().size());
        assertEquals(Long.valueOf(99), reopened.all().get(0).publicId);
    }

    @Test
    public void 깨진_저장내용이면_빈_대기열로_시작() {
        Memory disk = new Memory();
        disk.value = "{망가짐";
        assertTrue(new SavedPendingStore(disk).all().isEmpty());
    }
}
