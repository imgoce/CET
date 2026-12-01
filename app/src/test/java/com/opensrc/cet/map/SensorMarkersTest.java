package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.publicapi.PublicMapRow;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SensorMarkersTest {

    private static Instant kst(int hour) {
        return LocalDateTime.of(2026, 12, 1, hour, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
    }

    static PublicMapRow row(String name, Integer no, Double temp, Instant time, String mode) {
        return new PublicMapRow(name, no, 36.62752, 127.453162, temp, 700, "t", time, true, mode);
    }

    @Test
    public void sm2_onlyRegisteredSensorsWithLatestRowBecomeMarkers() {
        List<MapMarker> markers = SensorMarkers.fromPublicRows(Arrays.asList(
                row("sensor 18", 18, 8.0, kst(11), "direct"),
                row("sensor 18", 18, 9.0, kst(12), "mobile"),
                row("sensor 07", 7, 5.0, kst(10), "direct"),
                row("pws01", null, 3.0, kst(12), "direct"),
                row("vs01", null, 3.0, kst(12), "direct")));

        assertEquals(2, markers.size());
        assertEquals(7, markers.get(0).sensorNo);          // 센서 번호순
        assertEquals(18, markers.get(1).sensorNo);
        assertEquals(9.0, markers.get(1).temperatureC, 0); // SM-1-1: 더 최근인 mobile 12시
        assertEquals("mobile", markers.get(1).mode);
        assertNull(markers.get(0).isShadow);               // 음영 정보는 아직 모름
    }

    @Test
    public void sm4_opensrc3And4TemperatureIsHidden() {
        List<MapMarker> markers = SensorMarkers.fromPublicRows(Arrays.asList(
                row("sensor 31", 31, 0.0, kst(12), "direct"),
                row("sensor 32", 32, 0.0, kst(12), "direct"),
                row("sensor 33", 33, 6.0, kst(12), "direct")));
        assertNull(markers.get(0).temperatureC);
        assertNull(markers.get(1).temperatureC);
        assertEquals(6.0, markers.get(2).temperatureC, 0);
    }

    @Test
    public void sm2_courseSensorsAreDistinguished() {
        for (int no : new int[]{7, 15, 31, 32, 33}) {
            assertTrue(SensorMarkers.isCourseSensor(no));
        }
        assertFalse(SensorMarkers.isCourseSensor(18));
        assertEquals("opensrc1", SensorMarkers.courseBleName(7));
        assertEquals("opensrc5", SensorMarkers.courseBleName(33));
        assertNull(SensorMarkers.courseBleName(18));
    }

    @Test
    public void sm3_1_shadowOverlayKnownAndUnknown() {
        List<MapMarker> base = SensorMarkers.fromPublicRows(Arrays.asList(
                row("sensor 05", 5, 8.0, kst(12), "direct"),
                row("sensor 06", 6, 8.0, kst(12), "direct")));

        List<MapMarker> known = SensorMarkers.withShadow(base, new HashSet<>(Collections.singletonList(5)));
        assertEquals(Boolean.TRUE, known.get(0).isShadow);
        assertEquals(Boolean.FALSE, known.get(1).isShadow);

        List<MapMarker> unknown = SensorMarkers.withShadow(known, null);
        assertNull(unknown.get(0).isShadow);
        assertNull(unknown.get(1).isShadow);
    }

    @Test
    public void ex7_longUnreceivedOnlyAfterMoreThan24Hours() {
        MapMarker m = SensorMarkers.fromPublicRows(Collections.singletonList(
                row("sensor 18", 18, 8.0, kst(12), "direct"))).get(0);
        Instant exactly = m.lastSeenAt.plus(Duration.ofHours(24));
        assertFalse(SensorMarkers.isLongUnreceived(m, exactly));
        assertTrue(SensorMarkers.isLongUnreceived(m, exactly.plusSeconds(1)));
        assertFalse(SensorMarkers.isLongUnreceived(m, m.lastSeenAt.plusSeconds(60)));
    }
}
