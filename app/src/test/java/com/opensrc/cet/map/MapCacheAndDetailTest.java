package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.ShadowSite;
import com.opensrc.cet.data.ShadowSites;

import org.junit.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MapCacheAndDetailTest {

    private static final Instant SEEN =
            LocalDateTime.of(2026, 11, 10, 7, 9, 55).atZone(ZoneId.of("Asia/Seoul")).toInstant();

    private static MapMarker marker(int no, Double temp, Boolean shadow) {
        return new MapMarker(no, 36.62752, 127.453162, temp, 1112, SEEN, false, "direct", shadow);
    }

    @Test
    public void markerCacheRoundTrip() {
        List<MapMarker> markers = Arrays.asList(marker(18, 8.0, null), marker(31, null, null));
        Instant saved = SEEN.plusSeconds(600);

        MapCacheCodec.MarkerCache cache = MapCacheCodec.decodeMarkers(MapCacheCodec.encodeMarkers(markers, saved));

        assertEquals(saved, cache.lastSuccessAt);
        assertEquals(2, cache.markers.size());
        MapMarker a = cache.markers.get(0);
        assertEquals(18, a.sensorNo);
        assertEquals(36.62752, a.latitude, 0);
        assertEquals(127.453162, a.longitude, 0);
        assertEquals(8.0, a.temperatureC, 0);
        assertEquals(1112, a.co2Ppm);
        assertEquals(SEEN, a.lastSeenAt);
        assertEquals("direct", a.mode);
        assertNull(cache.markers.get(1).temperatureC);
    }

    @Test
    public void shadowCacheRoundTripAndBrokenInput() {
        ShadowSites sites = new ShadowSites(Arrays.asList(new ShadowSite(1, 0), new ShadowSite(6, 3)), null);
        ShadowSites back = MapCacheCodec.decodeShadow(MapCacheCodec.encodeShadow(sites));
        assertNull(back.updatedAt);
        assertEquals(6, back.sites.get(1).sensorNo);
        assertEquals(3, back.sites.get(1).uniqueMeasurements);

        assertNull(MapCacheCodec.decodeShadow(null));
        assertNull(MapCacheCodec.decodeShadow("garbage"));
        assertNull(MapCacheCodec.decodeMarkers("2|123"));
        assertEquals(0, MapCacheCodec.decodeMarkers("1|123\nbroken|line").markers.size());
        assertEquals(Collections.emptyList(),
                MapCacheCodec.decodeMarkers(MapCacheCodec.encodeMarkers(Collections.<MapMarker>emptyList(), SEEN)).markers);
    }

    @Test
    public void sm4_detailCardText() {
        MapMarker lab = marker(18, 8.0, false);
        assertEquals("sensor 18", SensorDetailText.title(lab));
        assertEquals("연구실 센서", SensorDetailText.kind(lab));
        assertEquals("36.62752, 127.45316", SensorDetailText.location(lab));
        assertEquals("8℃", SensorDetailText.temperature(lab));
        assertEquals("11/10 07:09", SensorDetailText.measuredAt(lab));
        assertEquals("일반 지역", SensorDetailText.shadow(lab));

        MapMarker broken = marker(31, null, true);
        assertEquals("수업용 센서 · opensrc3", SensorDetailText.kind(broken));
        assertEquals("--", SensorDetailText.temperature(broken));
        assertEquals("음영지역 · 수집하면 보너스 먹이", SensorDetailText.shadow(broken));

        assertEquals("확인 중", SensorDetailText.shadow(marker(7, 8.5, null)));
        assertEquals("8.5℃", SensorDetailText.temperature(marker(7, 8.5, null)));
    }

    @Test
    public void ex7_detailCardShowsLongUnreceived() {
        MapMarker m = marker(18, 8.0, false);
        assertNull(SensorDetailText.longUnreceived(m, SEEN.plus(Duration.ofHours(24))));
        assertEquals("장기 미수신 · 24시간 넘게 새 측정이 없어요",
                SensorDetailText.longUnreceived(m, SEEN.plus(Duration.ofHours(25))));
    }
}
