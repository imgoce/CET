package com.opensrc.cet.map;

import android.content.Context;
import android.content.SharedPreferences;

import com.opensrc.cet.AppServices;
import com.opensrc.cet.data.ShadowSites;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.publicapi.PublicApiClient;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 지도 데이터 보관소 (② 이승찬). 화면이 닫혀도 마지막 데이터를 들고 있고 기기에도 저장한다.
 *
 * <ul>
 *   <li>{@link #refreshMarkers()}: ③ 공용 API 1 호출 (SM-1). 앱 실행 시 첫 화면에서 한 번 불러 두면
 *       지도를 열 때 바로 보인다: {@code SensorMapRepository.get(this).refreshMarkers();}</li>
 *   <li>{@link #refreshShadow()}: ③ getShadowSites 호출 (SM-3-1).</li>
 * </ul>
 * 콜백은 모두 메인 스레드에서 온다 (③ 클라이언트가 보장).
 */
public final class SensorMapRepository {

    /** 상태가 바뀌면 불린다 (메인 스레드) */
    public interface Listener {
        void onSensorMapChanged();
    }

    private static final String PREFS = "sensor_map_cache";
    private static final String KEY_MARKERS = "markers";
    private static final String KEY_SHADOW = "shadow";

    private static SensorMapRepository instance;

    private final SharedPreferences prefs;
    private final PublicApiClient publicApi;
    private final TeamDb teamDb;
    private final SensorMapModel model = new SensorMapModel();
    private final Set<Listener> listeners = new LinkedHashSet<>();
    private boolean markersLoading;
    private boolean shadowLoading;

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
