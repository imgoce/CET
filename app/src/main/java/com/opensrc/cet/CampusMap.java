package com.opensrc.cet;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.PetState;
import com.opensrc.cet.pet.PetEnvironment;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;

/** The offline map and overlays share one projection and one camera. */
final class CampusMap {
  private static final LatLng CENTER = new LatLng(36.6296, 127.4566);
  static final LatLngBounds COVERAGE = LatLngBounds.from(36.643, 127.470, 36.616, 127.442);
  private final MapView view;
  private final CampusMarkers markers;
  private final float density;
  private final IntConsumer onStation;
  private final Runnable onExplore, onPet;
  private MapLibreMap map;
  private LatLng fix;
  private boolean following, started, resumed, closed;

  CampusMap(FrameLayout host, Bundle previous, boolean follow, PetState state, MapFoodNotice foodNotice, List<MapMarker> sensors,
      int sensor, PetEnvironment env, IntConsumer onStation, Runnable onPet, Runnable onExplore) {
    Context context = host.getContext();
    MapLibre.getInstance(context);
    this.onStation = onStation;
    this.onPet = onPet;
    this.onExplore = onExplore;
    this.following = follow;
    markers = new CampusMarkers(context, state, foodNotice, sensors, sensor, env);
    density = context.getResources().getDisplayMetrics().density;
    MapLibreMapOptions options = MapLibreMapOptions.createFromAttributes(context)
        .camera(new CameraPosition.Builder().target(CENTER).zoom(16.3).build())
        .minZoomPreference(14.8).maxZoomPreference(19.5).rotateGesturesEnabled(false)
        .tiltGesturesEnabled(false).compassEnabled(false).logoEnabled(false)
        .attributionEnabled(false).textureMode(true).foregroundLoadColor(0xfff4f0e8);
    view = new MapView(context, options);
    host.addView(view, new FrameLayout.LayoutParams(-1, -1));
    view.onCreate(previous);
    host.addView(markers, new FrameLayout.LayoutParams(-1, -1));
    addCredit(host);
    view.getMapAsync(this::onReady);
  }

  private void addCredit(FrameLayout host) {
    TextView credit = new TextView(host.getContext());
    credit.setText("© OpenStreetMap contributors");
    credit.setTextSize(11);
    credit.setTextColor(0xff474143);
    credit.setBackgroundColor(0xebfffdf7);
    credit.setPadding(dp(5), dp(2), dp(5), dp(2));
    credit.setContentDescription("지도 출처 및 라이선스");
    credit.setOnClickListener(v -> showCredits(v.getContext()));
    host.addView(credit, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
  }

  static void showCredits(Context context) {
    String details = "지도 데이터 © OpenStreetMap contributors\nOpen Database License (ODbL) 1.0\n"
        + "https://www.openstreetmap.org/copyright\nhttps://opendatacommons.org/licenses/odbl/1-0/\n\n"
        + "개신캠퍼스와 주변 구역의 건물·보행로·지명을 앱에 저장했습니다.\n지도 엔진: MapLibre Native.";
    ActionButtonStyle.show(new AlertDialog.Builder(context).setTitle("오프라인 지도 정보").setMessage(details)
        .setPositiveButton("닫기", null).create());
  }

  private int dp(float value) { return Math.round(value * density); }

  private void onReady(MapLibreMap ready) {
    if (closed) return;
    map = ready;
    map.setLatLngBoundsForCameraTarget(COVERAGE);
    map.addOnCameraMoveStartedListener(reason -> {
      if (!closed && following && reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
        following = false;
        onExplore.run();
      }
    });
    map.addOnMapClickListener(this::pickSensor);
    map.addOnCameraMoveListener(markers::postInvalidateOnAnimation);
    map.addOnCameraIdleListener(markers::invalidate);
    map.setStyle(new Style.Builder().fromUri("asset://campus/style.json"), loaded -> {
      if (closed) return;
      markers.attach(ready);
      placePet();
    });
  }

  private boolean pickSensor(LatLng tap) {
    android.graphics.PointF point = map.getProjection().toScreenLocation(tap);
    if (markers.petAt(point)) { onPet.run(); return true; }
    int number = markers.sensorAt(point);
    if (number < 0) return false;
    onStation.accept(number);
    return true;
  }

  void bubble(String title, String values) { markers.bubble(title, values); }

  void refreshMarkers() { markers.invalidate(); }

  void quests(java.util.Set<Integer> numbers) { markers.quests(numbers); }

  void updatePet(PetState state) { markers.updatePet(state); }

  void select(int sensor, PetEnvironment env) { markers.select(sensor, env); }

  void setStations(List<MapMarker> sensors) { markers.setStations(sensors); }

  void setPosition(LatLng point) {
    if (Objects.equals(fix, point)) return;
    fix = point;
    placePet();
  }

  private void placePet() {
    LatLng visible = fix != null && COVERAGE.contains(fix) ? fix : null;
    markers.setPet(visible);
    if (following && visible != null && map != null) center(visible);
  }

  void follow() {
    following = true;
    if (map != null && fix != null) center(COVERAGE.contains(fix) ? fix : CENTER);
  }

  private void center(LatLng point) { map.moveCamera(CameraUpdateFactory.newLatLng(point)); }

  void zoom(boolean in) {
    if (map != null) map.moveCamera(in ? CameraUpdateFactory.zoomIn() : CameraUpdateFactory.zoomOut());
  }

  Bundle save() { Bundle state = new Bundle(); view.onSaveInstanceState(state); return state; }
  void start() { if (!started) { view.onStart(); started = true; } }
  void resume() { start(); if (!resumed) { view.onResume(); resumed = true; } }
  void pause() { if (resumed) { view.onPause(); resumed = false; } }
  void stop() { pause(); if (started) { view.onStop(); started = false; } }
  void lowMemory() { view.onLowMemory(); }
  void close() {
    closed = true;
    stop();
    view.onDestroy();
    markers.attach(null);
    map = null;
  }
}
