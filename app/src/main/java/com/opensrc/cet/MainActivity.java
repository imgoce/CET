package com.opensrc.cet;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.location.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.opensrc.cet.data.*;
import com.opensrc.cet.map.SensorMapRepository;
import com.opensrc.cet.results.ResultText;

import org.maplibre.android.geometry.LatLng;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends FieldPages
    implements LocationListener, SensorMapRepository.Listener {
  private final Deque<String> history = new ArrayDeque<>();
  private final PreviewScan scan = new PreviewScan();
  /** 실제 BLE 수집 (테스트 모드가 아닐 때) */
  private BleScan ble;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable pulse =
      new Runnable() {
        public void run() {
          if (!preview() && foreground && map != null) refreshQuests();
          if (ble != null && ble.active && (!BleScan.permitted(MainActivity.this) || !ble.bluetoothOn())) {
            ble.stop();
            if ("scan".equals(screen)) render();
          }
          if (("daily".equals(screen) || "pet".equals(screen)) && !FieldStore.today().equals(displayedDay)) {
            render();
          }
          int previousTick = scan.tick;
          scan.update();
          if (lastFix != null && !CampusLocation.fresh(lastFix)) {
            lastFix = null;
            displayFix();
          }
          if (!preview() && "scan".equals(screen) && ble != null && ble.active && scanBar != null) {
            updateRealScan();
          }
          if (preview() && "scan".equals(screen)
              && (previousTick != scan.tick
                  || !android.text.TextUtils.equals(transfer.getText(), transferLabel()))) {
            updateScan();
          }
          handler.postDelayed(this, 500);
        }
      };
  private CampusMap map;
  private FrameLayout mapHost;
  private TextView locationTag;
  private Bundle mapState;
  private boolean following = true, resumed, listening;
  private LinearLayout menu, legend, sheet;
  private TextView scanTitle, scanTime, scanList, scanResult, signalHint;
  private ProgressBar scanBar;
  private TextView transfer;
  private boolean expanded, foreground;
  private long exitDeadline;
  private LocalDate displayedDay;
  private PopupWindow menuPopup;
  private Location lastFix;
  private int promptSensor;
  private LinearLayout mapNotice;
  private TextView readingFallback;
  private String pending = "home";
  private boolean sensorPanelOpen;
  private LocationManager locations;
  static final DateTimeFormatter CLOCK =
      DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA).withZone(ZoneId.of("Asia/Seoul"));

  static String time(Instant t) {
    return t == null ? "--" : CLOCK.format(t);
  }

  static String value(Double n, String unit) {
    return n == null ? "--" : String.format(Locale.KOREA, "%.1f%s", n, unit);
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    SystemBars.hideStatusBar(getWindow());
    if (Build.VERSION.SDK_INT >= 33) {
      getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
          android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
    }
    store = new FieldStore(this, BuildConfig.DEBUG && getIntent().getBooleanExtra("uiReview", false));
    scan.onReading = m -> store.received(m, "센서 " + m.sensorNo);
    if (!preview()) ble = new BleScan(this, bleHost());
    store.setOnChange(this::onStoreChanged);
    locations = (LocationManager) getSystemService(LOCATION_SERVICE);
    screen = store.id == null ? "login" : "home";
    if (state != null && store.id != null) {
      screen = state.getString("page", "home");
      ArrayList<String> saved = state.getStringArrayList("history");
      if (saved != null) history.addAll(saved);
    }
    // 저장된 계정이 있으면 팀 DB 에서 최신 펫 상태를 받은 뒤 화면을 연다 (US-2-2)
    if (store.id != null && !store.loaded()) {
      pending = "loading".equals(screen) ? "home" : screen;
      screen = "loading";
    }
    if (state != null) {
      boardSensor = state.getInt("boardSensor", 7);
      boardHour = state.getInt("boardHour", 12);
      formSensor = state.getInt("formSensor");
      formHour = state.getInt("formHour", NO_SLOT);
      promptSensor = state.getInt("prompt");
      mapState = state.getBundle("mapState");
      following = state.getBoolean("following", true);
      sensorPanelOpen = state.getBoolean("sensorPanelOpen");
    }
    render();
  }

  @Override
  protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putBundle("mapState", map == null ? mapState : map.save());
    out.putBoolean("following", following);
    out.putBoolean("sensorPanelOpen", sensorPanelOpen);
    out.putString("page", screen);
    out.putInt("boardSensor", boardSensor);
    out.putInt("boardHour", boardHour);
    out.putInt("formSensor", formSensor);
    out.putInt("formHour", formHour);
    out.putInt("prompt", promptSensor);
    out.putStringArrayList("history", new ArrayList<>(history));
  }

  @Override
  protected void onStart() {
    super.onStart();
    foreground = true;
    handler.post(pulse);
    // SM-1: 공용 API 1 즉시 요청 + 5분마다, 음영 목록 30초마다
    if (!preview() && store.id != null) {
      if (map != null) {
        store.sensorMap().addListener(this);
        store.sensorMap().start();
      }
      store.loadEnvironment();
      ble.retryPending();
      if (store.loaded()) store.refreshUser(error -> onStoreChanged());
    }
    if (map != null) map.start();
    listenGps();
  }

  @Override
  protected void onStop() {
    foreground = false;
    exitDeadline = 0;
    handler.removeCallbacks(pulse);
    if (!preview()) {
      store.sensorMap().stop();
      store.sensorMap().removeListener(this);
    }
    stopScan();
    stopGps();
    if (map != null) map.stop();
    super.onStop();
  }

  @Override protected void onResume() {
    super.onResume();
    resumed = true;
    if (!preview() && ("scan".equals(screen) || "daily".equals(screen))) render();
    if (map != null) map.resume();
    listenGps();
    updateLocationTag();
  }

  @Override protected void onPause() {
    resumed = false;
    if (map != null) map.pause();
    super.onPause();
  }

  @Override public void onLowMemory() {
    super.onLowMemory();
    if (map != null) map.lowMemory();
  }

  private void detachHome() {
    // 실제 수집 중이면 어느 화면에 있든 GPS 를 유지한다. 위치가 있어야 기여 후보를 정할 수 있다 (§06)
    if (map != null && !preview()) {
      store.sensorMap().stop();
      store.sensorMap().removeListener(this);
    }
    if (!scanning()) stopGps();
    if (map != null) {
      mapState = map.save();
      map.close();
      map = null;
    }
    mapHost = null;
    locationTag = null;
    readingFallback = null;
  }

  @Override protected void onDestroy() {
    detachHome();
    super.onDestroy();
  }

  /** 선택 지점 환경값이나 펫 상태가 서버에서 도착했을 때 */
  private void onStoreChanged() {
    if (isFinishing() || isDestroyed()) return;
    if ("home".equals(screen)) {
      if (map != null) {
        PetState pet = store.state().pet;
        map.updatePet(pet);
        map.select(store.selected(), store.petEnvironment());
      }
      drawSheet();
    } else if ("pet".equals(screen) || "catalog".equals(screen) || "draw".equals(screen)) {
      render();
    }
  }

  @Override
  public void onSensorMapChanged() {
    if (map != null) {
      map.setStations(store.markers());
      drawSheet();
    }
  }

  private void loading() {
    page("탐사대 접속");
    gap(body, 12);
    TextView status = txt("펫 정보를 불러오는 중이에요…", 18, ink, true);
    add(body, status);
    store.refreshUser(
        error -> {
          if (isFinishing() || !"loading".equals(screen)) return;
          if (error == null) {
            screen = pending;
            render();
            return;
          }
          body.removeAllViews();
          add(body, txt(error, 17, ink, true));
          gap(body, 10);
          add(body, button("다시 시도", true, this::render));
          if (store.offline) add(body, button("저장된 지도 보기", false, this::openHome));
          gap(body, 8);
          add(body, button("다른 닉네임으로 접속", false, () -> {
            store.logout();
            history.clear();
            screen = "login";
            render();
          }));
        });
  }

  @Override
  void go(String next) {
    if (next.equals(screen)) return;
    exitDeadline = 0;
    if ("rank".equals(next)) store.forgetRanking();
    if ("home".equals(screen)) { promptSensor = 0; invitation = null; }
    if (!(isSecondaryTab(screen) && isSecondaryTab(next))) history.push(screen);
    screen = next;
    expanded = false;
    render();
  }

  @Override
  void openBoard() {
    nextQuestFetch = 0;
    if (!history.isEmpty() && "board".equals(history.peek())) history.pop();
    screen = "board";
    render();
  }

  @Override
  void openHome() {
    history.clear();
    sensorPanelOpen = false;
    screen = "home";
    expanded = false;
    render();
  }

  @Override
  public void onBackPressed() {
    if (menuPopup != null && menuPopup.isShowing()) {
      menuPopup.dismiss();
      return;
    }
    if ("home".equals(screen)) {
      if (sensorPanelOpen) {
        closeSensorPanel();
        return;
      }
      long now = SystemClock.elapsedRealtime();
      if (now < exitDeadline) {
        finishAndRemoveTask();
      } else {
        exitDeadline = now + 2000;
        toast("한 번 더 누르면 탐사를 종료해요.");
      }
      return;
    }
    if (!history.isEmpty()) {
      screen = history.pop();
      render();
    } else if (store.id != null && !"loading".equals(screen)) {
      openHome();
    } else {
      finish();
    }
  }

  @Override
  void render() {
    detachHome();
    displayedDay = FieldStore.today();
    switch (screen) {
      case "daily":
        dailyPage();
        break;
      case "home":
        home();
        break;
      case "login":
        login();
        break;
      case "loading":
        loading();
        break;
      case "pet":
        pet();
        break;
      case "catalog":
        catalog();
        break;
      case "draw":
        drawPage();
        break;
      case "board":
        board();
        break;
      case "feedback":
        feedback();
        break;
      case "settings":
        settings();
        break;
      case "rank":
        ranking();
        break;
      case "scan":
        scanPage();
        break;
      default:
        openHome();
    }
  }

  @Override
  void page(String title) {
    setContentView(R.layout.page);
    body = findViewById(R.id.body);
    LinearLayout top = findViewById(R.id.toolbar);
    if (!"login".equals(screen) && !"loading".equals(screen)) {
      TextView back = button("‹", false, this::onBackPressed);
      back.setTextSize(24);
      back.setContentDescription("뒤로");
      top.addView(back, dp(48), dp(48));
      gap(top, 10);
    }
    weighted(top, txt(title, 20, ink, true));
    if (preview()) smallTag(top, "테스트 모드");
    if (isSecondaryTab(screen)) bindBottomNavigation();
  }

  private void home() {
    body = null;
    setContentView(R.layout.home);
    mapHost = findViewById(R.id.map);
    mapNotice = findViewById(R.id.map_notice);
    if (!preview() && foreground) {
      store.sensorMap().addListener(this);
      store.sensorMap().start();
    }
    menu = findViewById(R.id.menu);
    legend = findViewById(R.id.legend);
    sheet = findViewById(R.id.sheet);
    UserState user = store.state();
    LinearLayout title = findViewById(R.id.home_header);
    eyebrow(title, preview() ? "테스트 모드 · 12:50 예시 위치" : "C.E.T.   /   충북대학교");
    gap(title, 2);
    add(title, txt("개신캠퍼스 탐사", 23, ink, true));
    bindBottomNavigation();
    LinearLayout zoom = findViewById(R.id.zoom);
    map = new CampusMap(mapHost, mapState, following, user.pet, store.markers(), store.selected(),
        store.petEnvironment(), this::selectSensor, this::toggleBubble, () -> {
          following = false;
          updateLocationTag();
        });
    if (foreground) map.start();
    if (resumed) map.resume();
    TextView locate = button("◎", false, this::recenter);
    locate.setTextSize(22);
    locate.setContentDescription("내 위치로 돌아가기");
    zoom.addView(locate, dp(48), dp(48));
    for (boolean in : new boolean[]{true, false}) {
      TextView z = button(in ? "+" : "−", false, () -> { if (map != null) map.zoom(in); });
      z.setTextSize(20); z.setContentDescription(in ? "지도 확대" : "지도 축소");
      zoom.addView(z, dp(48), dp(48));
    }
    listenGps();
    if (!preview() && gps() && !permitted() && !flag("askedLocation", false)) {
      mapHost.post(() -> { if (map != null && !isFinishing()) setGps(true); });
    }
    if (preview()) {
      map.setPosition(reviewPosition());
      LatLng here = reviewPosition();
      int near = store.review.nearestQuest(here.getLatitude(), here.getLongitude());
      if (promptSensor != near) promptSensor = 0;
      if (near != 0 && !store.review.prefs.getBoolean("prompt." + near, false)) {
        promptSensor = near;
        store.review.prefs.edit().putBoolean("prompt." + near, true).apply();
      }
    }
    buildMenu();
    drawSheet();
  }

  private LatLng reviewPosition() {
    return new LatLng(ReviewField.LAT, ReviewField.LON + store.device.getInt("reviewOffset", 0) * .00047);
  }

  private FieldQuests quests;
  private UUID questOwner;
  private long nextQuestFetch;
  private boolean fetchingQuests, questFetchFailed;
  private String nearestKey;
  private Quest invitation;
  private final Set<String> requestedPrompts = new HashSet<>();

  private void refreshQuests() {
    if (store.id == null) return;
    if (!store.id.equals(questOwner)) {
      questOwner = store.id;
      questFetchFailed = false;
      quests = null;
      invitation = null;
      nearestKey = null;
      requestedPrompts.clear();
      fetchingQuests = false;
      nextQuestFetch = 0;
    }
    long now = SystemClock.elapsedRealtime();
    if (!fetchingQuests && now >= nextQuestFetch) {
      fetchingQuests = true;
      UUID owner = store.id;
      store.db.getFieldQuests(r -> {
        if (!owner.equals(questOwner)) return;
        fetchingQuests = false;
        nextQuestFetch = SystemClock.elapsedRealtime() + 30000;
        if (!owner.equals(store.id) || isDestroyed()) return;
        questFetchFailed = !r.ok;
        if (r.ok) quests = r.data;
        updateInvitation();
        if (map != null) drawSheet();
      });
    }
    updateInvitation();
  }

  private void updateInvitation() {
    if (quests == null || map == null) return;
    ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Seoul"));
    int hour = now.getHour() / 3 * 3;
    double nearest = Double.POSITIVE_INFINITY;
    Quest best = null;
    if (lastFix != null && quests.asOfDate.equals(now.toLocalDate())) {
      float[] distance = new float[1];
      for (Quest q : quests.quests) {
        if (q.slotStartHour != hour) continue;
        MapMarker m = store.sensorMap().marker(q.sensorNo);
        if (m == null) continue;
        Location.distanceBetween(lastFix.getLatitude(), lastFix.getLongitude(), m.latitude, m.longitude, distance);
        if (distance[0] <= 50 && distance[0] < nearest) {
          best = q;
          nearest = distance[0];
        }
      }
    }
    Quest candidate = best;
    String key = best == null ? null : quests.asOfDate + "/" + best.sensorNo + "/" + hour;
    if (!Objects.equals(key, nearestKey)) {
      nearestKey = key;
      invitation = null;
      drawSheet();
    }
    if (candidate == null || !requestedPrompts.add(key)) return;
    UUID owner = store.id;
    store.db.claimQuestPrompt(owner, quests.asOfDate, candidate.sensorNo, hour, r -> {
      if (!owner.equals(store.id) || isDestroyed()) return;
      if (!r.ok) {
        handler.postDelayed(() -> requestedPrompts.remove(key), 30000);
      } else if (r.data.show && key.equals(nearestKey) && map != null) {
        invitation = new Quest(candidate.sensorNo, hour, r.data.responseN);
        drawSheet();
      }
    });
  }

  private void openQuest(Quest q) {
    invitation = null;
    openFormAt(q.sensorNo, q.slotStartHour);
  }

  private void toggleBubble() {
    if (!sensorPanelOpen) return;
    store.device.edit().putBoolean("bubble", !flag("bubble", true)).apply();
    drawSheet();
  }

  void selectSensor(int n) {
    sensorPanelOpen = true;
    exitDeadline = 0;
    store.select(n);
    if (map != null) map.select(n, store.petEnvironment());
    drawSheet();
  }

  private static boolean isSecondaryTab(String page) {
    return "scan".equals(page) || "pet".equals(page);
  }

  private void bindBottomNavigation() {
    LinearLayout navigation = findViewById(R.id.home_navigation);
    navigation.setVisibility(View.VISIBLE);
    navigation.removeAllViews();
    // 제스처 막대·버튼 내비게이션 영역만큼 아래(가로 모드는 좌우) 여백을 준다
    SystemBars.padForNavigationBar(navigation);
    addNavigationAction(navigation, "홈", R.drawable.ic_home, "home".equals(screen),
        "home".equals(screen) ? this::closeSensorPanel : this::openHome);
    gap(navigation, 6);
    addNavigationAction(navigation, "센서", R.drawable.ic_sensor, "scan".equals(screen), () -> go("scan"))
        .setContentDescription("센서 수집 열기");
    gap(navigation, 6);
    addNavigationAction(navigation, "펫", R.drawable.ic_pet, "pet".equals(screen), () -> go("pet"));
  }

  /** 현재 화면의 탭은 채운 색(흰 글자·흰 아이콘)으로 표시하고, 다시 눌러도 다른 동작을 하지 않게 둔다 */
  private TextView addNavigationAction(LinearLayout navigation, String label, int icon, boolean selected,
                                       Runnable action) {
    TextView item = button(label, selected, action);
    item.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
    item.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(selected ? WHITE : primary));
    item.setCompoundDrawablePadding(dp(2));
    item.setSelected(selected);
    androidx.core.view.ViewCompat.setStateDescription(item, selected ? "현재 화면" : null);
    weighted(navigation, item);
    return item;
  }

  private void closeSensorPanel() {
    if (sensorPanelOpen) {
      sensorPanelOpen = false;
      drawSheet();
    }
  }

  private void buildMenu() {
    menu.removeAllViews();
    TextView toggle = button("메뉴", false, () -> showMenu());
    Drawable icon = getDrawable(R.drawable.menu_lines);
    icon.setBounds(0, 0, dp(18), dp(18));
    icon.setTint(primary);
    toggle.setCompoundDrawables(icon, null, null, null);
    toggle.setCompoundDrawablePadding(dp(4));
    toggle.setContentDescription("메뉴 열기");
    menu.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
  }

  private void showMenu() {
    exitDeadline = 0;
    if (menuPopup != null && menuPopup.isShowing()) {
      menuPopup.dismiss();
      return;
    }
    String[] names = {"스킨 도감", "뽑기", "피드백", "일일 퀘스트", "설정"},
        pages = {"catalog", "draw", "board", "daily", "settings"};
    int[] icons = {R.drawable.book, R.drawable.star, R.drawable.chat, android.R.drawable.checkbox_on_background, R.drawable.sliders};
    LinearLayout panel = column();
    pad(panel, 5, 5);
    add(panel, button("지점 선택", false, () -> {
      menuPopup.dismiss();
      chooseSite();
    }));
    for (int i = 0; i < names.length; i++) {
      final String dest = pages[i];
      TextView item =
          button(
              names[i],
              false,
              () -> {
                menuPopup.dismiss();
                go(dest);
              });
      item.setBackground(shape(WHITE, 12, false));
      Drawable icon = getDrawable(icons[i]);
      icon.setBounds(0, 0, dp(18), dp(18));
      icon.setTint(primary);
      item.setCompoundDrawables(icon, null, null, null);
      item.setCompoundDrawablePadding(dp(10));
      add(panel, item);
    }
    ScrollView scroll = new ScrollView(this);
    scroll.addView(panel);
    menuPopup = new PopupWindow(scroll, dp(152), -2, true);
    menuPopup.setOutsideTouchable(true);
    menuPopup.setBackgroundDrawable(shape(WHITE, 16, true));
    menuPopup.setElevation(dp(7));
    menuPopup.setOnDismissListener(() -> expanded = false);
    expanded = true;
    menuPopup.showAsDropDown(menu, 0, dp(3), Gravity.END);
  }

  private void drawSheet() {
    if (mapHost == null) return;
    SiteEnvironment e = store.environment();
    legend.removeAllViews();
    locationTag = txt(positionLabel(), 12, primary, true);
    pad(locationTag, 10, 6);
    locationTag.setBackground(shape(paper, 16, true));
    legend.addView(locationTag, -2, -2);
    updateLocationTag();
    SiteEnvironment rx = store.lastReceived();
    String reading = rx.sensorNo == 0 ? "아직 수신한 기록이 없어요"
        : rx.siteName + " · " + time(rx.tempMeasuredAt) + " 수신";
    readingFallback = null;
    boolean showBubble = sensorPanelOpen && flag("bubble", true);
    if (!preview() && showBubble) {
      readingFallback = smallTag(legend, reading);
      readingFallback.setVisibility(lastFix == null ? View.VISIBLE : View.GONE);
    }
    if (map != null) map.bubble(showBubble ? reading : null,
        value(rx.temperatureC, "°C") + "  /  " + value(rx.humidityRh, "%"));
    mapNotice.removeAllViews();
    if (preview()) {
      Set<Integer> quests = new HashSet<>();
      for (int n : ReviewField.SENSORS) if (store.review.quest(n)) quests.add(n);
      if (map != null) map.quests(quests);
      if (quests.contains(promptSensor)) {
        add(mapNotice, button("우왕이 의뢰 · 센서 " + promptSensor + " 의견 "
            + store.review.posts(promptSensor, 12).size() + "건  ›", false, () -> {
              promptSensor = 0;
              openForm();
            }));
      }
    } else {
      if (store.offline) copy(mapNotice, "오프라인 · " + store.cachedTime());
      if (questFetchFailed && !store.offline) {
        add(mapNotice, button("현장 의뢰를 불러오지 못했어요 · 다시 시도", false, () -> {
          nextQuestFetch = 0;
          refreshQuests();
        }));
      }
      Set<Integer> activeSites = new HashSet<>();
      if (quests != null && Objects.equals(store.id, questOwner)) {
        for (Quest q : quests.quests) activeSites.add(q.sensorNo);
      }
      if (map != null) map.quests(activeSites);
      if (invitation != null && activeSites.contains(invitation.sensorNo)) {
        Quest q = invitation;
        add(mapNotice, button("근처 현장 의뢰 · 센서 " + q.sensorNo + " · 의견 " + q.responseN + "건",
            true, () -> openQuest(q)));
      }
      com.opensrc.cet.map.SensorMapModel.Banner banner = store.sensorMap().banner();
      if (!banner.text.isEmpty()) {
        copy(mapNotice, banner.text);
        if (banner.showRetry) add(mapNotice, button("지도 다시 시도", false, store.sensorMap()::refreshMarkers));
      }
    }
    sheet.removeAllViews();
    findViewById(R.id.sensor_panel).setVisibility(sensorPanelOpen ? View.VISIBLE : View.GONE);
    if (!sensorPanelOpen) return;
    LinearLayout line = row();
    add(sheet, line);
    LinearLayout title = column();
    weighted(line, title);
    eyebrow(title, "선택한 관측 지점");
    gap(title, 2);
    add(title, txt(e.siteName, 22, ink, true));
    line.addView(button("지점 선택  ⌄", false, this::chooseSite));
    if (preview() && e.sensorNo != 0 && store.review.quest(e.sensorNo)) {
      add(sheet, button("이 지점의 의뢰 · " + ReviewField.slot(12) + " 의견 작성", false, this::openForm));
    }
    if (!preview() && e.sensorNo != 0) {
      if (quests != null && Objects.equals(store.id, questOwner)) {
        List<Quest> options = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (Quest q : quests.quests) if (q.sensorNo == e.sensorNo) {
          options.add(q);
          labels.add(ResultText.slot(q.slotStartHour) + " · 의견 " + q.responseN + "건");
        }
        if (!options.isEmpty()) add(sheet, button("이 지점의 현장 의뢰", false, () ->
            new AlertDialog.Builder(this).setTitle("의견을 남길 시간대")
                .setItems(labels.toArray(new String[0]), (dialog, i) -> openQuest(options.get(i))).show()));
      }
      MapMarker marker = store.sensorMap().marker(e.sensorNo);
      if (marker != null) {
        copy(sheet, "최근 관측 " + com.opensrc.cet.map.SensorDetailText.temperature(marker)
            + " · " + com.opensrc.cet.map.SensorDetailText.measuredAt(marker)
            + "\n설치 위치 " + com.opensrc.cet.map.SensorDetailText.location(marker));
        add(sheet, button("센서 상세 · " + com.opensrc.cet.map.SensorDetailText.shadow(marker), false,
            () -> new AlertDialog.Builder(this).setTitle(com.opensrc.cet.map.SensorDetailText.title(marker))
                .setMessage(com.opensrc.cet.map.SensorDetailText.contentDescription(marker, Instant.now())
                    + "\n설치 좌표 " + com.opensrc.cet.map.SensorDetailText.location(marker)
                    + "\n최근 측정 " + com.opensrc.cet.map.SensorDetailText.measuredAt(marker))
                .setPositiveButton("닫기", null).show()));
      }
    }
    gap(sheet, 6);
    LinearLayout metrics = row();
    add(sheet, metrics);
    metric(metrics, "온도", value(e.temperatureC, "°C"), e.tempMeasuredAt);
    gap(metrics, 7);
    metric(metrics, "습도", value(e.humidityRh, "%"), e.humidityMeasuredAt);
  }

  private void metric(LinearLayout parent, String title, String val, Instant at) {
    LinearLayout b = column();
    b.setBackground(shape(WHITE, 13, true));
    pad(b, 10, 6);
    weighted(parent, b);
    add(b, txt(title + "  ·  " + time(at), 12, muted, false));
    add(b, txt(val, 20, ink, true));
  }

  private void chooseSite() {
    List<MapMarker> all = store.markers();
    if (all.isEmpty()) {
      toast("센서 목록을 불러오는 중이에요. 잠시 후 다시 눌러 주세요.");
      store.sensorMap().refreshMarkers();
      return;
    }
    String[] names = new String[all.size()];
    for (int i = 0; i < names.length; i++) names[i] = "센서 " + all.get(i).sensorNo;
    new AlertDialog.Builder(this)
        .setTitle("관측 지점 선택")
        .setItems(names, (d, w) -> selectSensor(all.get(w).sensorNo))
        .show();
  }

  private boolean flag(String key, boolean def) {
    return store.device.getBoolean(key, def);
  }

  private boolean gps() {
    return flag("gps", true);
  }

  private boolean permitted() {
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            == PackageManager.PERMISSION_GRANTED;
  }

  private boolean providerOn(String p) {
    try { return locations.isProviderEnabled(p); }
    catch (IllegalArgumentException | SecurityException e) { return false; }
  }

  private boolean servicesOn() {
    return providerOn(LocationManager.GPS_PROVIDER) || providerOn(LocationManager.NETWORK_PROVIDER);
  }

  private String positionLabel() {
    if (preview()) return "테스트 위치 · ! 현장 의뢰";
    if (map == null) return "캠퍼스 지도";
    if (!gps()) return "위치 표시 꺼짐";
    if (!permitted()) return "위치 권한 필요";
    if (!servicesOn()) return "기기 위치 서비스 꺼짐";
    if (lastFix == null) return "현재 위치 수신 중";
    if (!CampusMap.COVERAGE.contains(new LatLng(lastFix.getLatitude(), lastFix.getLongitude())))
      return "오프라인 지도 범위 밖";
    String mode = following ? "내 위치 따라가기" : "지도 둘러보기";
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ? mode : mode + " · 대략적 위치";
  }

  private void updateLocationTag() {
    if (locationTag == null) return;
    String label = positionLabel();
    if (!android.text.TextUtils.equals(locationTag.getText(), label)) locationTag.setText(label);
    locationTag.setContentDescription(lastFix == null ? label :
        String.format(Locale.ROOT, "%s, 위도 %.6f 경도 %.6f", label, lastFix.getLatitude(), lastFix.getLongitude()));
  }

  private void displayFix() {
    if (preview()) return;
    if (readingFallback != null) readingFallback.setVisibility(lastFix == null ? View.VISIBLE : View.GONE);
    if (map != null) map.setPosition(lastFix == null ? null : new LatLng(lastFix.getLatitude(), lastFix.getLongitude()));
    updateLocationTag();
  }

  private void recenter() {
    following = true;
    if (map != null) map.follow();
    if (preview()) return;
    if (!gps() || !permitted()) { setGps(true); return; }
    if (!servicesOn()) { startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)); return; }
    listenGps();
    updateLocationTag();
  }

  @Override void setGps(boolean enabled) {
    store.device.edit().putBoolean("gps", enabled).apply();
    if (enabled && !permitted()) {
      boolean blocked = flag("askedLocation", false) &&
          !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION) &&
          !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
      if (blocked) {
        new AlertDialog.Builder(this).setMessage("앱 설정에서 위치 권한을 허용해 주세요.")
            .setPositiveButton("앱 설정", (d, w) -> startActivity(new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + getPackageName()))))
            .setNegativeButton("닫기", null).show();
      } else {
        store.device.edit().putBoolean("askedLocation", true).apply();
        requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION}, 41);
      }
    } else if (enabled) {
      following = true;
      if (map != null) map.follow();
      listenGps();
    } else {
      stopGps();
    }
    updateLocationTag();
  }

  private void stopGps() {
    if (listening) {
      try { locations.removeUpdates(this); } catch (SecurityException ignored) {}
    }
    listening = false;
    lastFix = null;
    displayFix();
  }

  private void listenGps() {
    if (preview() || !foreground || !gps() || !permitted() || listening) return;
    if (map == null && !scanning() && !"scan".equals(screen)) return;
    for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
      if (LocationManager.GPS_PROVIDER.equals(p) &&
          checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) continue;
      try {
        locations.requestLocationUpdates(p, 1000L, 0f, this, Looper.getMainLooper());
        listening = true;
        if (providerOn(p)) {
          Location recent = locations.getLastKnownLocation(p);
          if (CampusLocation.accept(lastFix, recent)) lastFix = recent;
        }
      } catch (SecurityException | IllegalArgumentException ignored) {}
    }
    displayFix();
  }

  @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
    super.onRequestPermissionsResult(code, names, grants);
    if (code == 43 && store.id != null) com.opensrc.cet.pet.HungerReminder.selectPet(this, store.id.toString());
    if (code == 42) {
      if (BleScan.permitted(this)) startRealScan();
      else toast("블루투스 스캔 권한이 있어야 센서를 수집할 수 있어요.");
      if ("scan".equals(screen)) render();
    }
    if (code == 41) {
      if (!permitted()) {
        store.device.edit().putBoolean("gps", false).apply();
        stopGps();
        toast("내 위치 버튼을 누르면 위치 권한을 다시 설정할 수 있어요.");
      } else listenGps();
      updateLocationTag();
      if ("settings".equals(screen)) render();
    }
  }

  @Override public void onLocationChanged(Location fix) {
    if (!listening || !foreground || !gps() || !permitted()) return;
    if (CampusLocation.accept(lastFix, fix)) {
      lastFix = new Location(fix);
      displayFix();
    }
  }

  @Override public void onProviderEnabled(String p) { updateLocationTag(); }

  @Override public void onProviderDisabled(String p) {
    if (lastFix != null && p.equals(lastFix.getProvider())) lastFix = null;
    displayFix();
  }

  @Override public void onStatusChanged(String p, int s, Bundle b) {}

  @Override
  void stopScan() {
    scan.stop();
    if (ble != null) ble.stop();
  }

  private boolean scanning() {
    return preview() ? scan.active : ble != null && ble.active;
  }

  private BleScan.Host bleHost() {
    return new BleScan.Host() {
      @Override public UUID userId() { return store.id; }
      @Override public Location fix() { return lastFix; }
      @Override public List<MapMarker> sites() { return store.markers(); }
      @Override public void observed(Measurement m) { store.observed(m); }
      @Override public void credited(CollectionResult result) {
        if (!result.replayed && !result.grants.isEmpty()) {
          List<String> rewards = new ArrayList<>();
          for (Grant g : result.grants) {
            String why;
            switch (g.reason) {
              case FIRST_SENSOR_DAY: why = "오늘의 첫 수집"; break;
              case SHADOW_FIVE: why = "음영지역 5회 수집"; break;
              default: why = "일반지역 5회 수집";
            }
            rewards.add(why + " · 먹이 +" + g.food);
          }
          rewardMessage = String.join("\n", rewards);
          toast(rewardMessage);
          if ("pet".equals(screen)) render();
        }
        store.applyCollection(result);
        if ("daily".equals(screen)) render();
        onStoreChanged();
      }
      @Override public void changed() {
        if ("scan".equals(screen) && scanBar != null) updateRealScan();
      }
    };
  }

  /** 처음이면 권한 창을, 이미 '다시 묻지 않음'으로 거절했으면 앱 설정 화면을 연다 */
  private void askBlePermission() {
    for (String permission : BleScan.permissions()) {
      if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED
          && flag("bleAsked", false) && !shouldShowRequestPermissionRationale(permission)) {
        toast("설정 > 권한에서 주변 기기·위치를 허용해 주세요.");
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:" + getPackageName())));
        return;
      }
    }
    store.device.edit().putBoolean("bleAsked", true).apply();
    requestPermissions(BleScan.permissions(), 42);
  }

  private void startRealScan() {
    if (!BleScan.permitted(this)) {
      requestPermissions(BleScan.permissions(), 42);
      return;
    }
    ble.start();
    if (ble.problem != null) toast(ble.problem);
    listenGps();
  }

  private void realScanPage() {

    gap(body, 6);
    add(body, txt("주변 센서 탐색", 29, ink, true));
    gap(body, 8);
    copy(body, "주변 센서의 환경값을 10초마다 모아요. "
        + "가장 가까운 센서의 새 측정값으로 수집에 기여할 수 있어요.");
    gap(body, 12);
    LinearLayout c = card(body);
    scanTitle = txt("", 18, ink, true);
    add(c, scanTitle);
    gap(c, 6);
    scanTime = txt("", 15, muted, false);
    add(c, scanTime);
    scanBar = bar(c, 0, 10);
    gap(c, 10);
    // 수집 시작은 항상 누를 수 있다. 권한이 없으면 이 버튼이 권한 요청을 띄우고, 허용되면 바로 실제 BLE 스캔을 시작한다.
    TextView start = button(ble.active ? "수집 중지" : "수집 시작", true, () -> {
      if (ble.active) ble.stop();
      else if (!BleScan.permitted(this)) askBlePermission();
      else startRealScan();
      render();
    });
    add(c, start);
    if (!BleScan.permitted(this)) {
      copy(c, "주변 기기와 위치 권한을 허용하면 수집할 수 있어요. 수집 시작을 누르면 권한을 요청해요.");
    }
    if (!ble.active && BleScan.permitted(this) && !ble.bluetoothOn()) {
      gap(c, 8);
      copy(c, "블루투스가 꺼져 있어요. 켠 뒤 수집을 시작해 주세요.");
    }
    if (!gps() || !permitted()) {
      gap(c, 8);
      copy(c, "기기 위치가 꺼져 있으면 표본만 저장되고 기여는 인정되지 않아요.");
    }
    heading(body, "수신 센서");
    LinearLayout list = card(body);
    scanList = txt("", 16, ink, false);
    add(list, scanList);
    heading(body, "최근 구간");
    LinearLayout result = card(body);
    scanResult = txt("", 15, primary, true);
    add(result, scanResult);
    gap(body, 8);
    transfer = txt("", 14, muted, false);
    add(body, transfer);
    gap(body, 8);
    signalHint = button("유효한 센서 신호를 받지 못했어요 · 지도 이동", false, this::openHome);
    add(body, signalHint);
    updateRealScan();
  }

  private void updateRealScan() {
    // 보낸 기록과 서버가 개인 기여로 승인한 횟수를 따로 보여 준다
    String counts = "이번 수집 · 전송 " + ble.sentCount + "건 · 서버 승인 기여 " + ble.creditedCount + "회";
    boolean showCounts = ble.active || ble.sentCount > 0;
    String line = ble.transfer.isEmpty() ? (showCounts ? counts : "")
        : ble.transfer + (showCounts ? "\n" + counts : "");
    transfer.setText(line);
    transfer.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
    scanTitle.setText(ble.active ? "●   수집 중" : "○   수집 대기");
    int sec = ble.seconds();
    scanTime.setText("완료 " + ble.completed + "구간   ·   현재 " + sec + " / 10초");
    scanBar.setProgress(sec);
    StringBuilder s = new StringBuilder();
    for (Measurement m : ble.visible.values()) {
      if (s.length() > 0) s.append("\n\n");
      s.append("센서 ").append(m.sensorNo).append("     ").append(m.rssiDbm).append(" dBm   ·   ")
          .append(time(m.collectedAt)).append("\n온도   ").append(value(m.temperatureC, "°C"));
      if (m.humidityRh != null) s.append("   ·   습도 ").append(value(m.humidityRh, "%"));
      if (m.co2Ppm != null) s.append("   ·   CO₂ ").append(m.co2Ppm).append(" ppm");
      if (m.eco2Ppm != null) s.append("   ·   eCO₂ ").append(m.eco2Ppm).append(" ppm");
    }
    scanList.setText(s.length() == 0 ? "수신된 신호가 없어요." : s.toString());
    scanResult.setText(ble.problem == null ? ble.result : ble.problem);
    signalHint.setVisibility(ble.active && SystemClock.elapsedRealtime() - ble.lastSignal >= 30000
        ? View.VISIBLE : View.GONE);
  }

  private void scanPage() {
    page("센서 수집");
    if (!preview()) {
      realScanPage();
      return;
    }
    eyebrow(body, "BLE   /   모의 신호");
    gap(body, 6);
    add(body, txt("주변 센서 탐색", 29, ink, true));
    gap(body, 8);
    copy(body, "10초 구간이 끝나면 예시 위치에서 가까운 수신 센서를 우왕이에 반영해요.");
    gap(body, 12);
    LinearLayout c = card(body);
    scanTitle = txt("", 18, ink, true);
    add(c, scanTitle);
    gap(c, 6);
    scanTime = txt("", 15, muted, false);
    add(c, scanTime);
    scanBar = bar(c, 0, 10);
    boolean bt = flag("bt", true), permission = flag("blePerm", true);
    gap(c, 10);
    TextView start =
        button(
            scan.active ? "수집 중지" : "모의 수집 시작",
            true,
            () -> {
              if (scan.active) scan.stop();
              else scan.start(flag("silent", false), store.device.getInt("reviewOffset", 0) == 0 ? 7 : 15);
              scanPage();
            });
    if (!bt || !permission) inactive(start);
    add(c, start);
    if (!bt || !permission) {
      gap(c, 8);
      copy(c, !bt ? "블루투스가 꺼져 있어요." : "스캔 권한이 필요해요.");
      add(c, button("테스트 설정 열기", false, () -> go("settings")));
    }
    heading(body, "수신 센서");
    LinearLayout list = card(body);
    scanList = txt("", 16, ink, false);
    add(list, scanList);
    heading(body, "최근 구간");
    LinearLayout result = card(body);
    scanResult = txt("", 15, primary, true);
    add(result, scanResult);
    gap(result, 6);
    copy(result, "모의 수집은 기록 후보만 표시해요. 먹이와 랭킹은 그대로예요.");
    gap(body, 8);
    transfer = txt("", 14, muted, false);
    add(body, transfer);
    add(body, button("전송 상태 예시 선택", false, this::transferExamples));
    gap(body, 8);
    signalHint = button("유효한 센서 신호를 받지 못했어요 · 지도 이동", false, this::openHome);
    add(body, signalHint);
    updateScan();
  }

  private void updateScan() {
    transfer.setText(transferLabel());
    transfer.setVisibility(transfer.length() == 0 ? View.GONE : View.VISIBLE);
    scanTitle.setText(scan.active ? "●   수집 중" : "○   수집 대기");
    scanTime.setText(
        "완료 " + scan.completed + "구간   ·   현재 " + (scan.active ? scan.tick % 10 : 0) + " / 10초");
    scanBar.setProgress(scan.active ? scan.tick % 10 : 0);
    StringBuilder s = new StringBuilder();
    for (Measurement m : scan.visible) {
      if (s.length() > 0) s.append("\n\n");
      s.append(m.sensorNo == 7 ? "opensrc1" : "opensrc2")
          .append("  ·  센서 ")
          .append(m.sensorNo)
          .append("     ")
          .append(m.rssiDbm)
          .append(" dBm\n")
          .append("온도   ")
          .append(value(m.temperatureC, "°C"));
    }
    scanList.setText(s.length() == 0 ? "수신된 신호가 없어요." : s.toString());
    scanResult.setText(scan.result);
    signalHint.setVisibility(
        scan.active && scan.silent && scan.tick >= 30 ? View.VISIBLE : View.GONE);
  }

  private void transferExamples() {
    String[] options = {"전송 전 연결 실패", "전송 후 응답 유실", "입력 오류 (400)", "24시간 지난 미완료 기록", "예시 지우기"};
    new AlertDialog.Builder(this)
        .setTitle("모의 전송 상태")
        .setItems(
            options,
            (dlg, index) -> {
              long now = Instant.now().getEpochSecond();
              store
                  .account
                  .edit()
                  .putInt("transferType", index)
                  .putLong("transferAt", index == 3 ? now - 86401 : now)
                  .apply();
              updateScan();
            })
        .show();
  }

  private String transferLabel() {
    int mode = store.account.getInt("transferType", 4);
    if (mode == 4) return "";
    long age = Math.max(0, Instant.now().getEpochSecond() - store.account.getLong("transferAt", 0));
    if (mode == 2) return "입력 오류 (400) · 값을 수정해야 해요.";
    if (age > 86400) return "24시간 경과 · 미완료 예시가 만료됐어요.";
    if (mode == 1) return "공용 저장 확인 필요 · 자동 재전송 보류";
    long attempts = Math.min(3, age / 5);
    return attempts < 3
        ? "전송 전 연결 실패 · 모의 재시도 " + attempts + "/3 · 다음 시도까지 " + (5 - age % 5) + "초"
        : "모의 재시도 3/3 · 기기 보관 중";
  }

  private void toggle(LinearLayout c, String label, String key, boolean def, boolean affectsScan) {
    Switch s = new Switch(this);
    s.setText(label);
    s.setTextColor(ink);
    s.setMinHeight(dp(50));
    s.setChecked(flag(key, def));
    add(c, s);
    s.setOnCheckedChangeListener(
        (b, v) -> {
          store.device.edit().putBoolean(key, v).apply();
          if (affectsScan) stopScan();
        });
  }

  private void settings() {
    page("설정");
    eyebrow(body, "탐사 환경");
    gap(body, 6);
    add(body, txt("나의 설정", 28, ink, true));
    heading(body, "지도");
    LinearLayout c = card(body);
    add(c, button("오프라인 지도 정보", false, () -> CampusMap.showCredits(this)));
    toggle(c, "우왕이 수신 말풍선", "bubble", true, false);
    if (!preview()) {
      Switch gp = new Switch(this);
      gp.setText("기기 위치로 펫 이동");
      gp.setChecked(gps() && permitted());
      gp.setMinHeight(dp(50));
      add(c, gp);
      gp.setOnCheckedChangeListener((v, on) -> setGps(on));
      toggle(c, "공기질에 따른 기침 표시", "airEffect", false, false);
      add(c, button("배고픔 알림 설정", false, () -> {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && (!flag("askedNotifications", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
          store.device.edit().putBoolean("askedNotifications", true).apply();
          requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 43);
        } else {
          startActivity(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
              .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
      }));
      copy(c, "지도 화면을 보는 동안 기기 위치를 받아 우왕이를 표시해요.");
    } else {
      add(c, button("테스트 위치 변경", false, () -> new AlertDialog.Builder(this)
          .setItems(new String[]{"중앙 · 7번 근처", "15번 바로 옆", "두 의뢰에서 50m 밖"},
              (dialog, index) -> {
                stopScan();
                store.device.edit().putInt("reviewOffset", index == 2 ? 5 : index).apply();
                promptSensor = 0;
                openHome();
              }).show()));
      heading(body, "수집 상황 시뮬레이션");
      LinearLayout f = card(body);
      toggle(f, "블루투스 켜짐", "bt", true, true);
      toggle(f, "스캔 권한 허용", "blePerm", true, true);
      toggle(f, "유효 신호 없음", "silent", false, true);
      copy(f, "모의 수신 상태를 바꾸면 진행 중인 수집이 중지돼요.");
      add(f, button("테스트 기록 초기화", false, () -> new AlertDialog.Builder(this)
          .setMessage("이 기기의 테스트 글, 지급 내역, 수신 예시를 지울까요?")
          .setNegativeButton("취소", null).setPositiveButton("초기화", (dialog, item) -> {
            stopScan(); scan.reset(); store.review.prefs.edit().clear().apply();
            promptSensor = 0;
            store.device.edit().putInt("reviewOffset", 0).apply();
            openHome();
          }).show()));
      add(body, button("테스트 모드 종료", true, this::finish));
      return;
    }
    heading(body, "계정");
    LinearLayout ac = card(body);
    add(ac, txt(store.state().nickname + "   ·   접속 중", 16, ink, true));
    gap(ac, 8);
    add(
        ac,
        button(
            "다른 닉네임으로 접속",
            false,
            () -> {
              stopScan();
              rewardMessage = null;
              invitation = null;
              store.logout();
              history.clear();
              screen = "login";
              render();
            }));
  }
}
