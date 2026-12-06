package com.opensrc.cet.upload;

import com.opensrc.cet.analysis.CollectionWindowSelector;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.db.TeamDbResult;

import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

/** DC-5·DC-6: 구간 하나 → 측정마다 새 참여 UUID, 같은 구간 값 / US-1-2: 기기 UUID 유지 */
public class WindowDispatcherTest {

    private static final Instant T = Instant.parse("2026-12-06T03:00:00Z");

    private final List<CollectionInput> committed = new ArrayList<>();

    private WindowDispatcher dispatcher() {
        CollectionUploader uploader = new CollectionUploader(
                (m, device, cb) -> { throw new AssertionError("테스트 모드는 공용 호출 없음"); },
                (input, cb) -> {
                    committed.add(input);
                    cb.onResult(TeamDbResult.success(new CollectionResult(input.collectionId, false, false, true,
                            new ArrayList<>(), 0, 0, 0, false)));
                },
                new PendingStore.InMemory(),
                (task, delay) -> task.run(),
                Clock.fixed(T, ZoneOffset.UTC),
                true);
        return new WindowDispatcher(uploader);
    }

    private static Measurement m(int sensor, int secondsAfter, int rssi) {
        return new Measurement(sensor, "B8:27:EB:00:00:" + sensor, T.plusSeconds(secondsAfter - 1),
                T.plusSeconds(secondsAfter), rssi, 21.0, null, 700, null, null, null);
    }

    @Test
    public void 한_구간의_측정마다_새_UUID_같은_구간값과_후보() {
        UUID user = UUID.randomUUID();
        UUID windowId = dispatcher().dispatch(user, T, Arrays.asList(m(7, 2, -60), m(20, 5, -70)), 20,
                "phone-1", (r, o, res, e) -> { });

        assertEquals(2, committed.size());
        Set<UUID> ids = new HashSet<>();
        for (CollectionInput in : committed) {
            ids.add(in.collectionId);
            assertEquals(windowId, in.windowId);
            assertEquals(T, in.windowStartAt);
            assertEquals(Integer.valueOf(20), in.candidateSensorNo);
            assertEquals(user, in.userId);
        }
        assertEquals(2, ids.size());
    }

    @Test
    public void 후보가_없으면_null() {
        dispatcher().dispatch(UUID.randomUUID(), T, Collections.singletonList(m(7, 2, -60)), null,
                "phone-1", (r, o, res, e) -> { });
        assertNull(committed.get(0).candidateSensorNo);
    }

    @Test
    public void 오의_구간_선택_결과를_그대로_넘길_수_있다() {
        CollectionWindowSelector<Measurement> selector = new CollectionWindowSelector<>(
                x -> x.sensorNo, x -> x.measuredAt, x -> x.collectedAt, x -> x.rssiDbm);
        // 같은 센서 두 번 → 최신 1건만, 센서 두 곳 → 2건
        CollectionWindowSelector.Selection<Measurement> sel = selector.select(T, T.plusSeconds(10),
                Arrays.asList(m(7, 1, -60), m(7, 4, -65), m(20, 5, -70)), (s, at) -> false).get();

        dispatcher().dispatch(UUID.randomUUID(), T, sel, "phone-1", (r, o, res, e) -> { });

        assertEquals(2, committed.size());
        assertEquals(committed.get(0).windowId, committed.get(1).windowId);
        assertEquals(committed.get(0).candidateSensorNo, committed.get(1).candidateSensorNo);
    }

    @Test
    public void 기기UUID는_한번_만들면_다시_켜도_같다() {
        final String[] disk = {null};
        SavedPendingStore.Text text = new SavedPendingStore.Text() {
            @Override public String read() { return disk[0]; }
            @Override public void write(String v) { disk[0] = v; }
        };
        String first = DeviceId.get(text);
        String again = DeviceId.get(text);
        assertEquals(first, again);
        UUID.fromString(first);   // UUID 형식

        disk[0] = "깨진 값";
        assertNotEquals("깨진 값", DeviceId.get(text));
    }
}
