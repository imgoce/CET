package com.opensrc.cet;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.location.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.opensrc.cet.analysis.SensorRegistry;
import com.opensrc.cet.data.*;
import com.opensrc.cet.map.SensorDetailText;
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
  private LinearLayout legend, sheet;
  private TextView scanTitle, scanStatus, scanTime, scanList, scanResult, scanValid, scanSensors, signalHint;
  private ProgressBar scanBar;
  private TextView transfer, scanCounts;
  private LinearLayout scanTotals;
  private boolean foreground;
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
  private static final DateTimeFormatter SENSOR_OBSERVED_AT =
      DateTimeFormatter.ofPattern("M/d HH:mm", Locale.KOREA).withZone(CLOCK.getZone());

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
    SystemBars.padForDisplay(findViewById(android.R.id.content), false);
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
      boardSensor = state.getInt("boardSensor", 0);
      boardHour = state.getInt("boardHour", NO_SLOT);
      String issue = state.getString("boardIssue");
      boardIssue = issue == null ? null : Issue.valueOf(issue);
      boardAscending = state.getBoolean("boardAscending");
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
    out.putString("boardIssue", boardIssue == null ? null : boardIssue.name());
    out.putBoolean("boardAscending", boardAscending);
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
    if (menuPopup != null) menuPopup.dismiss();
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
    } else if ("pet".equals(screen)) {
      refreshPetPage();
    } else if ("catalog".equals(screen) || "draw".equals(screen)) {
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
    LinearLayout form = login(true);
    TextView status = findViewById(R.id.login_status);
    store.refreshUser(
        error -> {
          if (isFinishing() || isDestroyed() || !"loading".equals(screen)) return;
          if (error == null) {
            screen = pending;
            render();
            return;
          }
          status.setVisibility(View.GONE);
          form.removeAllViews();
          TextView message = txt(error, 14, errorColor, false);
          message.setGravity(Gravity.CENTER);
          add(form, message);
          gap(form, 10);
          add(form, button("다시 시도", true, this::render));
          if (store.offline) {
            gap(form, 8);
            add(form, button("저장된 지도 보기", false, this::openHome));
          }
          gap(form, 8);
          add(form, button("다른 닉네임으로 접속", false, () -> {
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
    if (menuPopup != null) menuPopup.dismiss();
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
        login(false);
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
    boolean brandedHeader = isSecondaryTab(screen);
    setFieldContent(R.layout.page, brandedHeader);
    body = findViewById(R.id.body);
    LinearLayout top = findViewById(R.id.toolbar);
    if (brandedHeader) {
      top.setVisibility(View.GONE);
      bindAppHeader();
      bindBottomNavigation();
      return;
    }
    TextView back = button("‹", false, this::onBackPressed);
    back.setTextSize(24);
    back.setContentDescription("뒤로");
    top.addView(back, dp(48), dp(48));
    gap(top, 10);
    weighted(top, txt(title, 20, ink, true));
    if (preview()) smallTag(top, "테스트 모드");
  }

  private void home() {
    body = null;
    setFieldContent(R.layout.home, true);
    mapHost = findViewById(R.id.map);
    mapNotice = findViewById(R.id.map_notice);
    if (!preview() && foreground) {
      store.sensorMap().addListener(this);
      store.sensorMap().start();
    }
    legend = findViewById(R.id.legend);
    sheet = findViewById(R.id.sheet);
    UserState user = store.state();
    bindAppHeader();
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
    item.setCompoundDrawableTintList(ColorStateList.valueOf(selected ? WHITE : primary));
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

  private void bindAppHeader() {
    findViewById(R.id.app_header).setVisibility(View.VISIBLE);
    LinearLayout title = findViewById(R.id.app_header_title);
    eyebrow(title, "충북대학교", getColor(R.color.cbnu_header_caption));
    gap(title, 2);
    add(title, txt("C.E.T.", 23, WHITE, true));

    LinearLayout menu = findViewById(R.id.menu);
    TextView toggle = button("메뉴", false, () -> showMenu(menu));
    toggle.setTextColor(WHITE);
    ActionButtonStyle.apply(toggle, ActionButtonStyle.Tone.HEADER, 14);
    Drawable icon = getDrawable(R.drawable.menu_lines);
    icon.setBounds(0, 0, dp(18), dp(18));
    icon.setTint(WHITE);
    toggle.setCompoundDrawables(icon, null, null, null);
    toggle.setCompoundDrawablePadding(dp(4));
    toggle.setContentDescription("메뉴 열기");
    menu.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
  }

  private void showMenu(View anchor) {
    exitDeadline = 0;
    if (menuPopup != null && menuPopup.isShowing()) {
      menuPopup.dismiss();
      return;
    }
    String[] names = {"스킨 도감", "뽑기", "피드백", "일일 퀘스트", "설정"},
        pages = {"catalog", "draw", "board", "daily", "settings"};
    int[] icons = {R.drawable.book, R.drawable.menu_capsule, R.drawable.chat,
        R.drawable.menu_quest, R.drawable.sliders};
    LinearLayout panel = column();
    pad(panel, 5, 5);
    addMenuItem(panel, "지점 선택", R.drawable.menu_site_pin, true, this::chooseSite);
    for (int i = 0; i < names.length; i++) {
      String destination = pages[i];
      addMenuItem(panel, names[i], icons[i], false, () -> go(destination));
    }
    ScrollView scroll = new ScrollView(this);
    scroll.addView(panel);
    menuPopup = new PopupWindow(scroll, dp(152), -2, true);
    menuPopup.setOutsideTouchable(true);
    menuPopup.setBackgroundDrawable(shape(WHITE, 16, true));
    menuPopup.setElevation(dp(7));
    menuPopup.setOnDismissListener(() -> menuPopup = null);
    menuPopup.showAsDropDown(anchor, 0, dp(3), Gravity.END);
  }

  private void addMenuItem(LinearLayout panel, String label, int icon, boolean outlined,
                           Runnable action) {
    TextView item = button(label, false, () -> {
      menuPopup.dismiss();
      action.run();
    });
    item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    item.setTextSize(14);
    pad(item, 10, 5);
    ActionButtonStyle.apply(item, outlined ? ActionButtonStyle.Tone.ROSE : ActionButtonStyle.Tone.OUTLINE, 11);
    item.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
    item.setCompoundDrawablePadding(dp(9));
    add(panel, item);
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
    MapMarker marker = null;
    if (preview()) {
      for (MapMarker candidate : store.markers()) {
        if (candidate.sensorNo == e.sensorNo) {
          marker = candidate;
          break;
        }
      }
    } else {
      marker = store.sensorMap().marker(e.sensorNo);
    }
    LinearLayout line = row();
    add(sheet, line);
    LinearLayout title = column();
    weighted(line, title);
    eyebrow(title, "현재 센서");
    gap(title, 2);
    LinearLayout name = row();
    title.addView(name, -2, -2);
    name.addView(txt(sensorName(e), 22, ink, true), new LinearLayout.LayoutParams(-2, -2, 1));
    if (e.sensorNo != 0) addShadowStatus(name, marker);
    gap(line, 6);
    line.addView(button("센서 선택  ⌄", false, this::chooseSite));
    if (preview() && e.sensorNo != 0 && store.review.quest(e.sensorNo)) {
      add(sheet, button("현장 의뢰", false, () -> showSensorChoices("의견을 남길 시간대",
          Collections.singletonList(12), ReviewField::slot, hour -> openFormAt(e.sensorNo, hour))));
    }
    if (!preview() && e.sensorNo != 0) {
      if (quests != null && Objects.equals(store.id, questOwner)) {
        List<Quest> options = new ArrayList<>();
        for (Quest q : quests.quests) if (q.sensorNo == e.sensorNo) {
          options.add(q);
        }
        if (!options.isEmpty()) add(sheet, button("현장 의뢰", false, () ->
            showSensorChoices("의견을 남길 시간대", options,
                quest -> ResultText.slot(quest.slotStartHour) + " · 의견 " + quest.responseN + "건",
                this::openQuest)));
      }
    }
    if (e.sensorNo != 0) {
      MapMarker selectedMarker = marker;
      gap(sheet, 6);
      add(sheet, button("센서 상세 보기", false, () -> showSensorDetails(e, selectedMarker)));
    }
    gap(sheet, 6);
    LinearLayout metrics = row();
    add(sheet, metrics);
    metric(metrics, "온도", value(e.temperatureC, "°C"));
    gap(metrics, 7);
    metric(metrics, "습도", value(e.humidityRh, "%"));
  }

  private String sensorName(SiteEnvironment e) {
    if (e.sensorNo == 0) return "센서를 선택해 주세요";
    return SensorRegistry.isRegistered(e.sensorNo)
        && e.siteName.equals(SensorRegistry.toPublicName(e.sensorNo)) ? "센서 " + e.sensorNo : e.siteName;
  }

  private void addShadowStatus(LinearLayout name, MapMarker marker) {
    Boolean shadow = marker == null ? null : marker.isShadow;
    boolean shaded = Boolean.TRUE.equals(shadow);
    TextView status = txt(shadow == null ? "확인 중" : shaded ? "음영지역" : "일반 지역",
        11, shaded ? 0xff204c4d : muted, true);
    if (shaded) status.setContentDescription(SensorDetailText.shadow(marker));
    pad(status, 8, 4);
    status.setBackground(shape(shaded ? 0xffe5f1ef : WHITE, 16, !shaded));
    gap(name, 6);
    name.addView(status, -2, -2);
  }

  private void showSensorDetails(SiteEnvironment environment, MapMarker marker) {
    LinearLayout content = column();
    fillSensorDetails(content, environment, marker);
    AlertDialog dialog = sensorDialog("센서 상세 보기", content);
    ActionButtonStyle.show(dialog);
    if (!preview()) {
      store.db.getSiteEnvironment(environment.sensorNo, result -> {
        if (!isFinishing() && !isDestroyed() && dialog.isShowing() && result.ok) {
          fillSensorDetails(content, result.data, store.sensorMap().marker(environment.sensorNo));
        }
      });
    }
  }

  private void fillSensorDetails(LinearLayout content, SiteEnvironment e, MapMarker marker) {
    content.removeAllViews();
    boolean courseSensor = SensorRegistry.isCourseSensor(e.sensorNo);
    Double temperature = e.temperatureC;
    Double humidity = e.humidityRh;
    Integer carbonDioxide = courseSensor ? e.eco2Ppm : e.co2Ppm;
    Integer aqi = e.aqi;
    Integer tvoc = e.tvocPpb;
    Instant recent = e.lastObservedAt;
    if (marker != null) {
      recent = newerObservation(recent, marker.lastSeenAt);
      if (temperature == null) temperature = marker.temperatureC;
      if (carbonDioxide == null && marker.co2Ppm > 0) carbonDioxide = marker.co2Ppm;
    }
    for (Instant at : new Instant[] {e.tempMeasuredAt, e.humidityMeasuredAt, e.eco2MeasuredAt}) {
      recent = newerObservation(recent, at);
    }
    if (preview()) {
      for (Measurement sample : scan.visible) {
        if (sample.sensorNo != e.sensorNo) continue;
        temperature = sample.temperatureC;
        humidity = sample.humidityRh;
        carbonDioxide = sample.eco2Ppm;
        aqi = sample.aqi;
        tvoc = sample.tvocPpb;
        recent = newerObservation(recent, sample.measuredAt);
        break;
      }
    }

    add(content, sensorReading("센서 이름", sensorName(e)));
    addReadingDivider(content);
    addSensorDetailRow(content, "온도", value(temperature, "°C"), "습도", value(humidity, "%"));
    addSensorDetailRow(content, "공기질 지수 (AQI)", sensorReadingValue(aqi, ""),
        courseSensor ? "추정 이산화탄소 (eCO₂)" : "이산화탄소 (CO₂)",
        sensorReadingValue(carbonDioxide, " ppm"));
    add(content, sensorReading("총휘발성유기화합물 (TVOC)", sensorReadingValue(tvoc, " ppb")));
    addReadingDivider(content);
    addSensorDetailRow(content, "설치 좌표", marker == null ? "--" : SensorDetailText.location(marker),
        "최근 관측", recent == null ? "--" : SENSOR_OBSERVED_AT.format(recent));
  }

  private static Instant newerObservation(Instant current, Instant candidate) {
    return candidate != null && (current == null || candidate.isAfter(current)) ? candidate : current;
  }

  private static String sensorReadingValue(Integer reading, String unit) {
    return reading == null ? "--" : reading + unit;
  }

  private void addSensorDetailRow(LinearLayout content, String firstLabel, String firstValue,
                                  String secondLabel, String secondValue) {
    LinearLayout readings = row();
    readings.setGravity(Gravity.TOP);
    weighted(readings, sensorReading(firstLabel, firstValue));
    gap(readings, 12);
    weighted(readings, sensorReading(secondLabel, secondValue));
    add(content, readings);
    gap(content, 12);
  }

  private LinearLayout sensorReading(String label, String reading) {
    LinearLayout field = column();
    add(field, txt(label, 12, muted, false));
    gap(field, 3);
    add(field, txt(reading, 17, ink, true));
    return field;
  }

  private void metric(LinearLayout parent, String title, String val) {
    LinearLayout b = column();
    b.setBackground(shape(WHITE, 13, true));
    pad(b, 10, 6);
    weighted(parent, b);
    add(b, txt(title, 12, muted, false));
    add(b, txt(val, 20, ink, true));
  }

  private void chooseSite() {
    List<MapMarker> all = store.markers();
    if (all.isEmpty()) {
      toast("센서 목록을 불러오는 중이에요. 잠시 후 다시 눌러 주세요.");
      store.sensorMap().refreshMarkers();
      return;
    }
    showSensorChoices("센서 선택", all, marker -> "센서 " + marker.sensorNo, marker -> {
      if (!"home".equals(screen)) openHome();
      selectSensor(marker.sensorNo);
    });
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
        ActionButtonStyle.show(new AlertDialog.Builder(this).setMessage("앱 설정에서 위치 권한을 허용해 주세요.")
            .setPositiveButton("앱 설정", (d, w) -> startActivity(new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + getPackageName()))))
            .setNegativeButton("닫기", null).create());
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
    LinearLayout controls = scanControls();
    // 수집 시작은 항상 누를 수 있다. 권한이 없으면 이 버튼이 권한 요청을 띄우고, 허용되면 바로 실제 BLE 스캔을 시작한다.
    add(controls, button(ble.active ? "수집 중지" : "수집 시작", true, () -> {
      if (ble.active) ble.stop();
      else if (!BleScan.permitted(this)) askBlePermission();
      else startRealScan();
      render();
    }));
    scanResultCards();
    updateRealScan();
  }

  private LinearLayout scanControls() {
    gap(body, 6);
    add(body, txt("주변 센서 탐색", 29, ink, true));
    gap(body, 12);
    LinearLayout controls = card(body);
    LinearLayout title = row();
    add(controls, title);
    scanTitle = txt("", 18, ink, true);
    weighted(title, scanTitle);
    scanStatus = txt("", 11, primary, true);
    pad(scanStatus, 8, 4);
    scanStatus.setBackground(shape(getColor(R.color.cbnu_ripple), 16, false));
    title.addView(scanStatus, -2, -2);
    gap(controls, 6);
    scanTime = txt("", 15, muted, false);
    add(controls, scanTime);
    scanBar = bar(controls, 0, 10);
    gap(controls, 10);
    return controls;
  }

  private void scanResultCards() {
    heading(body, "수신 센서");
    LinearLayout list = card(body);
    scanList = txt("", 16, ink, false);
    add(list, scanList);
    heading(body, "최근 구간");
    LinearLayout result = card(body);
    scanResult = txt("", 15, ink, true);
    add(result, scanResult);
    scanValid = txt("", 17, primary, true);
    scanValid.setPadding(0, dp(4), 0, 0);
    add(result, scanValid);
    scanSensors = txt("", 13, ink, false);
    scanSensors.setPadding(0, dp(6), 0, 0);
    add(result, scanSensors);
    scanTotals = column();
    add(result, scanTotals);
    addReadingDivider(scanTotals);
    scanCounts = txt("", 13, muted, false);
    add(scanTotals, scanCounts);
    transfer = txt("", 13, primary, false);
    transfer.setPadding(0, dp(6), 0, 0);
    add(result, transfer);
    gap(body, 8);
    signalHint = button("지도 이동", false, this::openHome);
    add(body, signalHint);
  }

  private void updateRealScan() {
    String status = "";
    if (!BleScan.permitted(this)) status = "권한 필요";
    else if (!ble.bluetoothOn()) status = "블루투스 꺼짐";
    else if (ble.problem != null) status = "수집 오류";
    else if (ble.active && (!gps() || !permitted())) status = "위치 필요";
    updateScanControls(ble.active, ble.completed, ble.seconds(), status);
    updateScanReadings(ble.visible.values());
    updateRecentScan(ble.completed, ble.recentSensors, ble.recentNearestSensor,
        "이번 수집 누적 · 전송 " + ble.sentCount + "건 · 승인 기여 " + ble.creditedCount + "회",
        ble.transfer);
    signalHint.setVisibility(ble.silent() ? View.VISIBLE : View.GONE);
  }

  private void updateScanControls(boolean active, int completed, int sec, String status) {
    scanTitle.setText(active ? "●   수집 중" : "○   수집 대기");
    scanTime.setText("완료 " + completed + "구간   ·   현재 " + sec + " / 10초");
    scanBar.setProgress(sec);
    showScanText(scanStatus, status);
  }

  private void updateScanReadings(Iterable<Measurement> readings) {
    StringBuilder s = new StringBuilder();
    for (Measurement m : readings) {
      if (s.length() > 0) s.append("\n\n");
      s.append("센서 ").append(m.sensorNo).append("     ").append(m.rssiDbm).append(" dBm   ·   ")
          .append(time(m.collectedAt)).append("\n온도   ").append(value(m.temperatureC, "°C"));
      if (m.humidityRh != null) s.append("   ·   습도 ").append(value(m.humidityRh, "%"));
      if (m.co2Ppm != null) s.append("   ·   CO₂ ").append(m.co2Ppm).append(" ppm");
      if (m.eco2Ppm != null) s.append("   ·   eCO₂ ").append(m.eco2Ppm).append(" ppm");
    }
    scanList.setText(s.length() == 0 ? "수신된 신호가 없어요." : s.toString());
  }

  private void updateRecentScan(int completed, List<Integer> sensors, Integer nearest,
                                String totals, String transferStatus) {
    scanResult.setText(completed == 0 ? "아직 완료된 구간이 없어요." : "구간 " + completed + " 완료");
    scanResult.setTextColor(completed == 0 ? muted : ink);
    showScanText(scanValid, completed == 0 ? "" : sensors.isEmpty()
        ? "유효 데이터 없음 · 0건" : "유효 데이터 수집 · " + sensors.size() + "건");
    StringJoiner sensorNames = new StringJoiner(", ");
    for (int sensor : sensors) sensorNames.add(String.valueOf(sensor));
    String sensorSummary = sensors.isEmpty() ? "" : "수신 센서 " + sensorNames;
    if (nearest != null) sensorSummary += " · 가장 가까운 센서 " + nearest;
    showScanText(scanSensors, sensorSummary);
    scanCounts.setText(totals);
    scanTotals.setVisibility(completed == 0 ? View.GONE : View.VISIBLE);
    showScanText(transfer, transferStatus);
  }

  private void showScanText(TextView view, String text) {
    view.setText(text);
    view.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
  }

  private void scanPage() {
    page("센서 수집");
    if (!preview()) {
      realScanPage();
      return;
    }
    eyebrow(body, "BLE   /   모의 신호");
    LinearLayout c = scanControls();
    boolean bt = flag("bt", true), permission = flag("blePerm", true);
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
      add(c, button("테스트 설정 열기", false, () -> go("settings")));
    }
    scanResultCards();
    add(body, button("전송 상태 예시 선택", false, this::transferExamples));
    updateScan();
  }

  private void updateScan() {
    updateScanControls(scan.active, scan.completed, scan.active ? scan.tick % 10 : 0,
        !flag("blePerm", true) ? "권한 필요" : !flag("bt", true) ? "블루투스 꺼짐" : "");
    updateScanReadings(scan.visible);
    updateRecentScan(scan.completed, scan.recentSensors, scan.recentNearestSensor,
        "이번 수집 누적 · 전송 0건 · 승인 기여 0회", transferLabel());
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
      add(f, button("테스트 기록 초기화", false, () -> ActionButtonStyle.show(new AlertDialog.Builder(this)
          .setMessage("이 기기의 테스트 글, 지급 내역, 수신 예시를 지울까요?")
          .setNegativeButton("취소", null).setPositiveButton("초기화", (dialog, item) -> {
            stopScan(); scan.reset(); store.review.prefs.edit().clear().apply();
            promptSensor = 0;
            store.device.edit().putInt("reviewOffset", 0).apply();
            openHome();
          }).create())));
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
