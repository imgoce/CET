package com.opensrc.cet.map;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.opensrc.cet.R;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.results.SiteResultsActivity;

import org.osmdroid.api.IMapController;
import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;

import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 센서 지도 화면 (② 이승찬).
 *
 * <ul>
 *   <li>SM-1 연결: 화면에 들어올 때와 머무는 동안 5분마다 공용 API 1 을 다시 부른다.</li>
 *   <li>SM-2: 센서 위치에 마커. 수업용 5대는 주황, 연구실 센서는 파랑.</li>
 *   <li>SM-3-1: 음영지역 5곳은 별 표시. 팀 DB 를 30초마다 다시 조회해 API 1 주기와 따로 갱신한다.</li>
 *   <li>SM-4: 마커를 누르면 상세 카드가 열리고, 그 센서 번호를 결과로 돌려준다 ({@link PickSensorOnMap}).</li>
 *   <li>EX-5: API 1 실패 시 마지막 데이터 + '갱신 실패 (마지막 갱신 HH:MM)'. 데이터가 없으면 재시도 안내.</li>
 *   <li>EX-7: 24시간 넘게 측정이 없는 센서는 흐리게 + '장기 미수신' 꼬리표.</li>
 * </ul>
 */
public class MapActivity extends AppCompatActivity implements SensorMapRepository.Listener {

    /** 결과: 마지막으로 누른 센서 번호 (int) */
    public static final String EXTRA_SENSOR_NO = "com.opensrc.cet.extra.SENSOR_NO";
    /** 입력: 현재 선택된 센서 번호 (int, 선택). 지도에서 굵은 테두리로 표시한다 */
    public static final String EXTRA_CURRENT_SENSOR_NO = "com.opensrc.cet.extra.CURRENT_SENSOR_NO";

    /** SM-1: 지도에 있는 동안 공용 API 1 재요청 주기 */
    static final long MAP_REFRESH_MS = 5 * 60 * 1000L;
    /** SM-3-1: 음영 목록 재조회 주기 (구독 대신 주기 조회) */
    static final long SHADOW_REFRESH_MS = 30 * 1000L;
    /** 마커 상태(장기 미수신 등) 다시 그리기 주기 */
    private static final long REDRAW_MS = 60 * 1000L;

    /** 충북대 캠퍼스 중심 (첫 데이터 전 기본 위치) */
    private static final GeoPoint CAMPUS = new GeoPoint(36.6283, 127.4562);
    private static final double DEFAULT_ZOOM = 16.5;
    private static final double MAX_FIT_ZOOM = 18.0;

    private static final String STATE_SELECTED = "selected";
    private static final String STATE_PICKED = "picked";
    private static final String STATE_CARD = "card";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Marker> markerOverlays = new ArrayList<>();

    private SensorMapRepository repository;
    private MapView mapView;
    private View banner;
    private TextView bannerText;
    private Button retryButton;
    private View detailCard;
    private TextView detailTitle;
    private TextView detailKind;
    private TextView detailLocation;
    private TextView detailTemperature;
    private TextView detailMeasuredAt;
    private TextView detailShadow;
    private TextView detailStale;

    /** 굵은 테두리로 표시할 센서 (현재 선택) */
    private Integer selectedSensorNo;
    /** 이 화면에서 마커를 눌러 고른 적이 있는가 (결과를 돌려줄지) */
    private boolean picked;
    private boolean cardVisible;
    private boolean fittedToMarkers;

    private final Runnable mapTick = new Runnable() {
        @Override
        public void run() {
            repository.refreshMarkers();
            handler.postDelayed(this, MAP_REFRESH_MS);
        }
    };

    private final Runnable shadowTick = new Runnable() {
        @Override
        public void run() {
            repository.refreshShadow();
            handler.postDelayed(this, SHADOW_REFRESH_MS);
        }
    };

    private final Runnable redrawTick = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, REDRAW_MS);
        }
    };

    /** 지도 화면을 여는 Intent. currentSensorNo 는 없으면 null */
    public static Intent createIntent(Context context, @Nullable Integer currentSensorNo) {
        Intent intent = new Intent(context, MapActivity.class);
        if (currentSensorNo != null) {
            intent.putExtra(EXTRA_CURRENT_SENSOR_NO, currentSensorNo.intValue());
        }
        return intent;
    }

    /** 결과 Intent 에서 고른 센서 번호. 없으면 null */
    @Nullable
    public static Integer selectedSensorNo(@Nullable Intent result) {
        if (result == null || !result.hasExtra(EXTRA_SENSOR_NO)) {
            return null;
        }
        return result.getIntExtra(EXTRA_SENSOR_NO, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureOsmdroid();
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_map);
        View root = findViewById(R.id.map_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.map_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        findViewById(R.id.map_open_results).setOnClickListener(v ->
                startActivity(SiteResultsActivity.createIntent(this, null)));

        banner = findViewById(R.id.map_banner);
        bannerText = findViewById(R.id.map_banner_text);
        retryButton = findViewById(R.id.map_retry);
        retryButton.setOnClickListener(v -> repository.refreshMarkers());

        detailCard = findViewById(R.id.map_detail_card);
        detailTitle = findViewById(R.id.map_detail_title);
        detailKind = findViewById(R.id.map_detail_kind);
        detailLocation = findViewById(R.id.map_detail_location);
        detailTemperature = findViewById(R.id.map_detail_temperature);
        detailMeasuredAt = findViewById(R.id.map_detail_measured_at);
        detailShadow = findViewById(R.id.map_detail_shadow);
        detailStale = findViewById(R.id.map_detail_stale);
        findViewById(R.id.map_detail_close).setOnClickListener(v -> {
            cardVisible = false;
            render();
        });
        findViewById(R.id.map_detail_results).setOnClickListener(v -> {
            if (selectedSensorNo != null) {
                startActivity(SiteResultsActivity.createIntent(this, selectedSensorNo));
            }
        });

        mapView = findViewById(R.id.map_view);
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        mapView.setTilesScaledToDpi(true);
        IMapController controller = mapView.getController();
        controller.setZoom(DEFAULT_ZOOM);
        controller.setCenter(CAMPUS);

        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey(STATE_SELECTED)) {
                selectedSensorNo = savedInstanceState.getInt(STATE_SELECTED);
            }
            picked = savedInstanceState.getBoolean(STATE_PICKED);
            cardVisible = savedInstanceState.getBoolean(STATE_CARD);
            if (picked && selectedSensorNo != null) {
                deliverResult(selectedSensorNo);
            }
        } else if (getIntent().hasExtra(EXTRA_CURRENT_SENSOR_NO)) {
            selectedSensorNo = getIntent().getIntExtra(EXTRA_CURRENT_SENSOR_NO, 0);
        }

        repository = SensorMapRepository.get(this);
    }

    /** osmdroid 는 지도 타일 서버에 앱을 밝히는 User-Agent 와 앱 전용 캐시 폴더가 필요하다 */
    private void configureOsmdroid() {
        Context context = getApplicationContext();
        org.osmdroid.config.IConfigurationProvider config = Configuration.getInstance();
        config.load(context, context.getSharedPreferences("osmdroid", MODE_PRIVATE));
        config.setUserAgentValue(context.getPackageName());
        File base = new File(context.getCacheDir(), "osmdroid");
        config.setOsmdroidBasePath(base);
        config.setOsmdroidTileCache(new File(base, "tiles"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        mapView.onResume();
        repository.addListener(this);
        render();
        // SM-1: 지도에 들어올 때 바로 요청, 이후 5분마다 / SM-3-1: 음영 목록은 30초마다
        handler.post(mapTick);
        handler.post(shadowTick);
        handler.postDelayed(redrawTick, REDRAW_MS);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(mapTick);
        handler.removeCallbacks(shadowTick);
        handler.removeCallbacks(redrawTick);
        repository.removeListener(this);
        mapView.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (selectedSensorNo != null) {
            outState.putInt(STATE_SELECTED, selectedSensorNo);
        }
        outState.putBoolean(STATE_PICKED, picked);
        outState.putBoolean(STATE_CARD, cardVisible);
    }

    @Override
    public void onSensorMapChanged() {
        render();
    }

    private void render() {
        Instant now = Instant.now();
        SensorMapModel model = repository.model();
        renderBanner(model.banner(now, repository.isMarkersLoading()));

        List<MapMarker> markers = model.markers();
        mapView.getOverlays().removeAll(markerOverlays);
        markerOverlays.clear();
        for (MapMarker m : markers) {
            Marker overlay = createOverlay(m, now);
            markerOverlays.add(overlay);
            mapView.getOverlays().add(overlay);
        }
        mapView.invalidate();
        if (!fittedToMarkers && !markers.isEmpty()) {
            fitToMarkers(markers);
        }
        renderDetail(selectedSensorNo == null ? null : model.marker(selectedSensorNo), now);
    }

    private void renderBanner(SensorMapModel.Banner state) {
        if (state.kind == SensorMapModel.Banner.Kind.NONE) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        bannerText.setText(state.text);
        retryButton.setVisibility(state.showRetry ? View.VISIBLE : View.GONE);
    }

    private Marker createOverlay(MapMarker m, Instant now) {
        boolean selected = selectedSensorNo != null && selectedSensorNo == m.sensorNo;
        SensorMarkerDrawable icon = new SensorMarkerDrawable(getResources(), m.sensorNo,
                SensorMarkers.isCourseSensor(m.sensorNo), Boolean.TRUE.equals(m.isShadow),
                SensorMarkers.isLongUnreceived(m, now), selected);
        Marker overlay = new Marker(mapView);
        overlay.setPosition(new GeoPoint(m.latitude, m.longitude));
        overlay.setIcon(icon);
        overlay.setAnchor(icon.anchorU(), icon.anchorV());
        overlay.setTitle(SensorDetailText.contentDescription(m, now));
        overlay.setInfoWindow(null);
        final int sensorNo = m.sensorNo;
        overlay.setOnMarkerClickListener((marker, map) -> {
            onMarkerSelected(sensorNo);
            return true;
        });
        return overlay;
    }

    /** SM-4: 지점을 고르고 상세 카드를 연다. 결과도 이 센서로 바꾼다 (B 를 누르면 B) */
    private void onMarkerSelected(int sensorNo) {
        selectedSensorNo = sensorNo;
        picked = true;
        cardVisible = true;
        deliverResult(sensorNo);
        render();
    }

    private void deliverResult(int sensorNo) {
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_SENSOR_NO, sensorNo));
    }

    private void renderDetail(@Nullable MapMarker m, Instant now) {
        if (!cardVisible || m == null) {
            detailCard.setVisibility(View.GONE);
            return;
        }
        detailCard.setVisibility(View.VISIBLE);
        detailTitle.setText(SensorDetailText.title(m));
        detailKind.setText(SensorDetailText.kind(m));
        detailLocation.setText(SensorDetailText.location(m));
        detailTemperature.setText(SensorDetailText.temperature(m));
        detailMeasuredAt.setText(SensorDetailText.measuredAt(m));
        detailShadow.setText(SensorDetailText.shadow(m));
        String stale = SensorDetailText.longUnreceived(m, now);
        detailStale.setVisibility(stale == null ? View.GONE : View.VISIBLE);
        detailStale.setText(stale);
    }

    /** 처음 데이터를 받으면 모든 마커가 보이게 맞춘다 (한 번만) */
    private void fitToMarkers(List<MapMarker> markers) {
        fittedToMarkers = true;
        final List<GeoPoint> points = new ArrayList<>();
        for (MapMarker m : markers) {
            points.add(new GeoPoint(m.latitude, m.longitude));
        }
        mapView.post(() -> {
            if (points.size() == 1 || mapView.getWidth() == 0) {
                mapView.getController().setCenter(points.get(0));
                return;
            }
            int padding = (int) (48 * getResources().getDisplayMetrics().density);
            mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, padding);
            if (mapView.getZoomLevelDouble() > MAX_FIT_ZOOM) {
                mapView.getController().setZoom(MAX_FIT_ZOOM);
            }
        });
    }
}
