package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import com.opensrc.cet.analysis.SensorRegistry;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.PetState;
import com.opensrc.cet.pet.PetEnvironment;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Projection;

/** Screen coordinates always come from the same MapLibre camera as the underlying roads. */
final class CampusMarkers extends View {
  private final PetArt art;
  private final int level;
  private final String costume;
  private final float dp;
  private final int primary;
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint pins = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final List<RectF> occupied = new ArrayList<>();
  private final double[] places, placePixels;
  /** 공용 API 1 에서 받은 센서 위치 (② SensorMapRepository). 응답이 바뀌면 setStations 로 교체 */
  private int[] sensorNos = new int[0];
  private double[] stations = new double[0], stationPixels = new double[0];
  private final String[] names;
  private MapLibreMap map;
  private LatLng pet;
  private PetEnvironment environment;
  private int selected;

  CampusMarkers(Context context, PetState state, List<MapMarker> sensors, int sensor, PetEnvironment env) {
    super(context);
    art = new PetArt(context);
    level = (int) state.level;
    costume = state.equippedCostume;
    selected = sensor;
    environment = env;
    dp = getResources().getDisplayMetrics().density;
    primary = context.getColor(R.color.cbnu_primary);
    text.setTextAlign(Paint.Align.CENTER);
    text.setStrokeJoin(Paint.Join.ROUND);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    setStations(sensors);
    JSONArray features = readPlaceFeatures(context);
    names = new String[features.length()];
    places = new double[names.length * 2];
    placePixels = new double[places.length];
    try {
      for (int i = 0; i < names.length; i++) {
        JSONObject feature = features.getJSONObject(i);
        names[i] = feature.getJSONObject("properties").getString("name");
        JSONArray point = feature.getJSONObject("geometry").getJSONArray("coordinates");
        places[i*2] = point.getDouble(1);
        places[i*2+1] = point.getDouble(0);
      }
    } catch (JSONException e) { throw new IllegalStateException("Invalid bundled place coordinates", e); }
  }

  private static JSONArray readPlaceFeatures(Context context) {
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
        context.getAssets().open("campus/places.geojson"), StandardCharsets.UTF_8))) {
      StringBuilder json = new StringBuilder();
      String line;
      while ((line = reader.readLine()) != null) json.append(line);
      return new JSONObject(json.toString()).getJSONArray("features");
    } catch (IOException | JSONException e) { throw new IllegalStateException("Invalid bundled place names", e); }
  }

  void setStations(List<MapMarker> sensors) {
    int[] numbers = new int[sensors.size()];
    double[] points = new double[numbers.length * 2];
    for (int i = 0; i < numbers.length; i++) {
      MapMarker m = sensors.get(i);
      numbers[i] = m.sensorNo;
      points[2*i] = m.latitude;
      points[2*i+1] = m.longitude;
    }
    sensorNos = numbers;
    stations = points;
    stationPixels = new double[points.length];
    invalidate();
  }

  void attach(MapLibreMap map) { this.map = map; invalidate(); }
  void setPet(LatLng point) { pet = point; invalidate(); }
  void select(int sensor, PetEnvironment env) { selected = sensor; environment = env; invalidate(); }

  int sensorAt(PointF tap) {
    if (map == null) return -1;
    map.getProjection().toScreenLocations(stations, stationPixels);
    double best = 24 * dp;
    int hit = -1;
    for (int i = 0; i < sensorNos.length; i++) {
      double d = Math.hypot(tap.x-stationPixels[i*2], tap.y-stationPixels[i*2+1]);
      if (d <= best) { best = d; hit = sensorNos[i]; }
    }
    return hit;
  }

  @Override protected void onDraw(Canvas c) {
    if (map == null) return;
    Projection projection = map.getProjection();
    projection.toScreenLocations(stations, stationPixels);
    PointF pos = pet == null ? null : projection.toScreenLocation(pet);
    occupied.clear();
    if (pos != null) occupied.add(new RectF(pos.x-30*dp, pos.y-70*dp, pos.x+30*dp, pos.y+2*dp));
    for (int i = 0; i < stations.length; i += 2) {
      float x = (float)stationPixels[i], y = (float)stationPixels[i+1];
      occupied.add(new RectF(x-17*dp,y-17*dp,x+17*dp,y+17*dp));
    }
    if (map.getCameraPosition().zoom >= 15.2) {
      projection.toScreenLocations(places, placePixels);
      drawPlaceNames(c);
    }
    drawStations(c);
    if (pos != null) art.draw(c, pos.x, pos.y-29*dp, 67*dp, level, costume, environment);
  }

  private void drawPlaceNames(Canvas c) {
    text.setTypeface(Typeface.DEFAULT);
    text.setTextSize(11*dp);
    for (int i=0; i<names.length; i++) {
      float x=(float)placePixels[i*2], y=(float)placePixels[i*2+1];
      if (x<0 || y<0 || x>getWidth() || y>getHeight()) continue;
      float halfWidth = text.measureText(names[i])/2 + 3*dp;
      RectF box = new RectF(x-halfWidth,y-8*dp,x+halfWidth,y+8*dp);
      boolean overlap = false;
      for (RectF reserved : occupied) {
        if (RectF.intersects(box,reserved)) { overlap=true; break; }
      }
      if (overlap) continue;
      occupied.add(box);
      float baseline = y-(text.ascent()+text.descent())/2;
      text.setStyle(Paint.Style.STROKE);
      text.setStrokeWidth(2.5f*dp);
      text.setColor(0xfffffdf7);
      c.drawText(names[i],x,baseline,text);
      text.setStyle(Paint.Style.FILL);
      text.setColor(0xff574e52);
      c.drawText(names[i],x,baseline,text);
    }
  }

  private void drawStations(Canvas c) {
    text.setTypeface(Typeface.DEFAULT_BOLD);
    text.setTextSize(11.5f*dp);
    text.setColor(Color.WHITE);
    text.setStyle(Paint.Style.FILL);
    for (int i=0; i<sensorNos.length; i++) {
      float x=(float)stationPixels[i*2], y=(float)stationPixels[i*2+1];
      pins.setColor(Color.WHITE); c.drawCircle(x,y,15*dp,pins);
      // SM-2: 선택 지점은 학교 색, 수업용 오픈소스 센서 5대는 청록, 나머지는 회색
      pins.setColor(sensorNos[i]==selected ? primary
          : SensorRegistry.isCourseSensor(sensorNos[i]) ? 0xff2b7a78 : 0xff665568);
      c.drawCircle(x,y,12.7f*dp,pins);
      c.drawText(String.valueOf(sensorNos[i]),x,y-(text.ascent()+text.descent())/2,text);
    }
  }
}
