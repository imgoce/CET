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
import com.opensrc.cet.upload.WindowDispatcher;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/**
 * 실제 BLE 수집 (DC-1~DC-6). 화면이 열려 있는 동안만 스캔한다.
 *
 * <p>스캔 시작 시각부터 10초씩 겹치지 않는 구간으로 나눈다. 구간이 끝나면 ⑤ CollectionWindowSelector 로
 * 센서당 1건과 기여 후보(기기 GPS 와 가장 가까운 수신 센서)를 고르고, ③ WindowDispatcher 로 공용 API 2 와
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

    /** 기여가 인정되어 먹이가 바뀌었을 수 있다 */
    void credited(com.opensrc.cet.data.CollectionResult result);

    void changed();
  }

  private final Context context;
  private final Host host;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final BleMeasurementParser<Measurement> parser = new BleMeasurementParser<>(Measurement::new);
  private final CollectionWindowSelector<Measurement> selector =
      new CollectionWindowSelector<>(m -> m.sensorNo, m -> m.measuredAt, m -> m.collectedAt, m -> m.rssiDbm);
  private final WindowDispatcher dispatcher;
  private final CollectionUploader uploader;
  private final List<Measurement> buffer = new ArrayList<>();
  /** 화면 표시용: 센서별 마지막 수신 */
  final Map<Integer, Measurement> visible = new TreeMap<>();

  /**
   * 이번 실행에서 이미 전송한 (센서, 측정시각). 기여 여부와 상관없이 한 번 보낸 측정은 다시 보내지 않는다.
   * 센서가 다음 측정을 하기 전까지 같은 값을 반복 광고해도 공용 서버에 중복 기록이 쌓이지 않게 한다.
   */
  private final Set<String> sent = new HashSet<>();
  /** 진단: 이번 수집에서 받은 모든 BLE 광고 수와, 센서 후보인데 버려진 광고 (MAC → 사유) */
  int rawSeen;
  final Map<String, String> rejected = new LinkedHashMap<>();

  boolean active;
  int completed;
  long windowStartClock;
  Instant windowStart;
  String result = "아직 완료된 구간이 없어요.";
  String transfer = "";
  String problem;
  long lastSignal;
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
    uploader =
        new CollectionUploader(
            AppServices.publicApi()::upload,
            AppServices.teamDb()::commitCollection,
            SavedPendingStore.of(context),
            (task, delay) -> handler.postDelayed(task, delay.toMillis()),
            Clock.systemUTC(),
            false);
    dispatcher = new WindowDispatcher(uploader);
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
    result = "첫 구간의 신호를 기다리고 있어요.";
    ScanSettings settings =
        new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
    try {
      scanner.startScan(null, settings, callback);
    } catch (SecurityException e) {
      problem = "블루투스 스캔 권한이 필요해요.";
      return;
    }
    active = true;
    lastSignal = android.os.SystemClock.elapsedRealtime();
    windowStart = Instant.now();
    windowStartClock = android.os.SystemClock.elapsedRealtime();
    handler.postDelayed(closeWindow, WINDOW_MS);
  }

  /** 중지 시 끝나지 않은 구간은 버린다 */
  void stop() {
    if (!active) return;
    stopInternal();
    result += "\n수집 중지 · 남은 미완료 구간은 제외했어요.";
  }

  @SuppressWarnings("MissingPermission")
  private void stopInternal() {
    active = false;
    handler.removeCallbacks(closeWindow);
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
    lastSignal = android.os.SystemClock.elapsedRealtime();
    buffer.add(m.get());
    visible.put(m.get().sensorNo, m.get());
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

  private void close(Instant start, Instant closedAt) {
    List<Measurement> window = new ArrayList<>();
    for (Measurement m : buffer) {
      if (!m.collectedAt.isBefore(start) && m.collectedAt.isBefore(closedAt)) window.add(m);
    }
    buffer.removeIf(m -> m.collectedAt.isBefore(closedAt));
    completed++;
    int number = completed;
    Location fix = host.fix();
    Optional<CollectionWindowSelector.Selection<Measurement>> picked =
        selector.select(start, closedAt, window,
            (sensor, measuredAt) -> sent.contains(key(sensor, measuredAt)),
            fix == null ? null : fix.getLatitude(), fix == null ? null : fix.getLongitude(),
            host.sites());
    // 펫은 반복 광고여도 실제 수신값으로 갱신한다 (§10)
    if (picked.isPresent()) picked.get().petObservation().ifPresent(host::observed);
    if (!picked.isPresent() || picked.get().measurements().isEmpty()) {
      TreeSet<Integer> heard = new TreeSet<>();
      for (Measurement m : window) heard.add(m.sensorNo);
      result = "구간 " + number + " 완료 · "
          + (heard.isEmpty() ? "유효 신호 없음" : "새 측정 없음 (센서 " + join(heard) + " 수신 중)");
      host.changed();
      return;
    }
    CollectionWindowSelector.Selection<Measurement> s = picked.get();
    for (Measurement m : s.measurements()) sent.add(key(m.sensorNo, m.measuredAt));
    StringBuilder text = new StringBuilder("구간 " + number + " 완료 · 센서 ");
    for (int i = 0; i < s.measurements().size(); i++) {
      if (i > 0) text.append(", ");
      text.append(s.measurements().get(i).sensorNo);
    }
    if (s.candidateSensorNo().isPresent()) {
      text.append("\n가장 가까운 수집 지점 · 센서 ").append(s.candidateSensorNo().getAsInt());
    } else if (fix == null) {
      text.append("\n현재 위치를 확인할 수 없어 환경값만 저장해요.");
    }
    result = text.toString();
    transfer = "전송 중…";
    UUID user = host.userId();
    if (user != null) dispatcher.dispatch(user, start, s, DeviceId.get(context), this::onUpload);
    host.changed();
  }

  private static String key(int sensor, Instant measuredAt) {
    return sensor + "@" + measuredAt;
  }

  private static String join(Collection<Integer> numbers) {
    StringBuilder s = new StringBuilder();
    for (int n : numbers) {
      if (s.length() > 0) s.append(", ");
      s.append(n);
    }
    return s.toString();
  }

  private void onUpload(
      com.opensrc.cet.upload.PendingCollection record,
      CollectionUploader.Outcome outcome,
      com.opensrc.cet.data.CollectionResult r,
      String error) {
    int sensor = record.draft.measurement.sensorNo;
    switch (outcome) {
      case SAVED:
        if (r != null && r.credited) {
          transfer = "센서 " + sensor + " 저장 · 기여 인정 · 먹이 " + r.foodBalance;
          if (record.draft.userId.equals(host.userId())) host.credited(r);
        } else {
          transfer = "센서 " + sensor + " 저장 완료";
        }
        break;
      case QUEUED_PUBLIC:
        transfer = "센서 " + sensor + " 전송 대기 · 기기에 보관했어요";
        break;
      case PUBLIC_UNKNOWN:
        transfer = "센서 " + sensor + " 공용 저장 확인 필요 · 자동 재전송 보류";
        break;
      case PUBLIC_INPUT_ERROR:
        transfer = "센서 " + sensor + " 측정값 오류 · 이 기록은 제외했어요";
        break;
      case QUEUED_TEAM_DB:
        transfer = "센서 " + sensor + " 저장 지연 · 연결되면 다시 시도해요";
        break;
      case EXPIRED:
        transfer = "센서 " + sensor + " · 24시간이 지나 미완료 기록이 만료됐어요.";
        break;
      case REJECTED:
        transfer = "센서 " + sensor + " · 이 측정값을 저장할 수 없어요.";
        break;
    }
    host.changed();
  }
}
