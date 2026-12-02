package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 마커를 눌렀을 때 여는 상세 카드의 문구 (SM-4·EX-7).
 * 센서명·설치 위치·공용 최신 온도·시각·음영지역 여부를 보여준다. 31·32 온도는 --.
 */
public final class SensorDetailText {

    private static final DateTimeFormatter MEASURED =
            DateTimeFormatter.ofPattern("M/d HH:mm").withZone(SensorMapModel.KST);

    private SensorDetailText() {
    }

    /** "sensor 07" */
    public static String title(MapMarker m) {
        return SensorMarkers.publicName(m.sensorNo);
    }

    /** "수업용 센서 · opensrc1" 또는 "연구실 센서" */
    public static String kind(MapMarker m) {
        String ble = SensorMarkers.courseBleName(m.sensorNo);
        return ble == null ? "연구실 센서" : "수업용 센서 · " + ble;
    }

    /** 설치 좌표 "36.62752, 127.45316" */
    public static String location(MapMarker m) {
        return String.format(Locale.ROOT, "%.5f, %.5f", m.latitude, m.longitude);
    }

    /** 공용 최신 온도. 없거나 31·32 면 "--" */
    public static String temperature(MapMarker m) {
        if (m.temperatureC == null) {
            return "--";
        }
        double t = m.temperatureC;
        return (t == Math.rint(t) ? String.valueOf((long) t) : String.format(Locale.ROOT, "%.1f", t)) + "℃";
    }

    /** 측정 시각 (KST) "11/10 07:09" */
    public static String measuredAt(MapMarker m) {
        return MEASURED.format(m.lastSeenAt);
    }

    /** 음영지역 여부. 음영 목록을 아직 모르면 "확인 중" */
    public static String shadow(MapMarker m) {
        if (m.isShadow == null) {
            return "확인 중";
        }
        return m.isShadow ? "음영지역 · 수집하면 보너스 먹이" : "일반 지역";
    }

    /** EX-7: 장기 미수신이면 안내 문구, 아니면 null */
    public static String longUnreceived(MapMarker m, Instant now) {
        return SensorMarkers.isLongUnreceived(m, now) ? "장기 미수신 · 24시간 넘게 새 측정이 없어요" : null;
    }

    /** 지도 마커의 접근성 설명 */
    public static String contentDescription(MapMarker m, Instant now) {
        StringBuilder sb = new StringBuilder(title(m)).append(", ").append(kind(m))
                .append(", 온도 ").append(temperature(m));
        if (Boolean.TRUE.equals(m.isShadow)) {
            sb.append(", 음영지역");
        }
        if (SensorMarkers.isLongUnreceived(m, now)) {
            sb.append(", 장기 미수신");
        }
        return sb.toString();
    }
}
