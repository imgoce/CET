package com.opensrc.cet;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import com.opensrc.cet.analysis.BleMeasurementParser;
import com.opensrc.cet.analysis.CollectionWindowSelector;
import com.opensrc.cet.data.MapMarker;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.upload.CollectionUploader;
import com.opensrc.cet.upload.DeviceId;
import com.opensrc.cet.upload.SavedPendingStore;
import com.opensrc.cet.upload.PendingCollection;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.PublicRoute;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/**
 * 실제 BLE 수집 (DC-1~DC-6). 화면이 열려 있는 동안만 스캔한다.
 *
 * <p>스캔 시작 시각부터 10초씩 겹치지 않는 구간으로 나눈다. 구간이 끝나면 ⑤ CollectionWindowSelector 로
 * 센서당 1건과 기여 후보(기기 GPS 와 가장 가까운 수신 센서)를 고르고, ③ CollectionUploader 로 공용 API 2 와
 * 팀 DB 에 저장한다. 네트워크 실패분은 기기에 보관했다가 다음 실행 때 retryPending 으로 다시 보낸다.
 */
final class BleScan {
  static final ParcelUuid SERVICE = ParcelUuid.fromString("0000181A-0000-1000-8000-00805F9B34FB");
  private static final long WINDOW_MS = 10_000;

  /** 화면에 전달할 이벤트 */
  interface Host {
    UUID userId();

    /** 최근 기기 위치. 없으면 null (그 구간은 기여 후보 없음) */
    Location fix();

    List<MapMarker> sites();

    /** 펫 환경에 반영할 수신값 */
    void observed(Measurement m);

    /** 팀 DB 저장 성공 응답. 잔액·잔여 횟수를 바로 반영하고 새 지급이 있으면 2초 알린다 (RW-7, NF-2) */
    void credited(com.opensrc.cet.data.CollectionResult result);

    void changed();
  }

  private final Context context;
  private final Host host;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final BleMeasurementParser<Measurement> parser = new BleMeasurementParser<>(Measurement::new);
  private final CollectionWindowSelector<Measurement> selector =
      new CollectionWindowSelector<>(m -> m.sensorNo, m -> m.measuredAt, m -> m.collectedAt, m -> m.rssiDbm);
  private final CollectionUploader uploader;
  private final List<Measurement> buffer = new ArrayList<>();
  /** 화면 표시용: 센서별 마지막 수신 */
  final Map<Integer, Measurement> visible = new TreeMap<>();

  /**
   * 이 폰에서 이미 전송한 (센서, 측정시각)과 공용 경로. 기여 여부와 상관없이 한 번 보낸 측정은 공용 서버에 다시 보내지 않는다.
   * 센서가 다음 측정을 하기 전까지 같은 값을 반복 광고해도, 앱을 다시 켜도 공용 서버에 중복 기록이 쌓이지 않게 한다.
   * 값이 null 이면 아직 공용 결과를 받지 못한 측정이다.
   */
  private final Map<String, Published> sent = new HashMap<>();
  /** 사용자별 승인 이력과 전송 이력을 보관하는 기기 저장소 */
  private final android.content.SharedPreferences history;
  /** 이력 보관 기간. 측정 시각 기준이며, 센서는 그 사이 새 측정을 만든다 */
  private static final java.time.Duration HISTORY_KEEP = java.time.Duration.ofHours(48);

  /** 팀 DB 까지 저장된 측정의 공용 경로 */
  private static final class Published {
    final PublicRoute route;
    final Long publicId;

    Published(PublicRoute route, Long publicId) {
      this.route = route;
      this.publicId = publicId;
    }
  }
  /** 진단: 이번 수집에서 받은 모든 BLE 광고 수와, 센서 후보인데 버려진 광고 (MAC → 사유) */
  int rawSeen;
  final Map<String, String> rejected = new LinkedHashMap<>();
  /** 화면 표시용: 센서별 실제 BLE 이름 (DC-4) */
  final Map<Integer, String> names = new HashMap<>();
  /** 이번 수집에서 전송한 측정 수와, 그중 서버가 개인 기여로 승인한 수 */
  int sentCount, creditedCount;
  private final Set<UUID> sessionCollections = new HashSet<>();
  /** 마지막 유효 패킷을 받은 시각 (EX-3 30초 미수신 안내) */
  long lastSignal;

  boolean active;
  int completed;
  long windowStartClock;
  Instant windowStart;
  List<Integer> recentSensors = Collections.emptyList();
  Integer recentNearestSensor;
  String transfer = "";
  String problem;
  private BluetoothLeScanner scanner;

  private final ScanCallback callback =
      new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
          accept(r);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
          for (ScanResult r : results) accept(r);
        }

        @Override
        public void onScanFailed(int errorCode) {
          problem = "스캔을 시작하지 못했어요 (오류 " + errorCode + "). 잠시 뒤 다시 시도해 주세요.";
          stopInternal();
          host.changed();
        }
      };

  private final Runnable closeWindow =
      new Runnable() {
        public void run() {
          if (!active) return;
          Instant start = windowStart;
          windowStart = start.plusMillis(WINDOW_MS);
          windowStartClock += WINDOW_MS;
          handler.postDelayed(this, WINDOW_MS);
          close(start, windowStart);
        }
      };

  BleScan(Context c, Host host) {
    context = c.getApplicationContext();
    this.host = host;
    history = context.getSharedPreferences("ble_history", 0);
    loadSent();
    uploader =
        new CollectionUploader(
            AppServices.publicApi()::upload,
            AppServices.teamDb()::commitCollection,
            SavedPendingStore.of(context),
            (task, delay) -> handler.postDelayed(task, delay.toMillis()),
            Clock.systemUTC(),
            false);
  }

  /** Android 12 이상은 BLUETOOTH_SCAN, 그 이하는 위치 권한으로 스캔한다 */
  static String[] permissions() {
    return Build.VERSION.SDK_INT >= 31
        ? new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.ACCESS_FINE_LOCATION}
        : new String[] {Manifest.permission.ACCESS_FINE_LOCATION};
  }

  static boolean permitted(Context c) {
    for (String p : permissions()) {
      if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
    }
    return true;
  }

  BluetoothAdapter adapter() {
    BluetoothManager m = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
    return m == null ? null : m.getAdapter();
  }

  boolean bluetoothOn() {
    BluetoothAdapter a = adapter();
    return a != null && a.isEnabled();
  }

  /** 기기에 남은 미완료 전송을 다시 보낸다 (앱 시작 시) */
  void retryPending() {
    uploader.retryPending(this::onUpload);
  }

  @SuppressWarnings("MissingPermission")
  void start() {
    if (active) return;
    problem = null;
    if (!permitted(context)) {
      problem = "블루투스 스캔 권한이 필요해요.";
      return;
    }
    BluetoothAdapter a = adapter();
    if (a == null) {
      problem = "이 기기는 블루투스를 지원하지 않아요.";
      return;
    }
    if (!a.isEnabled()) {
      problem = "블루투스가 꺼져 있어요. 켠 뒤 다시 시작해 주세요.";
      return;
    }
    scanner = a.getBluetoothLeScanner();
    if (scanner == null) {
      problem = "블루투스 스캐너를 열지 못했어요.";
      return;
    }
    buffer.clear();
    visible.clear();
    rejected.clear();
    rawSeen = 0;
    completed = 0;
    sentCount = 0;
    creditedCount = 0;
    sessionCollections.clear();
    recentSensors = Collections.emptyList();
    recentNearestSensor = null;
    transfer = "";
    ScanSettings settings =
        new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
    try {
      scanner.startScan(null, settings, callback);
    } catch (SecurityException e) {
      problem = "블루투스 스캔 권한이 필요해요.";
      return;
    }
    active = true;
    windowStart = Instant.now();
    windowStartClock = android.os.SystemClock.elapsedRealtime();
    lastSignal = windowStartClock;
    handler.postDelayed(closeWindow, WINDOW_MS);
    // EX-1: 스캔 중 블루투스가 꺼지면 수집을 멈추고 켜기 안내를 띄운다
    context.registerReceiver(bluetoothState,
        new android.content.IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
    receiverOn = true;
  }

  private boolean receiverOn;
  private final android.content.BroadcastReceiver bluetoothState =
      new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, android.content.Intent intent) {
          int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
          if (active && (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF)) {
            stopInternal();
            problem = "블루투스가 꺼져 수집을 멈췄어요. 블루투스를 켠 뒤 다시 시작해 주세요.";
            host.changed();
          }
        }
      };

  /** EX-3: 수집 중 30초 동안 유효 패킷이 없었는지 */
  boolean silent() {
    return active && android.os.SystemClock.elapsedRealtime() - lastSignal >= 30_000;
  }

  /** 중지 시 끝나지 않은 구간은 버린다 */
  void stop() {
    if (!active) return;
    stopInternal();
  }

  @SuppressWarnings("MissingPermission")
  private void stopInternal() {
    active = false;
    handler.removeCallbacks(closeWindow);
    if (receiverOn) {
      try {
        context.unregisterReceiver(bluetoothState);
      } catch (IllegalArgumentException ignored) {
        // 이미 해제됨
      }
      receiverOn = false;
    }
    if (scanner != null) {
      try {
        if (bluetoothOn()) scanner.stopScan(callback);
      } catch (SecurityException | IllegalStateException ignored) {
        // 권한 회수·블루투스 꺼짐: 이미 멈춘 상태
      }
    }
    scanner = null;
    buffer.clear();
  }

  /** 현재 구간 경과 초 (0~10) */
  int seconds() {
    if (!active) return 0;
    long ms = android.os.SystemClock.elapsedRealtime() - windowStartClock;
    return (int) Math.max(0, Math.min(10, ms / 1000));
  }

  @SuppressWarnings("MissingPermission")
  private void accept(ScanResult r) {
    if (!active || r == null) return;
    ScanRecord record = r.getScanRecord();
    if (record == null) return;
    String name = record.getDeviceName();
    if (name == null) {
      try {
        name = r.getDevice().getName();
      } catch (SecurityException ignored) {
        // BLUETOOTH_CONNECT 가 없으면 광고 이름만 쓴다
      }
    }
    byte[] data = record.getServiceData(SERVICE);
    rawSeen++;
    Optional<Measurement> m =
        parser.parse(name, data, r.getDevice().getAddress(), r.getRssi(), Instant.now());
    if (!m.isPresent()) {
      note(name, data, r);
      return;
    }
    rejected.remove(r.getDevice().getAddress());
    buffer.add(m.get());
    visible.put(m.get().sensorNo, m.get());
    names.put(m.get().sensorNo, name);
    lastSignal = android.os.SystemClock.elapsedRealtime();
    host.changed();
  }

  /**
   * 진단용: 센서처럼 보이는 광고(0x181A 데이터가 있거나 이름이 opensrc·sensor 로 시작)가 왜 버려졌는지
   * 기기 MAC 별 마지막 사유를 남긴다. 수집 화면 하단에 표시한다.
   */
  private void note(String name, byte[] data, ScanResult r) {
    boolean looksLikeSensor = data != null
        || (name != null && (name.startsWith("opensrc") || name.startsWith("sensor")));
    if (!looksLikeSensor) return;
    String reason;
    if (!com.opensrc.cet.analysis.SensorRegistry.fromBleName(name).isPresent()) {
      reason = "이름 형식 불일치";
    } else if (data == null) {
      reason = "0x181A 데이터 없음";
    } else if (r.getRssi() < -85) {
      reason = "신호 약함";
    } else {
      reason = "길이·값 범위 불일치";
    }
    StringBuilder hex = new StringBuilder();
    if (data != null) for (byte b : data) hex.append(String.format(Locale.ROOT, "%02X", b));
    if (rejected.size() >= 8 && !rejected.containsKey(r.getDevice().getAddress())) return;
    rejected.put(r.getDevice().getAddress(),
        "'" + name + "'  " + r.getRssi() + " dBm  · " + reason
            + "\n  " + (data == null ? "데이터 없음" : data.length + "바이트 " + hex));
    host.changed();
  }

  /** 진단 문구: 받은 광고 수와 버려진 센서 후보 광고 */
  String diagnostics() {
    StringBuilder s = new StringBuilder("받은 BLE 광고 " + rawSeen + "건");
    if (rawSeen == 0 && active) {
      s.append("\n광고가 하나도 안 들어와요. 폰 설정의 '위치'(GPS)와 근처 기기 권한을 켜 주세요.");
    }
    for (String line : rejected.values()) s.append("\n\n").append(line);
    return s.toString();
  }

  /**
   * 완료된 10초 구간 처리 (§06).
   *
   * <ul>
   *   <li>펫 표시: 이 구간에 실제 받은 유효 센서 중 GPS 최근접의 마지막 수신값 (반복 광고 포함)</li>
   *   <li>기여 후보: 서버가 이미 승인한 (센서, 측정시각)을 뺀 측정 중 GPS 최근접 1곳</li>
   *   <li>전송: 아직 보내지 않은 측정만 공용 API 2 → 팀 DB. 이미 보낸 측정이 후보가 되면 팀 DB 에만
   *       처음 받은 공용 id 로 다시 저장해 기여를 신청한다 (공용 서버 중복 기록 없음)</li>
   * </ul>
   */
  private void close(Instant start, Instant closedAt) {
    List<Measurement> window = new ArrayList<>();
    for (Measurement m : buffer) {
      if (!m.collectedAt.isBefore(start) && m.collectedAt.isBefore(closedAt)) window.add(m);
    }
    buffer.removeIf(m -> m.collectedAt.isBefore(closedAt));
    completed++;
    Location fix = host.fix();
    UUID user = host.userId();
    Set<String> credited = creditedFor(user);
    Optional<CollectionWindowSelector.Selection<Measurement>> picked =
        selector.select(start, closedAt, window,
            (sensor, measuredAt) -> credited.contains(key(sensor, measuredAt)),
            fix == null ? null : fix.getLatitude(), fix == null ? null : fix.getLongitude(),
            host.sites());
    TreeSet<Integer> heard = new TreeSet<>();
    for (Measurement m : window) heard.add(m.sensorNo);
    recentSensors = new ArrayList<>(heard);
    Optional<Measurement> observation = picked.flatMap(CollectionWindowSelector.Selection::petObservation);
    recentNearestSensor = observation.map(m -> m.sensorNo).orElse(null);
    // 펫은 반복 광고여도 실제 수신값으로 갱신한다 (§10). 업로드 응답을 기다리지 않는다.
    observation.ifPresent(host::observed);
    if (!picked.isPresent() || heard.isEmpty()) {
      host.changed();
      return;
    }
    CollectionWindowSelector.Selection<Measurement> s = picked.get();
    Integer candidate = s.candidateSensorNo().isPresent() ? s.candidateSensorNo().getAsInt() : null;
    List<Measurement> fresh = new ArrayList<>();
    Measurement resubmit = null;
    for (Measurement m : s.measurements()) {
      String k = key(m.sensorNo, m.measuredAt);
      if (!sent.containsKey(k)) {
        fresh.add(m);
      } else if (candidate != null && m.sensorNo == candidate && sent.get(k) != null) {
        resubmit = m;   // 표본으로 보낸 측정이 이번에 후보가 됨 → 팀 DB 에만 기여 신청
      }
    }
    if (fresh.isEmpty() && resubmit == null) {
      host.changed();
      return;
    }
    if (user == null) {
      host.changed();
      return;
    }
    transfer = "전송 중…";
    String device = DeviceId.get(context);
    UUID windowId = UUID.randomUUID();
    for (Measurement m : fresh) {
      markSent(key(m.sensorNo, m.measuredAt), null);   // 공용 결과가 오기 전에도 다시 보내지 않는다
      sentCount++;
      UUID collection = UUID.randomUUID();
      sessionCollections.add(collection);
      uploader.submit(new CollectionInput(collection, user, windowId, start, candidate, m,
          PublicRoute.UPLOADED, null), device, this::onUpload);
    }
    if (resubmit != null) {
      Published first = sent.get(key(resubmit.sensorNo, resubmit.measuredAt));
      UUID collection = UUID.randomUUID();
      sessionCollections.add(collection);
      uploader.submitPublished(new CollectionInput(collection, user, windowId, start, candidate,
          resubmit, first.route, first.publicId), device, first.route, first.publicId, this::onUpload);
    }
    host.changed();
  }

  private static String key(int sensor, Instant measuredAt) {
    return sensor + "@" + measuredAt;
  }

  /** 보관 기간이 지난 이력인지 (키의 측정 시각 기준) */
  private static boolean stale(String key) {
    int at = key.indexOf('@');
    if (at < 0) return true;
    int end = key.indexOf('|', at);
    try {
      Instant measured = Instant.parse(end < 0 ? key.substring(at + 1) : key.substring(at + 1, end));
      return measured.isBefore(Instant.now().minus(HISTORY_KEEP));
    } catch (java.time.format.DateTimeParseException e) {
      return true;
    }
  }

  /**
   * 서버가 이 사용자의 개인 기여로 승인한 (센서, 측정시각). 기여 후보에서 먼저 제외한다 (§06-3).
   * 사용자마다 따로 보관하므로 같은 폰에서 계정을 바꿔도 다른 사용자의 이력이 섞이지 않는다.
   */
  private Set<String> creditedFor(UUID user) {
    if (user == null) return Collections.emptySet();
    return new HashSet<>(history.getStringSet("credited." + user, Collections.emptySet()));
  }

  private void addCredited(UUID user, String key) {
    Set<String> keys = creditedFor(user);
    keys.removeIf(BleScan::stale);
    keys.add(key);
    history.edit().putStringSet("credited." + user, keys).apply();
  }

  private void loadSent() {
    for (String entry : history.getStringSet("sent", Collections.emptySet())) {
      if (stale(entry)) continue;
      String[] part = entry.split("\\|", -1);
      if (part.length != 3) continue;
      sent.put(part[0], part[1].isEmpty() ? null
          : new Published(PublicRoute.valueOf(part[1]), part[2].isEmpty() ? null : Long.valueOf(part[2])));
    }
  }

  private void markSent(String key, Published published) {
    sent.put(key, published);
    Set<String> entries = new HashSet<>();
    for (Map.Entry<String, Published> e : sent.entrySet()) {
      if (stale(e.getKey())) continue;
      Published p = e.getValue();
      entries.add(e.getKey() + "|" + (p == null ? "" : p.route.name()) + "|"
          + (p == null || p.publicId == null ? "" : p.publicId));
    }
    sent.keySet().removeIf(BleScan::stale);
    history.edit().putStringSet("sent", entries).apply();
  }

  /** 전송 결과. "저장"(표본 전송 완료)과 "기여 인정"(서버 승인)을 구분해 보여 준다 */
  private void onUpload(PendingCollection record, CollectionUploader.Outcome outcome,
      CollectionResult r, String error) {
    Measurement m = record.draft.measurement;
    int sensor = m.sensorNo;
    String k = key(sensor, m.measuredAt);
    boolean currentSession = sessionCollections.contains(record.draft.collectionId);
    String status;
    switch (outcome) {
      case SAVED:
        // 팀 DB 까지 저장된 측정의 공용 경로를 기억해 두면, 나중에 후보가 될 때 공용 재전송 없이 기여를 신청한다
        if (sent.containsKey(k)) markSent(k, new Published(record.route, record.publicId));
        // 승인은 요청을 보낸 사용자의 이력에만 남긴다. 계정을 바꾼 뒤 늦게 온 응답도 원래 사용자에게 반영한다
        boolean mine = record.draft.userId.equals(host.userId());
        if (r != null && r.credited) {
          addCredited(record.draft.userId, k);
          if (currentSession && mine && !r.replayed) creditedCount++;
        }
        status = "";
        if (r != null && mine) host.credited(r);
        break;
      case QUEUED_PUBLIC:
        status = "센서 " + sensor + " · 전송 대기";
        break;
      case PUBLIC_UNKNOWN:
        status = "센서 " + sensor + " · 공용 저장 확인 필요";
        break;
      case PUBLIC_INPUT_ERROR:
        status = "센서 " + sensor + " · 측정값 오류";
        break;
      case QUEUED_TEAM_DB:
        status = "센서 " + sensor + " · 저장 대기";
        break;
      case REJECTED:
        status = "센서 " + sensor + " · 저장 거절";
        break;
      case EXPIRED:
        status = "센서 " + sensor + " · 전송 기한 만료";
        break;
      default:
        throw new AssertionError(outcome);
    }
    if (currentSession) transfer = status;
    host.changed();
  }
}
