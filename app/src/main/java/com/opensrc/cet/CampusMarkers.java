package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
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
import java.util.Set;
import java.util.HashSet;
import com.opensrc.cet.map.SensorMarkers;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Projection;

/** Screen coordinates always come from the same MapLibre camera as the underlying roads. */
final class CampusMarkers extends View {
  private final PetArt art;
  private final MapFoodNotice foodNotice;
  private long scheduledExpiry;
  private int level;
  private String costume;
  private int stars;
  private final float dp;
  private final int primary;
  private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Set<Integer> stale = new HashSet<>();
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
  private String bubbleTitle, bubbleValues;
  void bubble(String title, String values) {
    bubbleTitle = title;
    bubbleValues = values;
    invalidate();
  }
  private java.util.Set<Integer> quests = java.util.Collections.emptySet();
  private final java.util.Set<Integer> shadow = new java.util.HashSet<>();

  void quests(java.util.Set<Integer> numbers) { quests = numbers; invalidate(); }
  boolean petAt(PointF point) {
    if (pet == null || map == null) return false;
    PointF pos = map.getProjection().toScreenLocation(pet);
    return Math.abs(pos.x - point.x) <= 28 * dp
        && point.y >= pos.y - 63 * dp && point.y <= pos.y + 4 * dp;
  }

  CampusMarkers(Context context, PetState state, MapFoodNotice foodNotice, List<MapMarker> sensors, int sensor, PetEnvironment env) {
    super(context);
    art = new PetArt(context);
    this.foodNotice = foodNotice;
    level = (int) state.level;
    costume = state.equippedCostume;
    stars = state.stars(state.equippedCostume);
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
    stale.clear();
    shadow.clear();
    int[] numbers = new int[sensors.size()];
    double[] points = new double[numbers.length * 2];
    for (int i = 0; i < numbers.length; i++) {
      MapMarker m = sensors.get(i);
      numbers[i] = m.sensorNo;
      if (SensorMarkers.isLongUnreceived(m, java.time.Instant.now())) stale.add(m.sensorNo);
      if (Boolean.TRUE.equals(m.isShadow)) shadow.add(m.sensorNo);
      points[2*i] = m.latitude;
      points[2*i+1] = m.longitude;
    }
    sensorNos = numbers;
    stations = points;
    stationPixels = new double[points.length];
    invalidate();
  }

  void attach(MapLibreMap map) { this.map = map; invalidate(); }
  void updatePet(PetState state) {
    level = (int) state.level;
    costume = state.equippedCostume;
    stars = state.stars(state.equippedCostume);
    invalidate();
  }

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
    if (pos != null) {
      art.weather(c, pos.x-32*dp, pos.y-62*dp, 64*dp, 60*dp, environment, 8);
      if (art.draw(c, pos.x, pos.y-29*dp, 67*dp, level, costume, stars, environment)) postInvalidateDelayed(50);
      if (!drawFoodNotice(c, pos) && bubbleTitle != null) drawBubble(c, pos);
    }
  }

  private boolean drawFoodNotice(Canvas c, PointF pos) {
    if (pos.x < 0 || pos.x > getWidth() || pos.y < 0 || pos.y - 60 * dp > getHeight()) return false;
    long now = SystemClock.uptimeMillis();
    long amount = foodNotice.visibleAmount(now);
    if (amount == 0) return false;
    if (scheduledExpiry != foodNotice.expiresAt()) {
      scheduledExpiry = foodNotice.expiresAt();
      postInvalidateDelayed(scheduledExpiry - now);
    }

    String label = "🍓 +" + amount;
    text.setTypeface(Typeface.DEFAULT_BOLD);
    text.setTextSize(16 * dp);
    text.setColor(primary);
    float halfWidth = text.measureText(label) / 2 + 11 * dp;
    float x = Math.max(halfWidth, Math.min(getWidth() - halfWidth, pos.x));
    float bottom = Math.max(30 * dp, pos.y - 66 * dp);
    float radius = 15 * dp;
    pins.setColor(0xffe5c9d5);
    c.drawRoundRect(x-halfWidth, bottom-2*radius, x+halfWidth, bottom, radius, radius, pins);
    pins.setColor(0xfffffafb);
    c.drawRoundRect(x-halfWidth+dp, bottom-2*radius+dp, x+halfWidth-dp, bottom-dp, radius-dp, radius-dp, pins);
    c.drawText(label, x, bottom-radius-(text.ascent()+text.descent())/2, text);
    return true;
  }

  private void drawBubble(Canvas c, PointF pos) {
    text.setTypeface(Typeface.DEFAULT_BOLD);
    text.setTextSize(12 * dp);
    float width = Math.max(text.measureText(bubbleTitle), text.measureText(bubbleValues)) + 20 * dp;
    float x = Math.max(width / 2, Math.min(getWidth() - width / 2, pos.x));
    float y = pos.y - 66 * dp;
    if (y < 40 * dp) y = pos.y + 46 * dp;
    pins.setColor(0xfffcf5f7);
    c.drawRoundRect(x - width/2, y - 37*dp, x + width/2, y, 10*dp, 10*dp, pins);
    text.setColor(primary);
    c.drawText(bubbleTitle, x, y - 22*dp, text);
    c.drawText(bubbleValues, x, y - 6*dp, text);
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
      if (stale.contains(sensorNos[i])) {
        float width = text.measureText("장기 미수신") / 2 + 4*dp;
        pins.setColor(0xff514c52);
        c.drawRoundRect(x-width,y+16*dp,x+width,y+32*dp,4*dp,4*dp,pins);
        c.drawText("장기 미수신",x,y+28*dp,text);
      }
      if (shadow.contains(sensorNos[i])) {
        pins.setColor(0xff865600);
        c.drawCircle(x-12*dp, y+12*dp, 7*dp, pins);
        c.drawText("+", x-12*dp, y+16*dp, text);
      }
      if (quests.contains(sensorNos[i])) {
        pins.setColor(primary);
        c.drawCircle(x+12*dp, y-12*dp, 8*dp, pins);
        c.drawText("!", x+12*dp, y-8*dp, text);
      }
    }
  }
}
