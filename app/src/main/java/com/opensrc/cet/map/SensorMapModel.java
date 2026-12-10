package com.opensrc.cet.map;

import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.ShadowSite;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.publicapi.PublicMapRow;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 지도 화면의 상태 (② 이승찬). 안드로이드 코드 없이 단위 테스트할 수 있다.
 *
 * <ul>
 *   <li>공용 API 1 결과(마커)와 팀 DB 음영 목록을 따로 보관한다. 음영 목록이 바뀌면
 *       API 1 을 다시 부르지 않고 보너스 표시만 옮긴다 (SM-3-1).</li>
 *   <li>API 1 이 실패하면 마지막으로 받은 마커를 그대로 두고 '갱신 실패 (마지막 갱신 HH:MM)'를 띄운다 (EX-5).</li>
 * </ul>
 */
public final class SensorMapModel {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(KST);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("M/d HH:mm").withZone(KST);

    /** 지도 위 안내 띠 */
    public static final class Banner {
        public enum Kind {
            /** 띄울 것 없음 */
            NONE,
            /** 처음 불러오는 중 (보여줄 데이터 없음) */
            LOADING,
            /** 갱신 실패, 마지막으로 받은 데이터를 보여주는 중 */
            STALE,
            /** 갱신 실패, 보여줄 데이터도 없음 → 재시도 안내 */
            FAILED
        }

        public final Kind kind;
        public final String text;
        /** 다시 시도 버튼을 보여줄지 (요청 중에는 숨긴다) */
        public final boolean showRetry;

        Banner(Kind kind, String text, boolean showRetry) {
            this.kind = kind;
            this.text = text;
            this.showRetry = showRetry;
        }
    }

    private List<MapMarker> baseMarkers = Collections.emptyList();
    private Instant lastSuccessAt;
    private boolean lastFetchFailed;
    private ShadowSites shadow;

    /** 기기에 저장해 둔 캐시로 시작한다 (앱 재실행·서버 장애 대비, NF-9) */
    public void restore(List<MapMarker> markers, Instant lastSuccessAt, ShadowSites shadow) {
        this.baseMarkers = SensorMarkers.withShadow(Objects.requireNonNull(markers, "markers"), null);
        this.lastSuccessAt = lastSuccessAt;
        this.shadow = shadow;
    }

    /** API 1 성공 */
    public void onMapRows(List<PublicMapRow> rows, Instant now) {
        baseMarkers = SensorMarkers.fromPublicRows(rows);
        lastSuccessAt = Objects.requireNonNull(now, "now");
        lastFetchFailed = false;
    }

    /** API 1 실패. 마지막 데이터는 지우지 않는다 */
    public void onMapFailure() {
        lastFetchFailed = true;
    }

    /** getShadowSites 성공. 실패하면 부르지 않는다 (이전 목록 유지) */
    public void onShadowSites(ShadowSites sites) {
        shadow = Objects.requireNonNull(sites, "sites");
    }

    /** 음영 여부를 겹친 마커 (센서 번호순) */
    public List<MapMarker> markers() {
        return SensorMarkers.withShadow(baseMarkers, shadowSensorNos());
    }

    /** 해당 센서의 마커. 응답에 없으면 null */
    public MapMarker marker(int sensorNo) {
        for (MapMarker m : markers()) {
            if (m.sensorNo == sensorNo) {
                return m;
            }
        }
        return null;
    }

    /** 현재 음영 센서 번호 (측정 수 오름차순). 아직 모르면 null */
    public Set<Integer> shadowSensorNos() {
        if (shadow == null) {
            return null;
        }
        Set<Integer> numbers = new LinkedHashSet<>();
        for (ShadowSite site : shadow.sites) {
            numbers.add(site.sensorNo);
        }
        return Collections.unmodifiableSet(numbers);
    }

    public List<MapMarker> baseMarkers() {
        return baseMarkers;
    }

    public ShadowSites shadowSites() {
        return shadow;
    }

    public Instant lastSuccessAt() {
        return lastSuccessAt;
    }

    public boolean hasData() {
        return lastSuccessAt != null;
    }

    /**
     * 안내 띠 (EX-5). loading 은 API 1 요청이 진행 중인지.
     * 마지막 갱신이 오늘이 아니면 날짜도 함께 쓴다 (예: 11/30 18:05).
     */
    public Banner banner(Instant now, boolean loading) {
        if (lastFetchFailed) {
            if (lastSuccessAt != null) {
                return new Banner(Banner.Kind.STALE,
                        "갱신 실패 (마지막 갱신 " + lastUpdatedText(now) + ")", !loading);
            }
            return loading
                    ? new Banner(Banner.Kind.LOADING, "센서 정보를 다시 불러오는 중…", false)
                    : new Banner(Banner.Kind.FAILED, "센서 정보를 불러오지 못했어요. 다시 시도해 주세요.", true);
        }
        if (lastSuccessAt == null) {
            // 아직 한 번도 받지 못했고 실패하지도 않음 = 첫 요청 전·중
            return new Banner(Banner.Kind.LOADING, "센서 정보를 불러오는 중…", false);
        }
        return new Banner(Banner.Kind.NONE, "", false);
    }

    /** 마지막 갱신 시각. 오늘이면 HH:mm, 아니면 M/d HH:mm (KST) */
    String lastUpdatedText(Instant now) {
        if (lastSuccessAt == null) {
            return "--";
        }
        LocalDate today = now.atZone(KST).toLocalDate();
        LocalDate updated = lastSuccessAt.atZone(KST).toLocalDate();
        return updated.equals(today) ? TIME.format(lastSuccessAt) : DATE_TIME.format(lastSuccessAt);
    }
}
