package com.opensrc.cet.map;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.opensrc.cet.AppServices;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.publicapi.PublicApiClient;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 센서 지도 데이터 (② 이승찬). 화면(①)은 이 클래스가 주는 값을 그리기만 한다.
 *
 * <pre>
 * SensorMapRepository repo = SensorMapRepository.get(context);
 *
 * onResume:  repo.addListener(this); repo.start();   // 들어오자마자 API 1 요청, 이후 5분마다 + 음영 30초마다
 * onPause:   repo.stop(); repo.removeListener(this);
 *
 * onSensorMapChanged():                              // 메인 스레드에서 불린다
 *     List&lt;MapMarker&gt; markers = repo.markers();     // SM-2: 센서 번호순, isShadow 포함 (모르면 null)
 *     SensorMapModel.Banner banner = repo.banner();  // EX-5: kind != NONE 이면 text 를 띄우고, showRetry 면 버튼
 *     // 마커 모양: SensorMarkers.isCourseSensor(no) 수업용 색, m.isShadow == TRUE 보너스 표시,
 *     //           SensorMarkers.isLongUnreceived(m, Instant.now()) '장기 미수신' (EX-7)
 *     // 상세 카드: SensorDetailText.title/kind/location/temperature/measuredAt/shadow/longUnreceived (SM-4)
 *
 * 다시 시도 버튼: repo.refreshMarkers();
 * 앱 실행 시(SM-1): 첫 화면 onCreate 에서 repo.refreshMarkers(); repo.refreshShadow();
 * </pre>
 *
 * 마지막으로 받은 마커와 음영 목록은 기기에 저장해 두므로, 앱을 다시 켜거나 서버가 응답하지 않아도
 * 마지막 지도를 보여줄 수 있다 (EX-5·NF-9).
 */
public final class SensorMapRepository {

    /** 상태가 바뀌면 불린다 (메인 스레드) */
    public interface Listener {
        void onSensorMapChanged();
    }

    /** SM-1: 지도 화면에 있는 동안 공용 API 1 재요청 주기 */
    public static final long MAP_REFRESH_MS = 5 * 60 * 1000L;
    /** SM-3-1: 음영 목록 재조회 주기 (팀 DB 구독 대신 주기 조회) */
    public static final long SHADOW_REFRESH_MS = 30 * 1000L;
    /** EX-7: 시간이 지나 '장기 미수신'이 될 수 있으므로 1분마다 화면에 다시 그리라고 알린다 */
    public static final long CLOCK_TICK_MS = 60 * 1000L;

    private static final String PREFS = "sensor_map_cache";
    private static final String KEY_MARKERS = "markers";
    private static final String KEY_SHADOW = "shadow";

    private static SensorMapRepository instance;

    private final SharedPreferences prefs;
    private final PublicApiClient publicApi;
    private final TeamDb teamDb;
    private final SensorMapModel model = new SensorMapModel();
    private final Set<Listener> listeners = new LinkedHashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean started;
    private boolean markersLoading;
    private boolean shadowLoading;

    private final Runnable mapTick = new Runnable() {
        @Override
        public void run() {
            refreshMarkers();
            handler.postDelayed(this, MAP_REFRESH_MS);
        }
    };

    private final Runnable shadowTick = new Runnable() {
        @Override
        public void run() {
            refreshShadow();
            handler.postDelayed(this, SHADOW_REFRESH_MS);
        }
    };

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            notifyChanged();
            handler.postDelayed(this, CLOCK_TICK_MS);
        }
    };

    public static synchronized SensorMapRepository get(Context context) {
        if (instance == null) {
            instance = new SensorMapRepository(context.getApplicationContext(),
                    AppServices.publicApi(), AppServices.teamDb());
        }
        return instance;
    }

    SensorMapRepository(Context appContext, PublicApiClient publicApi, TeamDb teamDb) {
        this.prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.publicApi = publicApi;
        this.teamDb = teamDb;
        restoreCache();
    }

    /**
     * 지도 화면에 들어왔을 때 (onResume). API 1 과 음영 목록을 바로 요청하고,
     * {@link #stop()} 전까지 각각 5분·30초마다 다시 요청한다.
     */
    public void start() {
        if (started) {
            return;
        }
        started = true;
        handler.post(mapTick);
        handler.post(shadowTick);
        handler.postDelayed(clockTick, CLOCK_TICK_MS);
    }

    /** 지도 화면을 떠날 때 (onPause). 주기 요청을 멈춘다 (진행 중인 요청의 결과는 그대로 반영) */
    public void stop() {
        started = false;
        handler.removeCallbacks(mapTick);
        handler.removeCallbacks(shadowTick);
        handler.removeCallbacks(clockTick);
    }

    /** 음영 여부를 겹친 마커 (센서 번호순) */
    public List<MapMarker> markers() {
        return model.markers();
    }

    /** 해당 센서의 마커. 응답에 없으면 null */
    public MapMarker marker(int sensorNo) {
        return model.marker(sensorNo);
    }

    /** 지도 위 안내 띠 (EX-5) */
    public SensorMapModel.Banner banner() {
        return model.banner(Instant.now(), markersLoading);
    }

    public SensorMapModel model() {
        return model;
    }

    public boolean isMarkersLoading() {
        return markersLoading;
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** 공용 API 1 로 최신 센서 정보를 받는다. 이미 요청 중이면 무시한다 */
    public void refreshMarkers() {
        if (markersLoading) {
            return;
        }
        markersLoading = true;
        notifyChanged();
        publicApi.fetchMap(result -> {
            markersLoading = false;
            if (result.ok) {
                Instant now = Instant.now();
                model.onMapRows(result.rows, now);
                prefs.edit().putString(KEY_MARKERS, MapCacheCodec.encodeMarkers(model.baseMarkers(), now)).apply();
            } else {
                model.onMapFailure();
            }
            notifyChanged();
        });
    }

    /** 팀 DB 에서 현재 음영지역 5곳을 받는다. 실패하면 이전 목록(또는 캐시)을 그대로 쓴다 */
    public void refreshShadow() {
        if (shadowLoading) {
            return;
        }
        shadowLoading = true;
        teamDb.getShadowSites(result -> {
            shadowLoading = false;
            if (result.ok) {
                ShadowSites sites = result.data;
                Set<Integer> before = model.shadowSensorNos();
                model.onShadowSites(sites);
                prefs.edit().putString(KEY_SHADOW, MapCacheCodec.encodeShadow(sites)).apply();
                if (before == null || !before.equals(model.shadowSensorNos())) {
                    notifyChanged();
                }
            }
        });
    }

    private void restoreCache() {
        MapCacheCodec.MarkerCache markers = MapCacheCodec.decodeMarkers(prefs.getString(KEY_MARKERS, null));
        ShadowSites shadow = MapCacheCodec.decodeShadow(prefs.getString(KEY_SHADOW, null));
        if (markers != null) {
            model.restore(markers.markers, markers.lastSuccessAt, shadow);
        } else if (shadow != null) {
            model.restore(Collections.emptyList(), null, shadow);
        }
    }

    private void notifyChanged() {
        for (Listener listener : new LinkedHashSet<>(listeners)) {
            listener.onSensorMapChanged();
        }
    }
}
