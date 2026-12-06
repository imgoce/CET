package com.opensrc.cet.map;

import com.opensrc.cet.analysis.MapReadingSelector;
import com.opensrc.cet.analysis.SensorRegistry;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.publicapi.PublicMapRow;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.Set;

/**
 * 공용 API 1 응답 → 지도 마커 (② 이승찬, SM-2·SM-3-1·EX-7).
 *
 * <p>센서별 최신 행 선택과 미사용 센서 제외, 31·32 온도 숨김은 ④의 {@link MapReadingSelector}가 한다.
 * 이 클래스는 그 결과를 계약서 §03의 {@link MapMarker}로 옮기고 음영 여부를 겹친다.
 */
public final class SensorMarkers {

    /** EX-7: 측정 시각이 이 시간을 넘게 지나면 '장기 미수신' */
    public static final Duration LONG_UNRECEIVED = Duration.ofHours(24);

    private SensorMarkers() {
    }

    /** 센서별 최신 행을 마커로 바꾼다. 음영 여부는 아직 모르므로 isShadow = null. 센서 번호순. */
    public static List<MapMarker> fromPublicRows(Iterable<PublicMapRow> rows) {
        List<PublicMapRow> latest = MapReadingSelector.selectLatest(rows,
                row -> row.sensorNo, row -> row.measuredAt, row -> row.mode);
        List<MapMarker> markers = new ArrayList<>(latest.size());
        for (PublicMapRow row : latest) {
            markers.add(new MapMarker(row.sensorNo, row.latitude, row.longitude,
                    MapReadingSelector.displayTemperature(row.sensorNo, row.temperatureC),
                    // MapMarker.co2Ppm 은 int 다. 응답에 co2 가 없으면 0 으로 두고 화면에 CO₂ 는 쓰지 않는다
                    row.co2Ppm == null ? 0 : row.co2Ppm,
                    row.measuredAt, row.fresh, row.mode == null ? "" : row.mode, null));
        }
        return Collections.unmodifiableList(markers);
    }

    /**
     * 음영 여부를 겹친다 (SM-3-1). shadowSensorNos 가 null 이면 음영 정보를 모르는 상태로,
     * 모든 마커의 isShadow 를 null 로 둔다 (보너스 확정 표시 보류, 계약서 §03).
     */
    public static List<MapMarker> withShadow(List<MapMarker> markers, Set<Integer> shadowSensorNos) {
        List<MapMarker> result = new ArrayList<>(markers.size());
        for (MapMarker m : markers) {
            Boolean shadow = shadowSensorNos == null ? null : shadowSensorNos.contains(m.sensorNo);
            result.add(new MapMarker(m.sensorNo, m.latitude, m.longitude, m.temperatureC, m.co2Ppm,
                    m.lastSeenAt, m.fresh, m.mode, shadow));
        }
        return Collections.unmodifiableList(result);
    }

    /** EX-7: 마지막 측정이 24시간을 '넘게' 지났는가. 정확히 24시간은 아직 아니다. */
    public static boolean isLongUnreceived(MapMarker marker, Instant now) {
        return Duration.between(marker.lastSeenAt, now).compareTo(LONG_UNRECEIVED) > 0;
    }

    /** SM-2: 수업용(오픈소스) 센서 5대(07·15·31·32·33)는 다른 색 */
    public static boolean isCourseSensor(int sensorNo) {
        return SensorRegistry.isCourseSensor(sensorNo);
    }

    /** "sensor 07" */
    public static String publicName(int sensorNo) {
        return SensorRegistry.toPublicName(sensorNo);
    }

    /** 수업용 센서의 BLE 이름 (7 → "opensrc1"). 연구실 센서면 null */
    public static String courseBleName(int sensorNo) {
        for (int i = 1; i <= 5; i++) {
            String name = "opensrc" + i;
            OptionalInt number = SensorRegistry.fromBleName(name);
            if (number.isPresent() && number.getAsInt() == sensorNo) {
                return name;
            }
        }
        return null;
    }

    /** 마커 안에 쓰는 두 자리 번호 */
    public static String shortNumber(int sensorNo) {
        return String.format(Locale.ROOT, "%02d", sensorNo);
    }
}
