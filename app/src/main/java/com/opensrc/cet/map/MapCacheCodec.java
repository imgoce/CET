package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.ShadowSite;
import com.opensrc.cet.data.ShadowSites;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 지도 캐시를 기기에 저장할 문자열로 바꾼다 (EX-5·NF-9). 앱을 다시 켜거나 서버가 응답하지 않아도
 * 마지막으로 받은 지도와 음영 목록을 보여주기 위해서다. 형식이 깨진 줄은 건너뛴다.
 *
 * <pre>
 * markers 1|{lastSuccessEpochMs}
 * {sensorNo}|{lat}|{lng}|{temp 또는 빈칸}|{co2}|{lastSeenEpochMs}|{fresh}|{mode}
 * shadow  1|{updatedAtEpochMs 또는 빈칸}
 * {sensorNo}|{uniqueMeasurements}
 * </pre>
 */
public final class MapCacheCodec {

    private static final String VERSION = "1";

    private MapCacheCodec() {
    }

    /** 마커 캐시 */
    public static final class MarkerCache {
        public final List<MapMarker> markers;
        public final Instant lastSuccessAt;

        MarkerCache(List<MapMarker> markers, Instant lastSuccessAt) {
            this.markers = Collections.unmodifiableList(markers);
            this.lastSuccessAt = lastSuccessAt;
        }
    }

    public static String encodeMarkers(List<MapMarker> markers, Instant lastSuccessAt) {
        StringBuilder sb = new StringBuilder(VERSION).append('|').append(lastSuccessAt.toEpochMilli());
        for (MapMarker m : markers) {
            sb.append('\n')
                    .append(m.sensorNo).append('|')
                    .append(num(m.latitude)).append('|')
                    .append(num(m.longitude)).append('|')
                    .append(m.temperatureC == null ? "" : num(m.temperatureC)).append('|')
                    .append(m.co2Ppm).append('|')
                    .append(m.lastSeenAt.toEpochMilli()).append('|')
                    .append(m.fresh).append('|')
                    .append(m.mode.replace('|', ' ').replace('\n', ' '));
        }
        return sb.toString();
    }

    /** 저장된 값이 없거나 형식이 다르면 null */
    public static MarkerCache decodeMarkers(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        String[] head = lines[0].split("\\|", -1);
        if (head.length != 2 || !VERSION.equals(head[0])) {
            return null;
        }
        Instant lastSuccessAt;
        try {
            lastSuccessAt = Instant.ofEpochMilli(Long.parseLong(head[1]));
        } catch (NumberFormatException e) {
            return null;
        }
        List<MapMarker> markers = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\\|", -1);
            if (f.length != 8) {
                continue;
            }
            try {
                markers.add(new MapMarker(
                        Integer.parseInt(f[0]),
                        Double.parseDouble(f[1]),
                        Double.parseDouble(f[2]),
                        f[3].isEmpty() ? null : Double.valueOf(f[3]),
                        Integer.parseInt(f[4]),
                        Instant.ofEpochMilli(Long.parseLong(f[5])),
                        Boolean.parseBoolean(f[6]),
                        f[7],
                        null));
            } catch (NumberFormatException e) {
                // 깨진 줄은 건너뛴다
            }
        }
        return new MarkerCache(markers, lastSuccessAt);
    }

    public static String encodeShadow(ShadowSites sites) {
        StringBuilder sb = new StringBuilder(VERSION).append('|')
                .append(sites.updatedAt == null ? "" : String.valueOf(sites.updatedAt.toEpochMilli()));
        for (ShadowSite site : sites.sites) {
            sb.append('\n').append(site.sensorNo).append('|').append(site.uniqueMeasurements);
        }
        return sb.toString();
    }

    /** 저장된 값이 없거나 형식이 다르면 null */
    public static ShadowSites decodeShadow(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        String[] head = lines[0].split("\\|", -1);
        if (head.length != 2 || !VERSION.equals(head[0])) {
            return null;
        }
        Instant updatedAt;
        try {
            updatedAt = head[1].isEmpty() ? null : Instant.ofEpochMilli(Long.parseLong(head[1]));
        } catch (NumberFormatException e) {
            return null;
        }
        List<ShadowSite> sites = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\\|", -1);
            if (f.length != 2) {
                continue;
            }
            try {
                sites.add(new ShadowSite(Integer.parseInt(f[0]), Long.parseLong(f[1])));
            } catch (NumberFormatException e) {
                // 깨진 줄은 건너뛴다
            }
        }
        return new ShadowSites(sites, updatedAt);
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%s", value);
    }
}
