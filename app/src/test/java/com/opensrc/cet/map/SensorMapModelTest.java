package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.ShadowSite;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.publicapi.PublicMapRow;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.opensrc.cet.map.SensorMarkersTest.row;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SensorMapModelTest {

    private static Instant kst(int day, int hour, int minute) {
        return LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZoneId.of("Asia/Seoul")).toInstant();
    }

    private static List<PublicMapRow> rows(int... sensorNos) {
        List<PublicMapRow> rows = new ArrayList<>();
        for (int no : sensorNos) {
            rows.add(row(String.format("sensor %02d", no), no, 8.0, kst(1, 9, 0), "direct"));
        }
        return rows;
    }

    private static ShadowSites shadow(int... sensorNos) {
        List<ShadowSite> sites = new ArrayList<>();
        for (int no : sensorNos) {
            sites.add(new ShadowSite(no, 0));
        }
        return new ShadowSites(sites, kst(1, 9, 0));
    }

    @Test
    public void ex5_beforeFirstResponseShowsLoading() {
        SensorMapModel model = new SensorMapModel();
        assertEquals(SensorMapModel.Banner.Kind.LOADING, model.banner(kst(1, 14, 0), true).kind);
        assertTrue(model.markers().isEmpty());
    }

    @Test
    public void ex5_failureKeepsLastDataAndShowsLastUpdateTime() {
        SensorMapModel model = new SensorMapModel();
        model.onMapRows(rows(1, 2, 3), kst(1, 14, 5));
        assertEquals(SensorMapModel.Banner.Kind.NONE, model.banner(kst(1, 14, 6), false).kind);

        model.onMapFailure();
        SensorMapModel.Banner banner = model.banner(kst(1, 14, 10), false);
        assertEquals(SensorMapModel.Banner.Kind.STALE, banner.kind);
        assertEquals("갱신 실패 (마지막 갱신 14:05)", banner.text);
        assertTrue(banner.showRetry);
        assertEquals(3, model.markers().size()); // 마지막으로 받은 데이터를 계속 보여준다

        // 다시 시도하는 동안에도 안내는 남기고 버튼만 숨긴다
        assertFalse(model.banner(kst(1, 14, 10), true).showRetry);
        assertEquals(SensorMapModel.Banner.Kind.STALE, model.banner(kst(1, 14, 10), true).kind);

        model.onMapRows(rows(1, 2, 3), kst(1, 14, 15));
        assertEquals(SensorMapModel.Banner.Kind.NONE, model.banner(kst(1, 14, 15), false).kind);
    }

    @Test
    public void ex5_lastUpdateFromAnotherDayShowsDate() {
        SensorMapModel model = new SensorMapModel();
        model.onMapRows(rows(1), kst(1, 18, 5));
        model.onMapFailure();
        assertEquals("갱신 실패 (마지막 갱신 12/1 18:05)", model.banner(kst(2, 9, 0), false).text);
    }

    @Test
    public void ex5_failureWithoutCacheAsksToRetry() {
        SensorMapModel model = new SensorMapModel();
        model.onMapFailure();
        SensorMapModel.Banner banner = model.banner(kst(1, 14, 0), false);
        assertEquals(SensorMapModel.Banner.Kind.FAILED, banner.kind);
        assertTrue(banner.showRetry);
        assertTrue(model.markers().isEmpty());
    }

    @Test
    public void ex5_restoredCacheIsShownWhenFirstRequestFails() {
        SensorMapModel cached = new SensorMapModel();
        cached.onMapRows(rows(4, 5), kst(1, 8, 30));

        SensorMapModel model = new SensorMapModel();
        model.restore(cached.baseMarkers(), cached.lastSuccessAt(), shadow(1, 2, 3, 4, 5));
        assertEquals(SensorMapModel.Banner.Kind.NONE, model.banner(kst(1, 14, 0), true).kind);
        assertEquals(Boolean.TRUE, model.marker(5).isShadow);

        model.onMapFailure();
        assertEquals("갱신 실패 (마지막 갱신 08:30)", model.banner(kst(1, 14, 0), false).text);
        assertEquals(2, model.markers().size());
    }

    @Test
    public void sm3_1_bonusIconMovesWhenShadowListChangesWithoutRefetchingMap() {
        SensorMapModel model = new SensorMapModel();
        model.onMapRows(rows(1, 2, 3, 4, 5, 6, 7), kst(1, 9, 0));
        assertNull(model.marker(5).isShadow); // 음영 목록 전: 보너스 확정 표시 보류

        model.onShadowSites(shadow(1, 2, 3, 4, 5));
        assertEquals(Boolean.TRUE, model.marker(5).isShadow);
        assertEquals(Boolean.FALSE, model.marker(6).isShadow);

        // 다른 사용자가 05번을 수집해 05번이 빠지고 06번이 들어옴 (API 1 은 다시 부르지 않음)
        model.onShadowSites(shadow(1, 2, 3, 4, 6));
        assertEquals(Boolean.FALSE, model.marker(5).isShadow);
        assertEquals(Boolean.TRUE, model.marker(6).isShadow);
        assertEquals(kst(1, 9, 0), model.lastSuccessAt());
    }

    @Test
    public void markerLookupReturnsNullForSensorMissingFromResponse() {
        SensorMapModel model = new SensorMapModel();
        model.onMapRows(rows(1, 2), kst(1, 9, 0));
        assertNull(model.marker(34));
        MapMarker m = model.marker(2);
        assertEquals(2, m.sensorNo);
    }

    @Test
    public void shadowOrderIsKept() {
        SensorMapModel model = new SensorMapModel();
        model.onShadowSites(shadow(9, 1, 30));
        assertEquals(Arrays.asList(9, 1, 30), new ArrayList<>(model.shadowSensorNos()));
    }
}
