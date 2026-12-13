package com.opensrc.cet;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.core.view.WindowCompat;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.opensrc.cet.analysis.SensorRegistry;
import com.opensrc.cet.analysis.SiteEnvironmentRules;
import com.opensrc.cet.data.*;
import com.opensrc.cet.pet.*;
import com.opensrc.cet.results.ResultText;
import java.time.LocalDate;
import java.util.*;

abstract class FieldPages extends Ui {
  FieldStore store;
  LinearLayout body;
  String screen;
  int boardSensor, boardHour = NO_SLOT;
  Issue boardIssue;
  boolean boardAscending;
  int formSensor, formHour = -1;
  private static final long FEED_REPEAT_MS = 140;
  private TextView petLevel, petProgress, petFood, feedButton;
  private ProgressBar petProgressBar;
  private LinearLayout petScene;
  private long displayedPetLevel;
  private TextView heldFeedButton;
  private final Deque<FeedResult> pendingGrowthNotices = new ArrayDeque<>();
  private AlertDialog growthDialog;
  private boolean petUiResumed;
  private boolean petRefreshDeferred;
  private final Runnable repeatFeed = new Runnable() {
    @Override public void run() {
      TextView button = heldFeedButton;
      if (button == null) return;
      if (!button.isAttachedToWindow() || !button.hasWindowFocus() || !button.isPressed()
          || hasGrowthNotice()) {
        stopFeedRepeat();
        finishFeedPress();
        return;
      }
      // Wait for the previous result before accepting another automatic feed.
      if (store.pendingFeeds() > 0) {
        store.resumeFeeds(FieldPages.this::onFed);
      } else if (!givePetFood()) {
        stopFeedRepeat();
        finishFeedPress();
        return;
      }
      if (heldFeedButton == button) button.postDelayed(this, FEED_REPEAT_MS);
    }
  };

  boolean preview() { return store.review != null; }

  abstract void go(String page);

  abstract void render();

  abstract void page(String title);

  abstract void openHome();

  abstract void openBoard();

  abstract void setGps(boolean enabled);

  abstract void stopScan();

  abstract void showFoodEarned(long amount);

  void setFieldContent(int layout, boolean brandedHeader) {
    setContentView(layout);
    int insetColor = getColor(brandedHeader ? R.color.cbnu_header_top : R.color.cbnu_screen);
    View content = findViewById(android.R.id.content);
    content.setBackgroundColor(insetColor);
    WindowCompat.getInsetsController(getWindow(), content).setAppearanceLightStatusBars(!brandedHeader);
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      getWindow().setStatusBarColor(insetColor);
    }
  }

  void toast(String message) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
  }

  void change(String message) {
    render();
    toast(message);
  }

  void scene(LinearLayout p, PetState pet, int height) {
    p.addView(
        new FieldScene(this, (int) pet.level, pet.equippedCostume, pet.stars(pet.equippedCostume),
            store.petEnvironment()),
        -1,
        dp(height));
  }

  String stage(PetStage s) {
    switch (s) {
      case EGG:
        return "알";
      case BABY:
        return "어린 우왕이";
      case HATCHLING:
        return "중학생 우왕이";
      case ADULT:
        return "성체 우왕이";
      default:
        return "";
    }
  }

  LinearLayout login(boolean restoringAccount) {
    body = null;
    setFieldContent(R.layout.login, false);
    LinearLayout content = findViewById(R.id.login_content);
    TextView university = txt("충북대학교", 13, primary, true);
    university.setGravity(Gravity.CENTER);
    add(content, university);
    gap(content, 6);
    TextView title = txt("C.E.T.", 36, ink, true);
    title.setGravity(Gravity.CENTER);
    add(content, title);
    gap(content, 18);
    content.addView(new FieldScene(this, 1, null, null), -1, dp(120));
    gap(content, 15);
    LinearLayout form = card(content);
    EditText name = new EditText(this);
    name.setId(R.id.nickname_field);
    name.setSingleLine();
    name.setHint("닉네임 2~10자");
    name.setTextSize(16);
    name.setGravity(Gravity.CENTER);
    name.setEnabled(!restoringAccount);
    add(form, name);
    TextView error = txt("", 13, errorColor, false);
    error.setGravity(Gravity.CENTER);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    error.setVisibility(View.GONE);
    add(form, error);
    gap(form, 5);
    TextView status = findViewById(R.id.login_status);
    status.setText("펫 정보를 불러오는 중이에요...");
    if (restoringAccount) status.setVisibility(View.VISIBLE);
    LinearLayout actions = row();
    add(form, actions);
    for (boolean register : new boolean[] {true, false}) {
      if (!register) gap(actions, 8);
      weighted(
          actions,
          button(
              register ? "가입" : "로그인",
              register,
              () -> {
                error.setVisibility(View.GONE);
                status.setVisibility(View.VISIBLE);
                setEnabledAll(actions, false);
                store.enter(
                    name.getText().toString(),
                    register,
                    problem -> {
                      if (isFinishing() || isDestroyed() || !"login".equals(screen)) return;
                      status.setVisibility(View.GONE);
                      setEnabledAll(actions, true);
                      if (problem != null) {
                        error.setText(problem);
                        error.setVisibility(View.VISIBLE);
                        return;
                      }
                      openHome();
                    });
                if (status.isShown()) {
                  getSystemService(InputMethodManager.class)
                      .hideSoftInputFromWindow(name.getWindowToken(), 0);
                }
              }));
    }
    if (restoringAccount) setEnabledAll(actions, false);
    return form;
  }

  void setEnabledAll(LinearLayout group, boolean enabled) {
    for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(enabled);
  }

  void updateHeaderFood() {
    TextView balance = findViewById(R.id.header_food_balance);
    if (balance == null || !store.loaded()) return;
    long amount = store.availableFood();
    balance.setText("🍓 " + amount);
    balance.setContentDescription("보유 먹이 " + amount + "개");
  }

  void pet() {
    page("내 펫");
    petRefreshDeferred = false;
    if (store.offline) copy(body, "오프라인 · " + store.cachedTime());
    UserState u = store.state();
    PetState p = u.pet;
    LinearLayout identity = row();
    add(body, identity);
    petLevel = txt("", 26, ink, true);
    identity.addView(petLevel, -2, -2);
    gap(identity, 12);
    TextView nickname = button(store.petNickname(), false, this::editPetNickname);
    nickname.setTextSize(22);
    nickname.setTextColor(ink);
    Drawable edit = getDrawable(android.R.drawable.ic_menu_edit).mutate();
    edit.setTint(primary);
    edit.setBounds(0, 0, dp(18), dp(18));
    nickname.setCompoundDrawables(null, null, edit, null);
    nickname.setCompoundDrawablePadding(dp(8));
    nickname.setContentDescription(store.petNickname() + " · 펫 별명 변경");
    identity.addView(nickname, -2, -2);
    gap(body, 12);
    petScene = column();
    add(body, petScene);
    displayedPetLevel = -1;
    petSpeechBubble();
    heading(body, "성장 기록");
    LinearLayout c = card(body);
    petProgress = txt("", 16, ink, true);
    add(c, petProgress);
    gap(c, 6);
    petProgressBar = bar(c, 0, 1);
    gap(c, 8);
    petFood = txt("", 14, muted, false);
    add(c, petFood);
    gap(c, 8);
    feedButton = button("먹이 1개 주기", true, this::givePetFood);
    bindFeedHold(feedButton);
    add(c, feedButton);
    updatePetGrowth(p);
    heading(body, "오늘의 수집 진행도");
    int normal = store.progressIsCurrent() ? u.normalRemainder : 0;
    int shadow = store.progressIsCurrent() ? u.shadowRemainder : 0;
    LinearLayout quota = card(body);
    add(quota, txt("일반 지역   " + normal + " / 5", 15, ink, true));
    bar(quota, normal, 5);
    gap(quota, 8);
    add(quota, txt("음영 지역   " + shadow + " / 5", 15, ink, true));
    bar(quota, shadow, 5);
    gap(body, 12);
    add(body, button("랭킹", false, () -> go("rank")));
    if (!preview() && !hasGrowthNotice() && store.pendingFeeds() > 0) store.resumeFeeds(this::onFed);
  }

  private void updatePetGrowth(PetState pet) {
    int pending = preview() ? 0 : store.pendingFeeds();
    long available = store.availableFood();
    petLevel.setText("Lv." + pet.level);
    if (displayedPetLevel != pet.level) {
      petScene.removeAllViews();
      scene(petScene, pet, 145);
      displayedPetLevel = pet.level;
    }
    petProgress.setText("다음 레벨까지   " + pet.progress + " / " + (pet.level + 1));
    petProgressBar.setMax((int) pet.level + 1);
    petProgressBar.setProgress((int) pet.progress);
    petFood.setText("보유 먹이 " + available + "개   ·   " + FieldStore.costumeName(pet.equippedCostume));
    feedButton.setText(pending == 0 ? "먹이 1개 주기" : "먹이 1개 주기 · 전송 중 " + pending);
    boolean canFeed = !preview() && !hasGrowthNotice() && available > 0;
    feedButton.setEnabled(canFeed || heldFeedButton == feedButton);
    feedButton.setAlpha(canFeed ? 1f : .52f);
  }

  private boolean givePetFood() {
    if (preview() || !"pet".equals(screen) || hasGrowthNotice()
        || store.state().pet.foodBalance <= store.pendingFeeds()) return false;
    store.feed(this::onFed);
    updateHeaderFood();
    updatePetGrowth(store.state().pet);
    return true;
  }

  private void bindFeedHold(TextView button) {
    button.setOnLongClickListener(view -> {
      if (hasGrowthNotice()) return true;
      if (button.isPressed()) {
        heldFeedButton = button;
        repeatFeed.run();
      } else {
        givePetFood();
      }
      return true;
    });
    button.setOnTouchListener((view, event) -> {
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
          stopFeedRepeat();
          button.post(FieldPages.this::finishFeedPress);
          break;
        default:
          break;
      }
      return false;
    });
    button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
      @Override public void onViewAttachedToWindow(View view) {}
      @Override public void onViewDetachedFromWindow(View view) {
        if (heldFeedButton == button) {
          stopFeedRepeat();
          getWindow().getDecorView().post(FieldPages.this::showPendingGrowth);
        }
      }
    });
  }

  private void stopFeedRepeat() {
    if (heldFeedButton == null) return;
    heldFeedButton.removeCallbacks(repeatFeed);
    heldFeedButton = null;
  }

  void refreshPetPage() {
    if (heldFeedButton == null) {
      render();
    } else {
      petRefreshDeferred = true;
      updatePetGrowth(store.state().pet);
    }
  }

  private void finishFeedPress() {
    if ("pet".equals(screen) && feedButton != null && feedButton.isAttachedToWindow()) {
      if (petRefreshDeferred) render();
      else updatePetGrowth(store.state().pet);
    }
    showPendingGrowth();
  }

  @Override protected void onPause() {
    petUiResumed = false;
    stopFeedRepeat();
    super.onPause();
  }

  @Override protected void onResume() {
    super.onResume();
    petUiResumed = true;
    finishFeedPress();
  }

  /** A growth event ends the current press before the notice is shown. */
  void onFed(FeedResult result, String error) {
    if (isFinishing() || isDestroyed()) return;
    updateHeaderFood();
    if (error != null) {
      stopFeedRepeat();
      toast(error);
      finishFeedPress();
      return;
    }
    if (result.leveledUp || result.evolved) {
      stopFeedRepeat();
      if (feedButton != null) {
        feedButton.cancelLongPress();
        feedButton.setPressed(false);
      }
      if (store.claimGrowthNotice(result)) pendingGrowthNotices.addLast(result);
      finishFeedPress();
    } else if ("pet".equals(screen)) {
      updatePetGrowth(store.state().pet);
    }
  }

  private boolean hasGrowthNotice() {
    return growthDialog != null || !pendingGrowthNotices.isEmpty();
  }

  private void showPendingGrowth() {
    if (pendingGrowthNotices.isEmpty() || !petUiResumed || growthDialog != null
        || isFinishing() || isDestroyed()) return;
    FeedResult event = pendingGrowthNotices.removeFirst();
    LinearLayout panel = column();
    pad(panel, 18, 14);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(panel);
    AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).setCancelable(false).create();
    if (event.evolved) {
      showEvolution(panel, dialog, event.pet);
    } else {
      showLevelUp(panel, dialog, event.pet);
    }
    growthDialog = dialog;
    dialog.setOnDismissListener(ignored -> {
      growthDialog = null;
      finishFeedPress();
    });
    dialog.show();
  }

  private void showLevelUp(LinearLayout panel, AlertDialog dialog, PetState next) {
    dialog.getWindow().setBackgroundDrawableResource(R.drawable.pet_level_up_panel);
    addCenteredText(panel, "레벨업!", 21, REWARD_GOLD);
    gap(panel, 3);
    addCenteredText(panel, "Lv." + next.level, 38, WHITE);
    SkinPreviewView art = new SkinPreviewView(this, (int) next.level, next.equippedCostume, false);
    art.setStars(next.stars(next.equippedCostume));
    art.setBackgroundResource(R.drawable.pet_level_up_glow);
    panel.addView(art, -1, dp(156));
    gap(panel, 8);
    add(panel, button("확인", false, dialog::dismiss));
  }

  private void showEvolution(LinearLayout panel, AlertDialog dialog, PetState next) {
    dialog.getWindow().setBackgroundDrawable(shape(EvolutionView.BACKGROUND_COLOR, 20, false));
    TextView title = txt("진화하고 있어요…", 21, WHITE, true);
    title.setGravity(Gravity.CENTER);
    title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    add(panel, title);
    gap(panel, 8);

    TextView confirm = button("확인", true, dialog::dismiss);
    confirm.setVisibility(View.INVISIBLE);
    EvolutionView cut = new EvolutionView(this, (int) next.level - 1, (int) next.level,
        next.equippedCostume, next.stars(next.equippedCostume), () -> {
          if (!dialog.isShowing()) return;
          title.setText("진화했어요! · Lv." + next.level);
          confirm.setVisibility(View.VISIBLE);
        });
    panel.addView(cut, -1, dp(230));
    gap(panel, 8);
    add(panel, confirm);
  }

  static String starText(int stars) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < 3; i++) s.append(i < stars ? '★' : '☆');
    return s.toString();
  }

  static int rarityColor(String rarity) {
    return Costumes.SSR.equals(rarity) ? 0xffd9a400 : Costumes.SR.equals(rarity) ? 0xff8a4fd8 : 0xff3d8be0;
  }

  private void editPetNickname() {
    LinearLayout form = column();
    pad(form, 24, 12);
    add(form, txt("별명", 13, muted, false));
    gap(form, 6);
    EditText nickname = new EditText(this);
    nickname.setId(R.id.pet_nickname_field);
    nickname.setSingleLine(true);
    nickname.setTextSize(18);
    nickname.setHint("펫 별명");
    nickname.setText(store.petNickname());
    nickname.selectAll();
    pad(nickname, 12, 8);
    nickname.setBackground(shape(WHITE, 12, true));
    nickname.setMinHeight(dp(48));
    add(form, nickname);
    gap(form, 18);
    LinearLayout actions = row();
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    add(form, actions);
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle("펫 별명 변경").setView(form).create();
    actions.addView(button("취소", false, dialog::dismiss), -2, -2);
    gap(actions, 8);
    actions.addView(button("저장", true, () -> {
      String name = nickname.getText().toString().replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
      if (name.isEmpty()) {
        nickname.setError("별명을 입력해 주세요.");
        return;
      }
      store.setPetNickname(name);
      dialog.dismiss();
      render();
    }), -2, -2);
    dialog.getWindow().setBackgroundDrawable(shape(paper, 20, false));
    dialog.show();
  }

  private void petSpeechBubble() {
    gap(body, 5);
    ImageView tail = new ImageView(this);
    tail.setImageResource(R.drawable.pet_speech_tail);
    LinearLayout.LayoutParams tailSize = new LinearLayout.LayoutParams(dp(16), dp(8));
    tailSize.gravity = Gravity.CENTER_HORIZONTAL;
    body.addView(tail, tailSize);
    LinearLayout bubble = card(body);
    SiteEnvironment received = store.lastReceived();
    if (!SensorRegistry.isRegistered(received.sensorNo)) {
      TextView empty = txt("아직 수신한 기록이 없어요.", 15, muted, false);
      empty.setGravity(Gravity.CENTER);
      empty.setMinHeight(dp(48));
      add(bubble, empty);
      return;
    }

    String name = received.siteName;
    if (name.isEmpty() || name.equals(SensorRegistry.toPublicName(received.sensorNo))) {
      name = "센서 " + received.sensorNo;
    }
    add(bubble, txt(name, 15, ink, true));
    gap(bubble, 8);
    View divider = new View(this);
    divider.setBackgroundColor(lineColor);
    bubble.addView(divider, -1, dp(1));
    gap(bubble, 7);
    LinearLayout readings = row();
    readings.setGravity(Gravity.TOP);
    add(bubble, readings);
    SiteEnvironmentRules rules = new SiteEnvironmentRules(received.sensorNo);
    rules.include(received.sensorNo, received.temperatureC, received.tempMeasuredAt,
        received.humidityRh, received.humidityMeasuredAt, received.eco2Ppm, received.eco2MeasuredAt);
    switch (rules.temperatureState()) {
      case HOT: addPetReading(readings, "온도", received.temperatureC, "°C", "더위", 0xfff9e7ed, primary); break;
      case COLD: addPetReading(readings, "온도", received.temperatureC, "°C", "추위", 0xffe4eef7, 0xff365674); break;
      case NORMAL: addPetReading(readings, "온도", received.temperatureC, "°C", "적정", paper, muted); break;
      default: addPetReading(readings, "온도", null, "°C", "", paper, muted); break;
    }
    gap(readings, 8);
    switch (rules.humidityState()) {
      case DRY: addPetReading(readings, "습도", received.humidityRh, "%", "건조", 0xfff6ecd7, 0xff775221); break;
      case HUMID: addPetReading(readings, "습도", received.humidityRh, "%", "습함", 0xffe5f1ef, 0xff204c4d); break;
      case NORMAL: addPetReading(readings, "습도", received.humidityRh, "%", "적정", paper, muted); break;
      default: addPetReading(readings, "습도", null, "%", "", paper, muted); break;
    }
  }

  private void addPetReading(LinearLayout readings, String label, Double measurement, String unit,
                             String state, int background, int color) {
    LinearLayout field = column();
    weighted(readings, field);
    add(field, txt(label, 12, muted, false));
    LinearLayout value = row();
    add(field, value);
    String number = measurement == null ? "--" : String.format(Locale.KOREA, "%.1f%s", measurement, unit);
    value.addView(txt(number, 16, ink, true), -2, -2);
    if (!state.isEmpty()) {
      gap(value, 8);
      TextView tag = txt(state, 11, color, true);
      pad(tag, 6, 3);
      tag.setBackground(shape(background, 12, false));
      value.addView(tag, -2, -2);
    }
  }

  void catalog() {
    page("스킨 도감");
    PetState pet = store.state().pet;
    LinearLayout summary = row();
    add(card(body), summary);
    ImageView equipped = skinIcon(pet.equippedCostume, false);
    equipped.setBackground(shape(0xfffbe9ef, 12, false));
    pad(equipped, 5, 5);
    summary.addView(equipped, dp(65), dp(70));
    gap(summary, 14);
    LinearLayout current = column();
    weighted(summary, current);
    add(current, txt("현재 착용", 13, muted, false));
    gap(current, 5);
    add(current, txt(FieldStore.costumeName(pet.equippedCostume), 21, ink, true));

    for (String rarity : new String[] {Costumes.SSR, Costumes.SR, Costumes.R}) {
      addSkinSection(rarity, pet);
    }
    showPageFooter(button("스킨 뽑으러 가기", true, () -> go("draw")));
  }

  private void showPageFooter(View action) {
    LinearLayout footer = findViewById(R.id.page_footer);
    footer.setVisibility(View.VISIBLE);
    View divider = new View(this);
    divider.setBackgroundColor(lineColor);
    footer.addView(divider, -1, dp(1));
    LinearLayout.LayoutParams drawPosition = new LinearLayout.LayoutParams(-1, -2);
    drawPosition.setMargins(dp(20), dp(12), dp(20), dp(10));
    footer.addView(action, drawPosition);
    SystemBars.padForNavigationBar(footer);
  }

  private void addSkinSection(String rarity, PetState pet) {
    gap(body, 16);
    add(body, txt(rarity, 18, rarityColor(rarity), true));
    gap(body, 4);
    LinearLayout gridRow = row();
    int column = 0;
    for (String code : Costumes.ALL) {
      if (!rarity.equals(Costumes.rarity(code))) continue;
      if (column == 4) {
        gridRow = row();
        column = 0;
      }
      if (column == 0) {
        gap(body, 7);
        add(body, gridRow);
      } else {
        gap(gridRow, 7);
      }
      gridRow.addView(skinTile(code, pet), new LinearLayout.LayoutParams(0, dp(82), 1));
      column++;
    }
    while (column < 4) {
      gap(gridRow, 7);
      weighted(gridRow, new Space(this));
      column++;
    }
  }

  private LinearLayout skinTile(String code, PetState pet) {
    boolean owned = pet.ownedCostumes.contains(code);
    boolean equipped = code.equals(pet.equippedCostume);
    int stars = owned ? pet.stars(code) : 0;
    LinearLayout tile = column();
    pad(tile, 5, 5);
    tile.setGravity(Gravity.CENTER_HORIZONTAL);
    ActionButtonStyle.apply(tile, equipped ? ActionButtonStyle.Tone.LAVENDER : ActionButtonStyle.Tone.OUTLINE, 12);
    tile.setFocusable(true);
    tile.setContentDescription(FieldStore.costumeName(code) + " · "
        + (equipped ? "착용 중" : owned ? "보유" : "미보유") + (owned ? " · " + stars + "성" : ""));
    tile.setOnClickListener(view -> showSkinDetail(code));
    tile.addView(skinIcon(code, !owned), new LinearLayout.LayoutParams(-1, 0, 1));
    if (stars > 0) {
      TextView badge = skinStarBadge(stars);
      badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      tile.addView(badge, -2, -2);
    }
    return tile;
  }

  private ImageView skinIcon(String code, boolean grayscale) {
    ImageView image = new ImageView(this);
    int resource = PetArt.costumeResource(code);
    image.setImageResource(resource == 0 ? R.drawable.uwang_base : resource);
    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    if (grayscale) image.setColorFilter(PetArt.grayscaleCostumeFilter());
    return image;
  }

  private TextView skinStarBadge(int stars) {
    TextView badge = txt(skinStars(stars), 11, 0xff956100, true);
    badge.setGravity(Gravity.CENTER);
    pad(badge, 5, 2);
    badge.setBackground(shape(0xfffbedcf, 12, false));
    return badge;
  }

  private static String skinStars(int stars) {
    return stars == 0 ? "☆" : String.join("", Collections.nCopies(stars, "⭐"));
  }

  private AlertDialog skinDetailDialog;
  private UUID catalogEquipOwner;

  private void showSkinDetail(String code) {
    PetState pet = store.state().pet;
    String name = FieldStore.costumeName(code);
    String rarity = Costumes.rarity(code);
    boolean owned = pet.ownedCostumes.contains(code);
    boolean equipped = code.equals(pet.equippedCostume);
    int stars = owned ? pet.stars(code) : 0;
    LinearLayout detail = column();
    pad(detail, 18, 16);

    LinearLayout title = row();
    detail.addView(title, -2, -2);
    title.addView(txt(name, 23, ink, true), new LinearLayout.LayoutParams(-2, -2, 1));
    if (owned) {
      gap(title, 8);
      TextView actual = skinStarBadge(stars);
      actual.setContentDescription("보유 성급 " + stars + "성");
      title.addView(actual, -2, -2);
    }
    gap(detail, 8);
    LinearLayout status = row();
    add(detail, status);
    TextView grade = txt(rarity, 12, rarityColor(rarity), true);
    int gradeBackground = Costumes.SSR.equals(rarity) ? 0xfffbedcf
        : Costumes.SR.equals(rarity) ? 0xfff1eaf9 : 0xffe6f0fa;
    grade.setBackground(shape(gradeBackground, 10, false));
    pad(grade, 9, 4);
    status.addView(grade, -2, -2);
    gap(status, 10);
    add(status, txt(equipped ? "착용 중" : owned ? "보유" : "미보유", 13, muted, false));
    gap(detail, 13);

    SkinPreviewView preview = new SkinPreviewView(this, code, !owned);
    preview.setBackground(shape(!owned ? 0xfff4ebfa : 0xfffbe9ef, 15, false));
    detail.addView(preview, -1, dp(190));
    gap(detail, 13);
    add(detail, txt("성급 미리보기", 16, ink, true));
    gap(detail, 8);
    LinearLayout levels = row();
    add(detail, levels);
    List<TextView> choices = new ArrayList<>(Costumes.MAX_STARS + 1);
    for (int level = 0; level <= Costumes.MAX_STARS; level++) {
      if (level > 0) gap(levels, 5);
      int previewLevel = level;
      TextView choice = button(skinStars(level), false,
          () -> selectSkinPreviewLevel(preview, choices, previewLevel));
      choice.setContentDescription(level + "성 효과 미리보기");
      choice.setSingleLine();
      choice.setTextSize(15);
      pad(choice, 2, 4);
      ActionButtonStyle.applySelection(choice, 12);
      choice.setTextColor(new ColorStateList(
          new int[][] {new int[] {android.R.attr.state_selected}, new int[0]},
          new int[] {WHITE, primary}));
      weighted(levels, choice);
      choices.add(choice);
    }
    selectSkinPreviewLevel(preview, choices, stars);
    addReadingDivider(detail);

    ScrollView scroll = new ScrollView(this);
    scroll.addView(detail);
    AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).create();
    dialog.getWindow().setBackgroundDrawable(shape(paper, 20, false));
    LinearLayout actions = row();
    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    add(detail, actions);
    actions.addView(button("닫기", !owned, dialog::dismiss), -2, -2);
    if (owned) {
      gap(actions, 8);
      TextView equip = button(equipped ? "착용 해제" : "착용", true, () -> {});
      equip.setOnClickListener(view -> changeCatalogOutfit(code, equip));
      actions.addView(equip, -2, -2);
    }
    skinDetailDialog = dialog;
    dialog.setOnDismissListener(ignored -> {
      if (skinDetailDialog == dialog) skinDetailDialog = null;
    });
    dialog.show();
  }

  private void selectSkinPreviewLevel(SkinPreviewView preview, List<TextView> choices, int stars) {
    preview.setStars(stars);
    preview.setContentDescription(stars + "성 스킨 효과 미리보기");
    for (int index = 0; index < choices.size(); index++) {
      choices.get(index).setSelected(index == stars);
    }
  }

  private void changeCatalogOutfit(String code, TextView action) {
    UUID owner = store.id;
    if (owner == null || owner.equals(catalogEquipOwner)) return;
    PetState pet = store.state().pet;
    if (!pet.ownedCostumes.contains(code)) return;
    boolean remove = code.equals(pet.equippedCostume);
    catalogEquipOwner = owner;
    action.setEnabled(false);
    store.equip(remove ? null : code, error -> {
      if (owner.equals(catalogEquipOwner)) catalogEquipOwner = null;
      if (isFinishing() || isDestroyed() || !"catalog".equals(screen)) return;
      if (error != null) {
        action.setEnabled(true);
        toast(error);
        return;
      }
      int position = ((ScrollView) body.getParent()).getScrollY();
      if (skinDetailDialog != null) skinDetailDialog.dismiss();
      render();
      ScrollView updated = (ScrollView) body.getParent();
      updated.post(() -> updated.scrollTo(0, position));
    });
  }

  private boolean drawingOutfit;
  private long drawStartedAt, capsuleDispensedAt;
  private final Handler drawHandler = new Handler(Looper.getMainLooper());
  private CapsuleMachineView capsuleMachine;
  private List<DrawResult.Drop> pendingDrawResults;
  private UUID drawOwner;
  private AlertDialog drawDialog;
  private static final int REWARD_GOLD = 0xffffdf9a;
  private static final int DRAW_REWARD_TILE = 0xff762844;

  @Override protected void onDestroy() {
    stopFeedRepeat();
    pendingGrowthNotices.clear();
    if (growthDialog != null) {
      growthDialog.setOnDismissListener(null);
      growthDialog.dismiss();
      growthDialog = null;
    }
    drawHandler.removeCallbacksAndMessages(null);
    if (skinDetailDialog != null) skinDetailDialog.dismiss();
    if (drawDialog != null) drawDialog.dismiss();
    super.onDestroy();
  }

  void drawPage() {
    if (!Objects.equals(drawOwner, store.id)) {
      drawOwner = store.id;
      drawHandler.removeCallbacksAndMessages(null);
      drawingOutfit = false;
      capsuleDispensedAt = 0;
      pendingDrawResults = null;
    }
    page("우왕이 스킨 뽑기");
    ((ScrollView) body.getParent()).setBackgroundResource(R.drawable.draw_screen_background);
    PetState pet = store.state().pet;
    LinearLayout balanceRow = row();
    balanceRow.setGravity(Gravity.END);
    add(body, balanceRow);
    TextView balance = smallTag(balanceRow, preview() ? "테스트 모드" : "🍓 " + pet.foodBalance);
    if (!preview()) balance.setContentDescription("보유 열매 " + pet.foodBalance + "개");
    gap(body, 22);
    capsuleMachine = new CapsuleMachineView(this);
    capsuleMachine.setBackgroundResource(R.drawable.draw_machine_glow);
    capsuleMachine.showDraw(drawingOutfit ? drawStartedAt : 0, capsuleDispensedAt);
    body.addView(capsuleMachine, -1, dp(326));
    LinearLayout infoRow = row();
    infoRow.setGravity(Gravity.END);
    add(body, infoRow);
    TextView info = button("ⓘ 확률 정보", false, this::showDrawOdds);
    info.setTextSize(13);
    if (drawingOutfit || pendingDrawResults != null) inactive(info);
    infoRow.addView(info, -2, -2);
    gap(body, 10);
    LinearLayout actions = row();
    add(body, actions);
    Map<String, Integer> stars = drawStars(pet);
    int available = preview() ? PetCostumes.candidates(stars).size() : PetCostumes.remainingDraws(stars);
    int pending = store.pendingDrawCount();
    weighted(actions, drawOption(false, pet, available, pending));
    gap(actions, 10);
    weighted(actions, drawOption(true, pet, available, pending));
    showPageFooter(button("스킨 도감 보기", false, () -> go("catalog")));
    if (!drawingOutfit && pendingDrawResults != null) capsuleMachine.post(this::revealDrawResults);
  }

  private Map<String, Integer> drawStars(PetState pet) {
    Map<String, Integer> stars = PetCostumes.starsOf(pet.ownedCostumes, pet.costumeStars);
    if (preview()) stars.replaceAll((code, level) -> Costumes.MAX_STARS);
    return stars;
  }

  private TextView drawOption(boolean bundle, PetState pet, int available, int pending) {
    int count = bundle ? PetCostumes.BUNDLE_DRAWS : 1;
    long cost = bundle ? PetCostumes.BUNDLE_COST : PetCostumes.DRAW_COST;
    String label = bundle ? "10+1회" : "1회";
    String unavailable = "";
    if (pending != count) {
      if (!preview() && pet.level < 16) unavailable = "Lv.16부터";
      else if (available == 0) unavailable = "뽑기 완료";
      else if (available < count) unavailable = "남은 횟수 부족";
      else if (!preview() && pet.foodBalance < cost) unavailable = "🍓 부족";
    }
    String caption = preview() ? "무료" : "🍓 ×" + cost;
    String status = drawingOutfit ? "뽑는 중…" : pending == count ? "결과 확인" : unavailable;
    TextView action = button(label + "\n" + caption + (status.isEmpty() ? "" : "\n" + status),
        true, () -> startSkinDraw(bundle));
    action.setMinHeight(dp(68));
    action.setContentDescription(label + " 뽑기 · " + (preview() ? "무료" : "열매 " + cost + "개")
        + (status.isEmpty() ? "" : " · " + status));
    if (drawingOutfit || pendingDrawResults != null || (pending != 0 && pending != count)
        || !unavailable.isEmpty()) inactive(action);
    return action;
  }

  private void showDrawOdds() {
    Map<String, Integer> stars = drawStars(store.state().pet);
    Map<String, Double> odds = PetCostumes.costumeOdds(stars);
    if (preview()) {
      List<String> available = PetCostumes.candidates(stars);
      odds.replaceAll((code, value) -> available.contains(code) ? 1.0 / available.size() : 0);
    }

    LinearLayout content = column();
    pad(content, 18, 17);
    add(content, txt("확률 정보", 23, ink, true));
    gap(content, 8);
    copy(content, preview() ? "테스트 뽑기 1회 기준" : "1회 기준 · 현재 보유 성급 반영");
    addReadingDivider(content);
    LinearLayout header = row();
    add(content, header);
    addDrawOddsRow(header, "스킨", "등장 확률", true);

    ScrollView scroll = new ScrollView(this);
    LinearLayout table = column();
    scroll.addView(table);
    content.addView(scroll, -1, dp(Math.min(380, getResources().getConfiguration().screenHeightDp / 2)));
    String section = null;
    for (String code : Costumes.ALL) {
      String rarity = Costumes.rarity(code);
      if (!rarity.equals(section)) {
        section = rarity;
        gap(table, 10);
        add(table, txt(rarity, 15, rarityColor(rarity), true));
      }
      double chance = odds.get(code);
      String percent = chance == 0 ? "0%" : String.format(Locale.KOREA, "%.4f%%", chance * 100);
      LinearLayout item = row();
      add(table, item);
      addDrawOddsRow(item, FieldStore.costumeName(code), percent, false);
      View divider = new View(this);
      divider.setBackgroundColor(lineColor);
      table.addView(divider, -1, dp(1));
    }
    showDrawDialog(content, shape(paper, 22, false), "닫기", null, null);
  }

  private void addDrawOddsRow(LinearLayout row, String name, String percent, boolean heading) {
    TextView skin = txt(name, 13, heading ? muted : ink, heading);
    skin.setMinHeight(dp(31));
    weighted(row, skin);
    gap(row, 6);
    TextView rate = txt(percent, 13, heading ? muted : ink, true);
    rate.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    row.addView(rate, dp(79), -2);
  }

  private void startSkinDraw(boolean bundle) {
    if (drawingOutfit || pendingDrawResults != null) return;
    drawingOutfit = true;
    drawStartedAt = SystemClock.uptimeMillis();
    capsuleDispensedAt = 0;
    render();
    store.draw(bundle, this::onOutfitDrawn);
  }

  private boolean viewingDraw() {
    return !isFinishing() && !isDestroyed() && "draw".equals(screen);
  }

  private void onOutfitDrawn(List<DrawResult.Drop> drops, String problem) {
    if (isFinishing() || isDestroyed()) return;
    updateHeaderFood();
    if (problem != null) {
      drawingOutfit = false;
      if (viewingDraw()) {
        render();
        toast(problem);
      }
      return;
    }
    pendingDrawResults = drops;
    if (!viewingDraw()) {
      drawingOutfit = false;
      return;
    }
    long delay = Math.max(0, drawStartedAt + CapsuleMachineView.MIX_MS - SystemClock.uptimeMillis());
    drawHandler.postDelayed(() -> {
      if (!viewingDraw()) {
        drawingOutfit = false;
        return;
      }
      capsuleDispensedAt = SystemClock.uptimeMillis();
      capsuleMachine.showDraw(drawStartedAt, capsuleDispensedAt);
      drawHandler.postDelayed(this::revealDrawResults, CapsuleMachineView.REVEAL_MS);
    }, delay);
  }

  private void revealDrawResults() {
    drawingOutfit = false;
    if (!viewingDraw()) {
      capsuleDispensedAt = 0;
      return;
    }
    if (pendingDrawResults == null) return;
    List<DrawResult.Drop> drops = pendingDrawResults;
    pendingDrawResults = null;
    render();
    if (drops.size() == 1) showSingleDrop(drops.get(0));
    else showBundleDrops(drops);
  }

  private void showSingleDrop(DrawResult.Drop drop) {
    LinearLayout panel = column();
    pad(panel, 18, 18);
    addCenteredText(panel, drop.stars == 0 ? "새 스킨 획득" : "성급 상승", 17, REWARD_GOLD);
    gap(panel, 8);
    addCenteredText(panel, FieldStore.costumeName(drop.costume), 28, WHITE);
    gap(panel, 10);
    addCenteredText(panel, drop.rarity + "  " + skinStars(drop.stars), 16, REWARD_GOLD);
    gap(panel, 9);
    SkinPreviewView art = new SkinPreviewView(this, drop.costume, false);
    art.setStars(drop.stars);
    art.setBackgroundResource(R.drawable.draw_reward_glow);
    panel.addView(art, -1, dp(210));
    boolean worn = drop.costume.equals(store.state().pet.equippedCostume);
    showDrawDialog(panel, getDrawable(R.drawable.draw_reward_panel),
        worn ? "확인" : "지금 착용", worn ? null : "나중에",
        worn ? null : () -> store.equip(drop.costume, error -> {
          if (isFinishing() || isDestroyed()) return;
          render();
          if (error != null) toast(error);
        }));
  }

  private void showBundleDrops(List<DrawResult.Drop> drops) {
    LinearLayout panel = column();
    pad(panel, 18, 18);
    addCenteredText(panel, "10+1회 뽑기 결과", 23, WHITE);
    gap(panel, 9);
    int acquired = 0;
    for (DrawResult.Drop drop : drops) if (drop.stars == 0) acquired++;
    addCenteredText(panel, "새 스킨 " + acquired + "종 · 성급 상승 " + (drops.size() - acquired) + "회",
        15, REWARD_GOLD);
    gap(panel, 14);
    for (int start = 0; start < drops.size(); start += 4) {
      LinearLayout grid = row();
      add(panel, grid);
      for (int slot = 0; slot < 4; slot++) {
        if (slot > 0) gap(grid, 6);
        int index = start + slot;
        if (index >= drops.size()) {
          weighted(grid, new Space(this));
          continue;
        }
        DrawResult.Drop drop = drops.get(index);
        LinearLayout tile = column();
        tile.setBackground(shape(DRAW_REWARD_TILE, 10, false));
        pad(tile, 3, 4);
        tile.setContentDescription(FieldStore.costumeName(drop.costume)
            + (drop.stars == 0 ? " 새 스킨" : " " + drop.stars + "성"));
        tile.addView(skinIcon(drop.costume, false), -1, dp(48));
        addCenteredText(tile, drop.stars == 0 ? "새 스킨" : skinStars(drop.stars), 10, REWARD_GOLD);
        weighted(grid, tile);
      }
      gap(panel, 8);
    }
    showDrawDialog(panel, getDrawable(R.drawable.draw_reward_panel), "확인", null, null);
  }

  private void addCenteredText(LinearLayout panel, String text, int size, int color) {
    TextView label = txt(text, size, color, true);
    label.setGravity(Gravity.CENTER);
    add(panel, label);
  }

  private void showDrawDialog(LinearLayout panel, Drawable background, String confirmLabel,
                              String dismissLabel, Runnable confirmAction) {
    gap(panel, 12);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(panel);
    AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll).create();
    dialog.getWindow().setBackgroundDrawable(background);
    LinearLayout actions = row();
    actions.setGravity(Gravity.END);
    add(panel, actions);
    if (dismissLabel != null) {
      TextView later = button(dismissLabel, false, dialog::dismiss);
      later.setTextColor(WHITE);
      ActionButtonStyle.apply(later, ActionButtonStyle.Tone.DARK, 14);
      actions.addView(later, -2, -2);
      gap(actions, 8);
    }
    actions.addView(button(confirmLabel, true, () -> {
      dialog.dismiss();
      if (confirmAction != null) confirmAction.run();
    }), -2, -2);
    drawDialog = dialog;
    dialog.setOnDismissListener(ignored -> {
      if (drawDialog == dialog) drawDialog = null;
      if (!drawingOutfit && capsuleDispensedAt != 0) {
        capsuleDispensedAt = 0;
        if (viewingDraw()) capsuleMachine.showDraw(0, 0);
      }
    });
    dialog.show();
  }

  private static final int QUEST_BLUSH = 0xfff9eaf0;
  private static final int COLLECTIONS_PER_REWARD = 5;

  void dailyPage() {
    page("일일 퀘스트");
    LinearLayout target = body;
    TextView loading = txt("일일 퀘스트를 불러오는 중…", 14, muted, false);
    add(target, loading);
    if (preview()) {
      loading.setText("로그인 후 일일 퀘스트를 확인할 수 있어요.");
      return;
    }

    LinearLayout toolbar = findViewById(R.id.toolbar);
    TextView refresh = button("새로고침", false, this::render);
    refresh.setTextSize(13);
    ActionButtonStyle.apply(refresh, ActionButtonStyle.Tone.OUTLINE, 12);
    refresh.setEnabled(false);
    toolbar.addView(refresh, -2, -2);
    store.db.getDailyQuests(store.id, result -> {
      if (!current(target)) return;
      refresh.setEnabled(true);
      if (!result.ok) {
        loading.setText(FieldStore.message(result.error));
        return;
      }
      DailyQuests q = result.data;
      target.removeView(loading);
      long total = (long) q.firstFood + q.normalFood + q.shadowFood + q.feedbackFood;
      addQuestSummary(target, total);

      LinearLayout first = questCard(target, "센서별 첫 수집", q.firstFood);
      int remainingFood = (q.sites.size() - q.completedSites.size()) * PetRewards.FIRST_SENSOR_DAY_FOOD;
      questProgress(first, questSiteCount(q) + " · 센서당 🍓 " + PetRewards.FIRST_SENSOR_DAY_FOOD
              + "개\n" + (remainingFood == 0 ? "오늘 첫 수집 완료" : "오늘 " + remainingFood + "개 더 획득 가능"),
          q.completedSites.size(), q.sites.size());
      questAction(first, "센서별 달성 보기", () -> showQuestSites(q));
      repeatQuest(target, "일반지역 수집", q.normal, PetRewards.NORMAL_FIVE_FOOD, q.normalFood);
      repeatQuest(target, "음영지역 수집", q.shadow, PetRewards.SHADOW_FIVE_FOOD, q.shadowFood);
      LinearLayout feedback = questCard(target, "현장 피드백", q.feedbackFood);
      gap(feedback, 8);
      add(feedback, txt("글당 🍓 " + PetRewards.FEEDBACK_FOOD + "개 · 사진 첨부 시 총 "
          + PetRewards.FEEDBACK_FOOD_WITH_PHOTO + "개", 13, muted, false));
      add(feedback, txt("오늘 수집한 센서·시간대마다 한 글씩 제출할 수 있어요.", 13, muted, false));
      questAction(feedback, "피드백 작성", this::openForm);
    });
  }

  private void addQuestSummary(LinearLayout target, long total) {
    LinearLayout summary = row();
    summary.setBackground(shape(getColor(R.color.cbnu_quest_summary), 20, true));
    pad(summary, 17, 16);
    add(target, summary);

    LinearLayout labels = column();
    weighted(summary, labels);
    add(labels, txt("오늘 획득한 먹이", 15, primary, true));
    gap(labels, 5);
    TextView amount = txt("", 39, ink, true);
    SpannableString count = new SpannableString(total + "개");
    count.setSpan(new RelativeSizeSpan(.52f), count.length() - 1, count.length(),
        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    amount.setText(count);
    add(labels, amount);
    gap(labels, 7);
    add(labels, txt("매일 00:00 초기화 · 한국시간", 12, muted, false));

    gap(summary, 12);
    TextView berry = txt("🍓", 30, ink, false);
    berry.setGravity(Gravity.CENTER);
    berry.setBackground(shape(WHITE, 31, true));
    berry.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    summary.addView(berry, dp(62), dp(62));
    gap(target, 3);
  }

  private LinearLayout questCard(LinearLayout target, String title, int earned) {
    gap(target, 9);
    LinearLayout item = card(target);
    LinearLayout line = row();
    add(item, line);
    weighted(line, txt(title, 16, ink, true));
    gap(line, 8);
    TextView badge = txt("오늘 획득 " + earned + "개", 12, primary, true);
    badge.setContentDescription("오늘 획득한 먹이 " + earned + "개");
    badge.setBackground(shape(QUEST_BLUSH, 16, false));
    pad(badge, 8, 4);
    line.addView(badge, -2, -2);
    return item;
  }

  private void questProgress(LinearLayout item, String label, int progress, int goal) {
    gap(item, 8);
    add(item, txt(label, 13, muted, false));
    gap(item, 5);
    bar(item, progress, goal).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  private void questAction(LinearLayout item, String title, Runnable action) {
    gap(item, 9);
    TextView link = button(title, false, action);
    link.setTextSize(13);
    link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    ActionButtonStyle.apply(link, ActionButtonStyle.Tone.OUTLINE, 11);
    link.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.quest_chevron, 0);
    add(item, link);
  }

  private void repeatQuest(LinearLayout target, String title, int count, int reward, int earned) {
    LinearLayout item = questCard(target, title, earned);
    int progress = count % COLLECTIONS_PER_REWARD;
    int remaining = COLLECTIONS_PER_REWARD - progress;
    questProgress(item, COLLECTIONS_PER_REWARD + "회마다 🍓 " + reward + "개 · 오늘 " + count
            + "회\n" + remaining + "회 더 수집하면 " + reward + "개",
        progress, COLLECTIONS_PER_REWARD);
  }

  private String questSiteCount(DailyQuests quests) {
    return quests.completedSites.size() + " / " + quests.sites.size() + "곳 완료";
  }

  private void showQuestSites(DailyQuests quests) {
    BottomSheetDialog dialog = new BottomSheetDialog(this, R.style.ThemeOverlay_CET_ResultsSheet);
    LinearLayout panel = column();
    panel.setPadding(dp(17), dp(16), dp(17), dp(12));
    LinearLayout heading = row();
    add(panel, heading);
    weighted(heading, txt("센서별 달성", 20, ink, true));
    heading.addView(button("닫기", false, dialog::dismiss), -2, -2);
    gap(panel, 6);
    add(panel, txt(questSiteCount(quests), 13, muted, false));
    gap(panel, 10);

    NestedScrollView scroll = new NestedScrollView(this);
    scroll.setBackground(shape(WHITE, 15, true));
    scroll.setClipToOutline(true);
    LinearLayout list = column();
    pad(list, 12, 0);
    if (quests.sites.isEmpty()) {
      TextView empty = txt("등록된 센서가 없어요.", 14, muted, false);
      empty.setMinHeight(dp(48));
      add(list, empty);
    }
    for (int sensor : quests.sites) {
      if (list.getChildCount() > 0) {
        View divider = new View(this);
        divider.setBackgroundColor(lineColor);
        list.addView(divider, -1, dp(1));
      }
      LinearLayout line = row();
      line.setMinimumHeight(dp(47));
      weighted(line, txt("센서 " + sensor, 14, ink, true));
      boolean done = quests.completedSites.contains(sensor);
      TextView status = txt(done ? "✓ 완료" : "미완료", 12, done ? primary : muted, true);
      if (done) {
        status.setBackground(shape(QUEST_BLUSH, 16, false));
        status.setContentDescription("완료");
      }
      pad(status, 8, 4);
      line.addView(status, -2, -2);
      add(list, line);
    }
    scroll.addView(list);
    add(panel, scroll);
    dialog.setContentView(panel);
    BottomSheetBehavior<?> behavior = dialog.getBehavior();
    int preferredHeight = Math.round(getWindow().getDecorView().getHeight() * .85f);
    behavior.setMaxHeight(Math.min(preferredHeight, SystemBars.heightBelowCamera(getWindow())));
    behavior.setSkipCollapsed(true);
    behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
    dialog.show();
  }

  void ranking() {
    page("랭킹");
    if (preview()) { copy(body, "일반 모드에서 팀 랭킹을 확인할 수 있어요."); return; }
    Ranking r = store.ranking();
    if (r == null) {
      copy(body, "랭킹을 불러오는 중이에요…");
      store.loadRanking(
          error -> {
            if (isFinishing() || !"rank".equals(screen)) return;
            if (error == null) render();
            else {
              body.removeAllViews();
              copy(body, error);
              add(body, button("다시 시도", true, this::render));
            }
          });
      return;
    }
    LinearLayout me = card(body);
    eyebrow(me, "내 순위");
    gap(me, 6);
    addRankRow(me, r.me);
    heading(body, "상위 50명");
    LinearLayout list = card(body);
    for (RankRow entry : r.top) {
      addRankRow(list, entry);
      gap(list, 8);
    }
  }

  private void addRankRow(LinearLayout parent, RankRow entry) {
    LinearLayout line = row();
    add(parent, line);
    TextView rank = txt(entry.rank + "위", 15, primary, true);
    line.addView(rank, dp(44), -2);
    LinearLayout player = column();
    weighted(line, player);
    LinearLayout.LayoutParams plateSize = new LinearLayout.LayoutParams(-1, -2);
    if (entry.rank >= 4 && entry.rank <= 10) plateSize.setMarginEnd(dp(24));
    player.addView(rankNameplate(entry), plateSize);
    gap(player, 2);
    add(player, txt(stage(entry.stage) + " · Lv." + entry.level + " · " + entry.progress + "/" + (entry.level + 1),
        12, muted, false));
  }

  private TextView rankNameplate(RankRow entry) {
    PetRanking.Badge badge = PetRanking.badgeForRank(entry.rank);
    if (badge == null) return txt(entry.nickname, 16, ink, true);

    TextView name = txt(entry.nickname, 16, WHITE, true);
    name.setGravity(Gravity.CENTER);
    name.setSingleLine(true);
    name.setEllipsize(TextUtils.TruncateAt.END);
    name.setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP);
    switch (badge) {
      case GOLD:
        name.setBackgroundResource(R.drawable.rank_plate_gold);
        name.setHeight(dp(62));
        name.setPadding(dp(30), dp(24), dp(30), dp(8));
        break;
      case SILVER:
        name.setBackgroundResource(R.drawable.rank_plate_silver);
        name.setHeight(dp(46));
        name.setPadding(dp(27), dp(10), dp(27), dp(10));
        break;
      case BRONZE:
        name.setBackgroundResource(R.drawable.rank_plate_bronze);
        name.setHeight(dp(41));
        name.setPadding(dp(24), dp(8), dp(24), dp(8));
        break;
      case TOP10:
        name.setBackgroundResource(R.drawable.rank_plate_charcoal);
        name.setHeight(dp(29));
        name.setPadding(dp(20), dp(5), dp(20), dp(5));
        break;
    }
    return name;
  }

  RadioGroup choices(LinearLayout c, String title, int[] ids, String... labels) {
    heading(c, title);
    RadioGroup g = new RadioGroup(this);
    g.setOrientation(LinearLayout.HORIZONTAL);
    for (String label : labels) {
      RadioButton b = new RadioButton(this);
      b.setId(ids[g.getChildCount()]);
      b.setText(label);
      b.setMinHeight(dp(48));
      b.setTextSize(14);
      g.addView(b, new RadioGroup.LayoutParams(0, -2, 1));
    }
    add(c, g);
    return g;
  }

  void board() {
    page("환경 개선 게시판");
    if (!preview()) {
      LinearLayout toolbar = findViewById(R.id.toolbar);
      TextView results = button("환경 개선 결과", false, () -> startActivity(
          com.opensrc.cet.results.SiteResultsActivity.createIntent(this, boardSensor == 0 ? null : boardSensor)));
      results.setTextSize(12);
      pad(results, 7, 4);
      ActionButtonStyle.apply(results, ActionButtonStyle.Tone.OUTLINE, 12);
      toolbar.addView(results, -2, -2);
    }

    LinearLayout filters = findViewById(R.id.page_controls);
    filters.setVisibility(View.VISIBLE);
    pad(filters, 12, 6);
    addBoardFilter(filters, "센서 선택", boardSensorLabel(boardSensor), boardSensor != 0, () -> {
      List<Integer> sensors = new ArrayList<>();
      sensors.add(0);
      for (int sensor : sensorNumbers()) sensors.add(sensor);
      showSensorChoices("센서 선택", sensors, boardSensor, this::boardSensorLabel, next -> {
        boardSensor = next;
        render();
      });
    });
    addBoardFilter(filters, "수집 시간대", boardHourLabel(boardHour), boardHour != NO_SLOT, () -> {
      List<Integer> hours = new ArrayList<>();
      hours.add(NO_SLOT);
      for (int hour : ReviewField.HOURS) hours.add(hour);
      showSensorChoices("수집 시간대", hours, boardHour, this::boardHourLabel, next -> {
        boardHour = next;
        render();
      });
    });
    addBoardFilter(filters, "불편 유형", boardIssueLabel(boardIssue), boardIssue != null, () -> {
      List<Issue> issues = new ArrayList<>();
      issues.add(null);
      Collections.addAll(issues, Issue.values());
      showSensorChoices("불편 유형", issues, boardIssue, this::boardIssueLabel, next -> {
        boardIssue = next;
        render();
      });
    });
    addBoardFilter(filters, "정렬", boardAscending ? "오래된순" : "최신순", false, () ->
        showSensorChoices("수집 기록 정렬", Arrays.asList(false, true), boardAscending,
            ascending -> ascending ? "오래된순 (오름차순)" : "최신순 (내림차순)", next -> {
              boardAscending = next;
              render();
            }));

    ScrollView scroll = (ScrollView) body.getParent();
    showPageFooter(button("피드백 작성", true, this::openForm));

    Integer sensor = boardSensor == 0 ? null : boardSensor;
    Integer hour = boardHour == NO_SLOT ? null : boardHour;
    if (preview()) {
      FeedbackFeed feed = store.review.feed(sensor, hour, boardIssue, boardAscending);
      appendBoardPosts(body, new HashMap<>(), feed);
      if (feed.posts.isEmpty()) copy(body, "조건에 맞는 게시글이 없어요.");
      return;
    }

    BoardFeedView feed = new BoardFeedView(body, scroll, sensor, hour, boardIssue, boardAscending);
    scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> feed.loadNearEnd());
    feed.load();
  }

  private String boardSensorLabel(int sensor) {
    return sensor == 0 ? "전체" : "센서 " + sensor;
  }

  private String boardHourLabel(int hour) {
    return hour == NO_SLOT ? "전체" : ResultText.slot(hour);
  }

  private String boardIssueLabel(Issue issue) {
    return issue == null ? "전체" : ResultText.issue(issue);
  }

  private void addBoardFilter(LinearLayout filters, String label, String value, boolean selected,
                              Runnable select) {
    if (filters.getChildCount() > 0) gap(filters, 5);
    android.text.SpannableString text = new android.text.SpannableString(label + "\n" + value + "  ⌄");
    text.setSpan(new android.text.style.ForegroundColorSpan(muted), 0, label.length(), 0);
    text.setSpan(new android.text.style.RelativeSizeSpan(.85f), 0, label.length(), 0);
    TextView filter = button("", false, select);
    filter.setText(text);
    filter.setTextSize(13);
    filter.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    filter.setMinHeight(dp(54));
    pad(filter, 6, 5);
    if (selected) ActionButtonStyle.apply(filter, ActionButtonStyle.Tone.ROSE, 14);
    filter.setContentDescription(label + " · " + value);
    weighted(filters, filter);
  }

  private final class BoardFeedView {
    private final LinearLayout target;
    private final ScrollView scroll;
    private final Integer sensor, hour;
    private final Issue issue;
    private final boolean ascending;
    private final Map<LocalDate, TextView> dayBadges = new HashMap<>();
    private FeedbackFeed.Entry cursor;
    private boolean hasMore = true, loading, failed;

    BoardFeedView(LinearLayout target, ScrollView scroll, Integer sensor, Integer hour, Issue issue,
                  boolean ascending) {
      this.target = target;
      this.scroll = scroll;
      this.sensor = sensor;
      this.hour = hour;
      this.issue = issue;
      this.ascending = ascending;
    }

    void loadNearEnd() {
      if (target.getHeight() - scroll.getScrollY() - scroll.getHeight() <= dp(160)) load();
    }

    void load() {
      if (!current(target) || !hasMore || loading || failed) return;
      loading = true;
      TextView status = txt("게시글을 불러오는 중…", 14, muted, false);
      add(target, status);
      store.db.getFeedbackFeed(sensor, hour, issue, ascending, cursor, result -> {
        if (!current(target)) return;
        loading = false;
        target.removeView(status);
        if (!result.ok) {
          failed = true;
          add(target, status);
          status.setText(FieldStore.message(result.error));
          TextView retry = button("다시 시도", false, () -> {});
          retry.setOnClickListener(view -> {
            target.removeView(status);
            target.removeView(retry);
            failed = false;
            load();
          });
          add(target, retry);
          return;
        }
        List<FeedbackFeed.Entry> posts = result.data.posts;
        hasMore = result.data.hasMore && !posts.isEmpty();
        if (posts.isEmpty() && cursor == null) copy(target, "조건에 맞는 게시글이 없어요.");
        if (!posts.isEmpty()) {
          appendBoardPosts(target, dayBadges, result.data);
          cursor = posts.get(posts.size() - 1);
        }
        if (hasMore) scroll.post(this::loadNearEnd);
      });
    }
  }

  private void appendBoardPosts(LinearLayout target, Map<LocalDate, TextView> dayBadges,
                                FeedbackFeed feed) {
    for (FeedbackFeed.Entry entry : feed.posts) {
      LocalDate day = entry.collectionDate;
      TextView badge = dayBadges.get(day);
      if (badge == null) {
        gap(target, 14);
        LinearLayout dateRow = row();
        TextView dateLabel = txt(day + " 수집", 18, ink, true);
        androidx.core.view.ViewCompat.setAccessibilityHeading(dateLabel, true);
        weighted(dateRow, dateLabel);
        gap(dateRow, 8);
        badge = smallTag(dateRow, "");
        badge.setBackground(shape(getColor(R.color.cbnu_chrome), 16, true));
        dayBadges.put(day, badge);
        add(target, dateRow);
        gap(target, 7);
      } else {
        gap(target, 8);
      }
      badge.setText("의견 " + feed.dayCounts.get(day) + "건");
      BoardPost post = entry.post;
      LinearLayout item = card(target);
      item.setFocusable(true);
      item.setOnClickListener(view -> postDetail(entry.siteName, entry.collectionDate, entry.slotStartHour, post));
      eyebrow(item, boardSensorLabel(entry.sensorNo) + " · " + ResultText.slot(entry.slotStartHour) + " 수집");
      gap(item, 4);
      copy(item, "제출 " + BOARD_SUBMITTED_AT.format(post.submittedAt)
          + " · " + evidenceLabel(post.evidenceCount, post.photoUrl != null));
      List<String> issues = new ArrayList<>();
      for (Issue issue : post.issues) issues.add(ResultText.issue(issue));
      copy(item, TEMP[post.feltTemp.ordinal()] + " · " + HUMID[post.feltHumidity.ordinal()]
          + (issues.isEmpty() ? "" : " · " + String.join(", ", issues)));
      if (post.memo != null && !post.memo.isEmpty()) {
        TextView memo = txt(post.memo, 15, ink, false);
        memo.setMaxLines(2);
        memo.setEllipsize(TextUtils.TruncateAt.END);
        add(item, memo);
      }
    }
  }

  private static final java.time.format.DateTimeFormatter BOARD_SUBMITTED_AT =
      java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm").withZone(ReviewField.KST);

  /** 게시글 상세: 전체 메모, 체감 온도·습도, 불편 유형, 근거 수, 사진(누르면 크게) */
  void postDetail(String siteName, java.time.LocalDate collectionDate, int slotStartHour, BoardPost post) {
    LinearLayout box = column();
    LinearLayout location = row();
    add(box, location);
    smallTag(location, siteName);
    gap(box, 8);
    add(box, txt(collectionDate + " · " + ResultText.slot(slotStartHour) + " 수집", 17, ink, true));
    gap(box, 5);
    copy(box, "제출 " + BOARD_SUBMITTED_AT.format(post.submittedAt)
        + " · " + evidenceLabel(post.evidenceCount, post.photoUrl != null));

    heading(box, "작성 내용");
    TextView memo = txt(post.memo == null || post.memo.trim().isEmpty() ? "작성된 내용이 없어요." : post.memo,
        16, ink, false);
    memo.setLineSpacing(dp(4), 1);
    add(card(box), memo);

    heading(box, "체감 환경");
    LinearLayout conditions = row();
    conditions.setGravity(Gravity.TOP);
    add(box, conditions);
    addPostCondition(conditions, "체감 온도", TEMP[post.feltTemp.ordinal()]);
    gap(conditions, 8);
    addPostCondition(conditions, "체감 습도", HUMID[post.feltHumidity.ordinal()]);

    gap(box, 8);
    LinearLayout issueCard = card(box);
    add(issueCard, txt("불편 유형", 12, muted, true));
    gap(issueCard, 5);
    List<String> issues = new ArrayList<>();
    for (Issue issue : post.issues) issues.add(ResultText.issue(issue));
    add(issueCard, txt(issues.isEmpty() ? "기록 없음" : String.join(" · ", issues), 15, ink, true));

    AlertDialog dialog = sensorDialog("의견 자세히 보기", box);
    if (post.photoUrl != null) {
      heading(box, "현장 사진");
      TextView status = txt("사진을 불러오는 중…", 14, muted, false);
      add(box, status);
      ImageView image = new ImageView(this);
      image.setAdjustViewBounds(true);
      image.setMaxHeight(dp(260));
      image.setContentDescription("현장 사진 · 누르면 크게 보기");
      image.setBackground(shape(WHITE, 14, false));
      image.setClipToOutline(true);
      image.setVisibility(View.GONE);
      image.setOnClickListener(v -> showPhoto(post.photoUrl));
      box.addView(image, -1, -2);
      TextView enlarge = button("사진 크게 보기", false, () -> showPhoto(post.photoUrl));
      enlarge.setVisibility(View.GONE);
      LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(-2, -2);
      action.gravity = Gravity.END;
      action.topMargin = dp(6);
      box.addView(enlarge, action);
      PHOTO_IO.execute(() -> {
        android.graphics.Bitmap bitmap = null;
        try { bitmap = FeedbackPhotos.decode(FeedbackPhotos.download(post.photoUrl), 900); }
        catch (java.io.IOException ignored) {}
        android.graphics.Bitmap loaded = bitmap;
        runOnUiThread(() -> {
          if (!dialog.isShowing()) return;
          if (loaded == null) { status.setText("사진을 불러오지 못했어요."); return; }
          status.setVisibility(View.GONE);
          image.setImageBitmap(loaded);
          image.setVisibility(View.VISIBLE);
          enlarge.setVisibility(View.VISIBLE);
        });
      });
    }
    ActionButtonStyle.show(dialog);
  }

  private void addPostCondition(LinearLayout conditions, String label, String value) {
    LinearLayout tile = column();
    pad(tile, 13, 10);
    tile.setBackground(shape(WHITE, 14, true));
    add(tile, txt(label, 12, muted, true));
    gap(tile, 6);
    add(tile, txt(value, 18, ink, true));
    weighted(conditions, tile);
  }

  /** 게시판 글 머리: "근거 1건 · 사진 1장". 사진은 근거·응답 수에 더하지 않는다 */
  static String evidenceLabel(int evidence, boolean photo) {
    return "근거 " + evidence + "건" + (photo ? " · 사진 1장" : "");
  }

  /** 다른 학생이 올린 현장 사진을 내려받아 보여 준다 */
  void showPhoto(String url) {
    ImageView image = new ImageView(this);
    image.setAdjustViewBounds(true);
    image.setContentDescription("현장 사진");
    TextView status = txt("사진을 불러오는 중…", 14, muted, false);
    LinearLayout box = column();
    pad(box, dp(16), dp(12));
    add(box, status);
    box.addView(image, -1, -2);
    AlertDialog dialog = ActionButtonStyle.show(new AlertDialog.Builder(this).setTitle("현장 사진").setView(box)
        .setPositiveButton("닫기", null).create());
    PHOTO_IO.execute(() -> {
      android.graphics.Bitmap bitmap = null;
      String problem = null;
      try {
        bitmap = FeedbackPhotos.decode(FeedbackPhotos.download(url), 1600);
        if (bitmap == null) problem = "사진을 읽지 못했어요.";
      } catch (java.io.IOException e) {
        problem = "사진을 불러오지 못했어요. 연결을 확인해 주세요.";
      }
      android.graphics.Bitmap shown = bitmap;
      String error = problem;
      runOnUiThread(() -> {
        if (!dialog.isShowing()) return;
        if (shown == null) { status.setText(error); return; }
        box.removeView(status);
        image.setImageBitmap(shown);
      });
    });
  }

  static final java.util.concurrent.ExecutorService PHOTO_IO =
      java.util.concurrent.Executors.newSingleThreadExecutor();

  private static final String[] TEMP = {"추워요", "적당해요", "더워요"};
  private static final String[] HUMID = {"건조해요", "적당해요", "습해요"};

  private int[] sensorNumbers() {
    return preview() ? ReviewField.SENSORS : java.util.stream.IntStream.rangeClosed(1, 34).toArray();
  }

  private boolean current(LinearLayout target) {
    return !isFinishing() && !isDestroyed() && body == target;
  }

  private void retry(LinearLayout target, TextView status, String message) {
    status.setText(message);
    add(target, button("다시 시도", false, this::render));
  }

  private void pick(String title, int[] values, boolean hours, java.util.function.IntConsumer select) {
    String[] labels = new String[values.length];
    for (int i = 0; i < values.length; i++) {
      labels[i] = hours ? ReviewField.slot(values[i]) : "센서 " + values[i];
    }
    new AlertDialog.Builder(this).setTitle(title)
        .setItems(labels, (dialog, index) -> select.accept(values[index])).show();
  }

  // ----- 현장 피드백 작성 (계약서 r4 §09) -----

  /** 시간대 미선택. 0 은 00–03시 시간대라서 따로 둔다 */
  static final int NO_SLOT = -1;

  /** 작성 중인 입력. 사진 촬영·선택으로 화면을 다시 그려도 그대로 남는다 */
  static final class Draft {
    int temp = -1, humidity = -1;
    final boolean[] issues = new boolean[6];
    String memo = "";
    /** 게시 전 사진 (앱 캐시의 JPEG) */
    java.io.File photo;
    /** 현재 사진을 올린 저장 키. 사진을 바꾸면 null 로 돌아가 다시 올린다 */
    String uploadedKey;
    /** 이 글의 피드백 UUID: 같은 센서·수집일·시간대에서 제출이 확정될 때까지 재시도에 그대로 쓴다 */
    UUID feedbackId;
    String scope;
  }

  Draft draft = new Draft();
  /** 사진을 고른 뒤 작성 화면의 사진·보상 영역만 다시 그린다 */
  Runnable photoChanged;

  static final int REQUEST_CAMERA = 71, REQUEST_GALLERY = 72;

  void openForm() { openFormAt(0, NO_SLOT); }

  /** 의뢰 알림 등에서 센서·시간대를 정해 작성 화면을 연다 */
  void openFormAt(int sensor, int hour) {
    formSensor = sensor;
    formHour = hour;
    resetDraft();
    go("feedback");
  }

  void resetDraft() {
    draft = new Draft();
    photoChanged = null;
    FeedbackPhotos.clear(this);
    cleanupPhotos();
  }

  /** 게시되지 않은 채 남은 업로드 사진을 지운다. 게시된 사진은 서버가 삭제를 막는다 */
  void cleanupPhotos() {
    if (preview() || store.id == null) return;
    Set<String> pending = new HashSet<>(store.device.getStringSet("pendingPhotos", Collections.emptySet()));
    for (String key : pending) {
      if (key.equals(draft.uploadedKey)) continue;
      store.db.deleteFeedbackPhoto(key, r -> {
        if (r.ok || !r.error.retryable) forgetPhoto(key);
      });
    }
  }

  private void rememberPhoto(String key) {
    Set<String> pending = new HashSet<>(store.device.getStringSet("pendingPhotos", Collections.emptySet()));
    pending.add(key);
    store.device.edit().putStringSet("pendingPhotos", pending).apply();
  }

  private void forgetPhoto(String key) {
    Set<String> pending = new HashSet<>(store.device.getStringSet("pendingPhotos", Collections.emptySet()));
    if (pending.remove(key)) store.device.edit().putStringSet("pendingPhotos", pending).apply();
  }

  /** 센서·수집일·시간대가 바뀌면 새 글이다. 이전 글에 올린 사진은 임시 사진으로 정리한다 */
  private void useScope(String scope) {
    if (scope.equals(draft.scope) && draft.feedbackId != null) return;
    draft.scope = scope;
    draft.feedbackId = UUID.randomUUID();
    draft.uploadedKey = null;
    cleanupPhotos();
  }

  void feedback() {
    page("현장 피드백 작성");
    if (preview()) eyebrow(body, "테스트 수집일  " + ReviewField.DAY);
    heading(body, "어디에서 수집했나요?");
    LinearLayout c = card(body);
    add(c, button(formSensor == 0 ? "센서 선택" : "센서 " + formSensor + " ▾", false, () ->
        pick("센서 선택", sensorNumbers(), false, n -> {
          formSensor = n; formHour = NO_SLOT; render();
        })));
    if (formSensor == 0) return;
    if (!preview()) {
      LinearLayout target = body;
      TextView status = txt("수집 기록을 확인하고 있어요…", 15, muted, false);
      add(c, status);
      store.db.getFeedbackSlots(store.id, formSensor, r -> {
        if (!current(target)) return;
        if (!r.ok) { retry(c, status, FieldStore.message(r.error)); return; }
        FeedbackSlots slots = r.data;
        if (slots.slots.isEmpty()) {
          c.removeView(status);
          copy(c, "오늘 이 지점에서 인정된 수집 기록이 없어요. 1건부터 작성할 수 있어요.");
          add(c, button("다시 확인", false, FieldPages.this::render));
          return;
        }
        if (slots.slots.stream().noneMatch(slot -> slot.slotStartHour == formHour)) formHour = NO_SLOT;
        int[] available = slots.slots.stream().mapToInt(slot -> slot.slotStartHour).toArray();
        FeedbackSlot chosen = null;
        for (FeedbackSlot slot : slots.slots) if (slot.slotStartHour == formHour) chosen = slot;
        FeedbackSlot picked = chosen;
        {
          c.removeView(status);
          add(c, button(formHour == NO_SLOT ? "수집 시간대 선택" : ResultText.slot(formHour) + " ▾", false,
              () -> pick("수집 시간대", available, true, h -> { formHour = h; render(); })));
          if (picked == null) return;
          if (picked.alreadySubmitted) { copy(c, "이미 의견을 제출했어요 · 제출 근거 " + picked.evidenceCount + "건"); return; }
          if (!picked.canSubmit) {
            copy(c, "근거 " + picked.evidenceCount + "건 · 이 시간대에 인정된 수집 기록이 1건 이상 있어야 작성할 수 있어요.");
            add(c, button("다시 확인", false, FieldPages.this::render));
            return;
          }
          useScope(formSensor + "/" + slots.collectionDate + "/" + formHour);
          TextView reward = txt("", 15, ink, true);
          reward.setId(R.id.feedback_reward);
          add(c, reward);
          editor(slots.collectionDate, reward, withPhoto -> rewardText(picked.evidenceCount,
              picked.previewFood(withPhoto)));
        }
      });
      return;
    }
    int[] hours = java.util.Arrays.stream(ReviewField.HOURS)
        .filter(h -> store.review.evidence(formSensor, h) > 0).toArray();
    add(c, button(formHour == NO_SLOT ? "수집 시간대 선택" : ReviewField.slot(formHour) + " ▾", false, () ->
        pick("내 수집 기록이 있는 시간대", hours, true, h -> { formHour = h; render(); })));
    if (formHour == NO_SLOT) return;
    int n = store.review.evidence(formSensor, formHour);
    if (store.review.submitted(formSensor, formHour)) {
      copy(c, "이미 작성했어요 · 제출 근거 " + n + "건");
      return;
    }
    if (n < PetRewards.MIN_FEEDBACK_EVIDENCE) {
      copy(c, "이 시간대에 인정된 수집 기록이 없어요.");
      return;
    }
    useScope("review/" + formSensor + "/" + formHour);
    TextView reward = txt("", 15, ink, true);
    reward.setId(R.id.feedback_reward);
    add(c, reward);
    editor(null, reward, withPhoto -> rewardText(n, store.review.food(formSensor, formHour, withPhoto)));
  }

  /** 계약 r6.2: "현재 근거 1건 · 지금 제출하면 먹이 20개" (사진을 고르면 30개) */
  static String rewardText(int evidence, int food) {
    return "현재 근거 " + evidence + "건 · 지금 제출하면 먹이 " + food + "개";
  }

  private void editor(java.time.LocalDate date, TextView reward,
      java.util.function.Function<Boolean, String> rewardFor) {
    LinearLayout target = body;
    Draft d = draft;
    RadioGroup temp =
        choices(
            body,
            "체감 온도",
            new int[] {R.id.temp_cold, R.id.temp_ok, R.id.temp_hot},
            "추워요",
            "적당해요",
            "더워요");
    RadioGroup humidity =
        choices(
            body,
            "체감 습도",
            new int[] {R.id.humidity_dry, R.id.humidity_ok, R.id.humidity_high},
            "건조해요",
            "적당해요",
            "습해요");
    if (d.temp >= 0) ((RadioButton) temp.getChildAt(d.temp)).setChecked(true);
    if (d.humidity >= 0) ((RadioButton) humidity.getChildAt(d.humidity)).setChecked(true);
    temp.setOnCheckedChangeListener((g, id) -> d.temp = g.indexOfChild(g.findViewById(id)));
    humidity.setOnCheckedChangeListener((g, id) -> d.humidity = g.indexOfChild(g.findViewById(id)));
    heading(body, "불편한 점");
    copy(body, "여러 개 선택할 수 있어요.");
    String[] labels = {"개선 필요 없음", "그늘 없음", "바람 강함", "냄새", "앉을 곳 없음", "기타"};
    int[] issueIds =
        new int[] {
          R.id.issue_none,
          R.id.issue_shade,
          R.id.issue_wind,
          R.id.issue_odor,
          R.id.issue_seat,
          R.id.issue_other
        };
    List<CheckBox> checks = new ArrayList<>();
    LinearLayout issues = card(body);
    for (int j = 0; j < labels.length; j += 2) {
      LinearLayout pair = row();
      add(issues, pair);
      for (int k = j; k < j + 2; k++) {
        CheckBox b = new CheckBox(this);
        b.setId(issueIds[k]);
        b.setText(labels[k]);
        b.setMinHeight(dp(46));
        b.setChecked(d.issues[k]);
        weighted(pair, b);
        checks.add(b);
      }
    }
    for (int i = 0; i < checks.size(); i++) {
      final int idx = i;
      checks
          .get(i)
          .setOnCheckedChangeListener(
              (v, checked) -> {
                d.issues[idx] = checked;
                if (!checked) return;
                if (idx == 0) {
                  for (int j = 1; j < checks.size(); j++) checks.get(j).setChecked(false);
                } else checks.get(0).setChecked(false);
              });
    }
    heading(body, "메모 (선택)");
    EditText memo = new EditText(this);
    memo.setId(R.id.memo_field);
    memo.setHint("100자 이내");
    memo.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    memo.setText(d.memo);
    memo.addTextChangedListener(new android.text.TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void afterTextChanged(android.text.Editable s) { d.memo = s.toString(); }
    });
    add(body, memo);

    heading(body, "현장 사진 (선택)");
    copy(body, "사진 한 장을 붙이면 먹이 " + PetRewards.FEEDBACK_FOOD_WITH_PHOTO + "개(사진 없이 " + PetRewards.FEEDBACK_FOOD
        + "개). 근거·응답 수에는 더해지지 않아요.");
    LinearLayout photoBox = card(body);
    Runnable[] drawPhoto = new Runnable[1];
    drawPhoto[0] = () -> {
      photoBox.removeAllViews();
      reward.setText(rewardFor.apply(d.photo != null));
      if (d.photo == null) {
        LinearLayout actions = row();
        add(photoBox, actions);
        weighted(actions, button("촬영", false, this::takePhoto));
        gap(actions, 8);
        weighted(actions, button("앨범에서 선택", false, this::choosePhoto));
        return;
      }
      ImageView preview = new ImageView(this);
      preview.setId(R.id.feedback_photo_preview);
      preview.setAdjustViewBounds(true);
      preview.setMaxHeight(dp(220));
      preview.setContentDescription("첨부한 현장 사진");
      try {
        preview.setImageBitmap(FeedbackPhotos.decode(FeedbackPhotos.read(d.photo), 800));
      } catch (java.io.IOException e) {
        d.photo = null;
        drawPhoto[0].run();
        return;
      }
      photoBox.addView(preview, -1, -2);
      gap(photoBox, 6);
      LinearLayout actions = row();
      add(photoBox, actions);
      weighted(actions, button("사진 바꾸기", false, () ->
          new AlertDialog.Builder(this).setTitle("사진 바꾸기")
              .setItems(new String[] {"촬영", "앨범에서 선택"}, (dialog, i) -> {
                if (i == 0) takePhoto(); else choosePhoto();
              }).show()));
      gap(actions, 8);
      weighted(actions, button("사진 빼기", false, () -> removePhoto(drawPhoto[0])));
    };
    drawPhoto[0].run();
    photoChanged = () -> { if (current(target)) drawPhoto[0].run(); };

    TextView msg = txt("", 14, errorColor, true);
    msg.setId(R.id.feedback_message);
    msg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    add(body, msg);
    LinearLayout recovery = row();
    add(body, recovery);
    gap(body, 8);
    Runnable[] submit = new Runnable[1];
    submit[0] = () -> {
      recovery.removeAllViews();
      int a = d.temp, b = d.humidity;
      List<Issue> selected = new ArrayList<>();
      for (int i = 0; i < checks.size(); i++)
        if (checks.get(i).isChecked()) selected.add(Issue.values()[i]);
      String note = memo.getText().toString();
      if (a < 0 || b < 0 || selected.isEmpty()) {
        msg.setText("체감 온도와 습도, 불편한 점을 선택해 주세요.");
        return;
      }
      if (note.codePointCount(0, note.length()) > 100) {
        msg.setText("메모를 100자 이내로 줄여 주세요.");
        return;
      }
      if (!preview()) {
        if (Boolean.TRUE.equals(msg.getTag())) return;
        msg.setTag(true);
        java.util.function.Consumer<String> send = key -> {
          msg.setText("제출 중…");
          FeedbackInput input = new FeedbackInput(d.feedbackId, store.id, formSensor, date, formHour,
              FeltTemp.values()[a], FeltHumidity.values()[b], selected, note, key);
          store.db.submitFeedback(input, r -> {
            if (r.ok && input.userId.equals(store.id)) {
              if (!r.data.replayed) showFoodEarned(r.data.awardedFood);
              store.refreshUser(error -> updateHeaderFood());
            }
            if (!current(target)) return;
            msg.setTag(false);
            if (!r.ok) {
              msg.setText(FieldStore.message(r.error) + (r.error.retryable ? " 입력한 내용은 그대로 남아 있어요." : ""));
              return;
            }
            FeedbackResult result = r.data;
            if (key != null) forgetPhoto(key);
            resetDraft();
            boardSensor = result.sensorNo;
            boardHour = result.slotStartHour;
            boardIssue = null;
            openBoard();
            ActionButtonStyle.show(new AlertDialog.Builder(this)
                .setTitle(result.replayed ? "이미 등록된 의견이에요" : "의견을 등록했어요")
                .setMessage((key != null ? "사진 1장 첨부\n" : "") + "최근 14일 의견 "
                    + result.responseBefore + "건 → " + result.responseAfter + "건")
                .setPositiveButton("확인", null).create());
          });
        };
        if (d.photo == null) { send.accept(null); return; }
        if (d.uploadedKey != null) { send.accept(d.uploadedKey); return; }
        msg.setText("사진을 올리는 중…");
        byte[] jpeg;
        try {
          jpeg = FeedbackPhotos.read(d.photo);
        } catch (java.io.IOException e) {
          msg.setTag(false);
          msg.setText("사진 파일을 읽지 못했어요. 다시 골라 주세요.");
          return;
        }
        store.db.uploadFeedbackPhoto(store.id, d.feedbackId, jpeg, up -> {
          if (!current(target)) return;
          if (!up.ok) {
            msg.setTag(false);
            msg.setText("사진을 올리지 못했어요. 입력한 내용은 그대로예요. 다시 시도하거나 사진 없이 제출할 수 있어요.");
            weighted(recovery, button("다시 시도", true, submit[0]));
            gap(recovery, 8);
            weighted(recovery, button("사진 빼고 제출", false, () -> {
              d.photo = null;
              drawPhoto[0].run();
              submit[0].run();
            }));
            return;
          }
          d.uploadedKey = up.data;
          rememberPhoto(up.data);
          send.accept(up.data);
        });
        return;
      }
      List<String> issueNames = new ArrayList<>();
      for (Issue issue : selected) issueNames.add(labels[issue.ordinal()]);
      String text = ((RadioButton) temp.getChildAt(a)).getText() + " · "
          + ((RadioButton) humidity.getChildAt(b)).getText() + " · "
          + String.join(", ", issueNames) + (note.isEmpty() ? "" : "\n" + note);
      int earned = store.review.food(formSensor, formHour, d.photo != null);
      String result = store.review.submit(formSensor, formHour, text,
          a != 1 || b != 1 || !selected.contains(Issue.NONE), selected, d.photo != null);
      showFoodEarned(earned);
      boardSensor = formSensor;
      boardHour = formHour;
      boardIssue = null;
      resetDraft();
      openBoard();
      ActionButtonStyle.show(new AlertDialog.Builder(this).setTitle("테스트 피드백 결과").setMessage(result)
          .setPositiveButton("게시판 확인", null).create());
    };
    TextView submitButton = button("피드백 제출", true, () -> submit[0].run());
    submitButton.setId(R.id.feedback_submit);
    add(body, submitButton);
  }

  /** 사진 빼기: 이미 올린 임시 사진은 저장소에서도 지운다 */
  private void removePhoto(Runnable redraw) {
    String key = draft.uploadedKey;
    draft.photo = null;
    draft.uploadedKey = null;
    FeedbackPhotos.clear(this);
    if (key != null) store.db.deleteFeedbackPhoto(key, r -> { if (r.ok || !r.error.retryable) forgetPhoto(key); });
    redraw.run();
  }

  private void takePhoto() {
    try {
      java.io.File out = FeedbackPhotos.captureFile(this);
      android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".photos", out);
      android.content.Intent intent = new android.content.Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
          .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
          .addFlags(android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
      startActivityForResult(intent, REQUEST_CAMERA);
    } catch (android.content.ActivityNotFoundException | IllegalArgumentException e) {
      toast("카메라 앱을 열 수 없어요. 앨범에서 골라 주세요.");
    }
  }

  private void choosePhoto() {
    android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
        .setType("image/*").addCategory(android.content.Intent.CATEGORY_OPENABLE);
    try {
      startActivityForResult(android.content.Intent.createChooser(intent, "현장 사진 선택"), REQUEST_GALLERY);
    } catch (android.content.ActivityNotFoundException e) {
      toast("사진을 고를 앱이 없어요.");
    }
  }

  @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
    super.onActivityResult(request, result, data);
    if (request != REQUEST_CAMERA && request != REQUEST_GALLERY) return;
    if (result != RESULT_OK) return;
    android.net.Uri source = request == REQUEST_CAMERA
        ? android.net.Uri.fromFile(FeedbackPhotos.captureFile(this)) : data == null ? null : data.getData();
    if (source == null) { toast("사진을 받지 못했어요."); return; }
    Draft d = draft;
    PHOTO_IO.execute(() -> {
      java.io.File photo = null;
      String problem = null;
      try {
        photo = FeedbackPhotos.prepare(this, source);
      } catch (java.io.IOException | RuntimeException e) {
        problem = "사진을 쓸 수 없어요: " + e.getMessage();
      }
      java.io.File ready = photo;
      String error = problem;
      runOnUiThread(() -> {
        if (isFinishing() || d != draft) return;
        if (ready == null) { toast(error); return; }
        // 같은 글의 키로 다시 올려 덮어쓴다 (게시 전 교체)
        d.photo = ready;
        d.uploadedKey = null;
        if (photoChanged != null) photoChanged.run(); else render();
      });
    });
  }

}
