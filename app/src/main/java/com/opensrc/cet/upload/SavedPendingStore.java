package com.opensrc.cet.upload;

import android.content.Context;
import android.content.SharedPreferences;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 앱을 껐다 켜도 남는 미완료 수집 보관소 (계약서 v1.5.1-r3 §05: 최초 수집 후 24시간까지).
 * 기록 전체를 JSON 문자열 하나로 저장한다. 처음 만든 UUID·공용 id 를 그대로 되살린다.
 *
 * <p>앱에서는 {@link #of(Context)} 로 만든다. 단위 테스트는 {@link Text} 를 메모리로 바꿔 끼운다.
 */
public final class SavedPendingStore implements PendingStore {

    /** 문자열 하나를 읽고 쓰는 저장 칸 */
    public interface Text {
        String read();

        void write(String value);
    }

    static final String PREFS = "cet.pending_collections";
    static final String KEY = "records";

    private final Text text;
    private final Map<UUID, PendingCollection> map = new LinkedHashMap<>();

    public SavedPendingStore(Text text) {
        this.text = Objects.requireNonNull(text, "text");
        load();
    }

    /** SharedPreferences 에 저장하는 보관소 */
    public static SavedPendingStore of(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new SavedPendingStore(new Text() {
            @Override
            public String read() {
                return prefs.getString(KEY, null);
            }

            @Override
            public void write(String value) {
                prefs.edit().putString(KEY, value).apply();
            }
        });
    }

    @Override
    public synchronized void put(PendingCollection record) {
        map.put(record.collectionId(), record);
        save();
    }

    @Override
    public synchronized void remove(UUID collectionId) {
        if (map.remove(collectionId) != null) {
            save();
        }
    }

    @Override
    public synchronized List<PendingCollection> all() {
        return new ArrayList<>(map.values());
    }

    // ── 저장 형식 ───────────────────────────────────────────────

    private void load() {
        String saved = text.read();
        if (saved == null || saved.isEmpty()) {
            return;
        }
        try {
            JSONArray arr = new JSONArray(saved);
            for (int i = 0; i < arr.length(); i++) {
                try {
                    PendingCollection r = fromJson(arr.getJSONObject(i));
                    map.put(r.collectionId(), r);
                } catch (JSONException | RuntimeException broken) {
                    // 깨진 한 건은 건너뛴다 (나머지는 살린다)
                }
            }
        } catch (JSONException broken) {
            // 저장 내용 전체가 깨졌으면 빈 대기열로 시작한다
        }
    }

    private void save() {
        JSONArray arr = new JSONArray();
        try {
            for (PendingCollection r : map.values()) {
                arr.put(toJson(r));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        text.write(arr.toString());
    }

    static JSONObject toJson(PendingCollection r) throws JSONException {
        CollectionInput d = r.draft;
        Measurement m = d.measurement;
        JSONObject measurement = new JSONObject()
                .put("sensorNo", m.sensorNo)
                .put("sensorMac", m.sensorMac)
                .put("measuredAt", m.measuredAt.toString())
                .put("collectedAt", m.collectedAt.toString())
                .put("rssiDbm", m.rssiDbm)
                .put("temperatureC", nullable(m.temperatureC))
                .put("humidityRh", nullable(m.humidityRh))
                .put("co2Ppm", nullable(m.co2Ppm))
                .put("eco2Ppm", nullable(m.eco2Ppm))
                .put("aqi", nullable(m.aqi))
                .put("tvocPpb", nullable(m.tvocPpb));
        return new JSONObject()
                .put("collectionId", d.collectionId.toString())
                .put("userId", d.userId.toString())
                .put("windowId", d.windowId.toString())
                .put("windowStartAt", d.windowStartAt.toString())
                .put("candidateSensorNo", nullable(d.candidateSensorNo))
                .put("measurement", measurement)
                .put("deviceId", r.deviceId)
                .put("state", r.state.name())
                .put("route", r.route.name())
                .put("publicId", nullable(r.publicId));
    }

    static PendingCollection fromJson(JSONObject o) throws JSONException {
        JSONObject m = o.getJSONObject("measurement");
        Measurement measurement = new Measurement(
                m.getInt("sensorNo"),
                m.getString("sensorMac"),
                Instant.parse(m.getString("measuredAt")),
                Instant.parse(m.getString("collectedAt")),
                m.getInt("rssiDbm"),
                optDouble(m, "temperatureC"),
                optDouble(m, "humidityRh"),
                optInt(m, "co2Ppm"),
                optInt(m, "eco2Ppm"),
                optInt(m, "aqi"),
                optInt(m, "tvocPpb"));
        PublicRoute route = PublicRoute.valueOf(o.getString("route"));
        Long publicId = o.isNull("publicId") ? null : o.getLong("publicId");
        CollectionInput draft = new CollectionInput(
                UUID.fromString(o.getString("collectionId")),
                UUID.fromString(o.getString("userId")),
                UUID.fromString(o.getString("windowId")),
                Instant.parse(o.getString("windowStartAt")),
                optInt(o, "candidateSensorNo"),
                measurement,
                route,
                publicId);
        return new PendingCollection(draft, o.getString("deviceId"),
                PendingCollection.State.valueOf(o.getString("state")), route, publicId);
    }

    private static Object nullable(Object value) {
        return value == null ? JSONObject.NULL : value;
    }

    private static Double optDouble(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getDouble(key);
    }

    private static Integer optInt(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getInt(key);
    }
}
