package com.opensrc.cet;

import android.app.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.opensrc.cet.data.*;
import com.opensrc.cet.pet.*;
import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.results.ResultText;
import java.util.*;

abstract class FieldPages extends Ui {
  FieldStore store;
  String rewardMessage;
  LinearLayout body;
  String screen;
  int boardSensor = 7, boardHour = 12;
  /** 게시판 불편 유형 필터. null 이면 전체 */
  Issue boardIssue;
  int formSensor, formHour = -1;

  boolean preview() { return store.review != null; }

  abstract void go(String page);

  abstract void render();

  abstract void page(String title);

  abstract void openHome();

  abstract void openBoard();

  abstract void setGps(boolean enabled);

  abstract void stopScan();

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

  void login() {
    page("탐사대 접속");
    gap(body, 12);
    eyebrow(body, "C.E.T.    /    충북대학교");
    gap(body, 8);
    add(body, txt("캠퍼스 환경 펫", 32, ink, true));
    gap(body, 6);
    copy(body, "센서를 찾아 캠퍼스를 걷고, 수집한 기록으로 펫을 키워요.");
    gap(body, 16);
    body.addView(new FieldScene(this, 1, null, null), -1, dp(120));
    gap(body, 15);
    LinearLayout form = card(body);
    eyebrow(form, "나의 탐사 계정");
    gap(form, 8);
    EditText name = new EditText(this);
    name.setId(R.id.nickname_field);
    name.setSingleLine();
    name.setHint("닉네임 2~10자");
    name.setTextSize(16);
    add(form, name);
    TextView error = txt("", 13, errorColor, false);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    add(form, error);
    LinearLayout actions = row();
    add(form, actions);
    for (boolean register : new boolean[] {true, false}) {
      if (!register) gap(actions, 8);
      weighted(
          actions,
          button(
              register ? "새로 등록" : "기존 닉네임 접속",
              register,
              () -> {
                error.setText("접속 중…");
                setEnabledAll(actions, false);
                store.enter(
                    name.getText().toString(),
                    register,
                    problem -> {
                      if (isFinishing() || !"login".equals(screen)) return;
                      setEnabledAll(actions, true);
                      if (problem != null) {
                        error.setText(problem);
                        return;
                      }
                      openHome();
                    });
              }));
    }
    gap(body, 12);

    copy(body, "닉네임만으로 접속해요. 닉네임을 아는 사람은 다른 기기에서도 같은 펫을 이용할 수 있어요.");
  }

  void setEnabledAll(LinearLayout group, boolean enabled) {
    for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(enabled);
  }

  /** 서버 요청 결과로 화면을 다시 그리고, 실패면 이유를, 성공이면 message 를 띄운다 */
  FieldStore.Done after(String message) {
    return error -> {
      if (isFinishing()) return;
      render();
      if (error != null) toast(error);
      else if (message != null) toast(message);
    };
  }

  void pet() {
    page("내 펫");
    if (rewardMessage != null) {
      TextView reward = txt(rewardMessage, 16, primary, true);
      add(body, reward);
      String shown = rewardMessage;
      reward.postDelayed(() -> {
        reward.setVisibility(View.GONE);
        if (Objects.equals(shown, rewardMessage)) rewardMessage = null;
      }, 2000);
    }
    if (store.offline) copy(body, "오프라인 · " + store.cachedTime());
    UserState u = store.state();
    PetState p = u.pet;
    eyebrow(body, u.nickname + "의 탐사 일지");
    gap(body, 6);
    add(body, txt("Lv." + p.level + "   " + stage(p.stage), 30, ink, true));
    gap(body, 12);
    scene(body, p, 145);
    gap(body, 9);
    copy(
        body,
        store.lastReceived().sensorNo == 0
            ? "아직 수신한 기록이 없어요."
            : store.lastReceived().siteName + " · " + describeEnvironment());
    heading(body, "성장 기록");
    LinearLayout c = card(body);
    add(c, txt("다음 레벨까지   " + p.progress + " / " + (p.level + 1), 16, ink, true));
    gap(c, 6);
    bar(c, (int) p.progress, (int) p.level + 1);
    gap(c, 8);
    copy(c, "보유 먹이 " + p.foodBalance + "개   ·   " + FieldStore.costumeName(p.equippedCostume));
    gap(c, 8);
    int pending = preview() ? 0 : store.pendingFeeds();
    TextView feed = button(pending > 0 ? "먹이 1개 주기 · 전송 중 " + pending : "먹이 1개 주기", true, () -> {});
    feed.setOnClickListener(v -> {
      // 탭마다 바로 접수 (고정 대기 없음). 잔액보다 많이 누르지 않게만 막는다.
      if (store.state().pet.foodBalance - store.pendingFeeds() < 1) { inactive(feed); return; }
      store.feed(this::onFed);
      int n = store.pendingFeeds();
      feed.setText("먹이 1개 주기 · 전송 중 " + n);
      if (store.state().pet.foodBalance - n < 1) inactive(feed);
    });
    if (preview() || p.foodBalance - pending < 1) inactive(feed);
    add(c, feed);
    if (!preview() && pending > 0) store.resumeFeeds(this::onFed);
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
    add(body, button("탐사대 랭킹", false, () -> go("rank")));
  }

  /** 먹이 응답 하나. 진화는 서버가 확정한 한 건당 한 번만 컷신을 보여준다. */
  void onFed(com.opensrc.cet.data.FeedResult r, String error) {
    if (isFinishing() || isDestroyed()) return;
    if ("pet".equals(screen)) render();
    if (error != null) { toast(error); return; }
    PetState next = r.pet;
    if (r.evolved && store.claimEvolutionCutscene(next.level)) {
      showEvolution(next);
      return;
    }
    if (r.leveledUp && !r.replayed) toast("레벨 업! Lv." + next.level);
  }

  private void showEvolution(PetState next) {
    LinearLayout panel = column();
    EvolutionView cut = new EvolutionView(this, (int) next.level - 1, (int) next.level,
        next.equippedCostume, next.stars(next.equippedCostume));
    panel.addView(cut, -1, dp(230));
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle("진화하고 있어요…").setView(panel)
        .setPositiveButton("확인", null).create();
    dialog.show();
    cut.postDelayed(() -> {
      if (dialog.isShowing()) dialog.setTitle(stage(next.stage) + "로 진화했어요! · Lv." + next.level);
    }, EvolutionView.DURATION_MS * 6 / 10);
  }

  static String starText(int stars) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < 3; i++) s.append(i < stars ? '★' : '☆');
    return s.toString();
  }

  static int rarityColor(String rarity) {
    return Costumes.SSR.equals(rarity) ? 0xffd9a400 : Costumes.SR.equals(rarity) ? 0xff8a4fd8 : 0xff3d8be0;
  }

  String describeEnvironment() {
    PetEnvironment env = store.petEnvironment();
    String act =
        env.action == PetEnvironment.Action.COUGH ? "공기질에 반응해 기침해요"
            : env.action == PetEnvironment.Action.SWEAT
            ? "더워서 땀이 나요"
            : env.action == PetEnvironment.Action.SHIVER ? "추워서 몸을 떨어요" : "편안한 모습이에요";
    return act
        + (env.background == PetEnvironment.Background.DROPLETS
            ? " · 물방울 배경"
            : env.background == PetEnvironment.Background.DESERT ? " · 건조한 배경" : " · 기본 배경");
  }

  void catalog() {
    page("스킨 도감");
    PetState p = store.state().pet;
    eyebrow(body, "우왕이의 스킨");
    gap(body, 6);
    add(body, txt("수집한 스킨   " + p.ownedCostumes.size() + " / " + Costumes.ALL.size(), 26, ink, true));
    int[] owned = new int[3], full = new int[3];
    String[] ranks = {Costumes.SSR, Costumes.SR, Costumes.R};
    for (String code : p.ownedCostumes) {
      int i = java.util.Arrays.asList(ranks).indexOf(Costumes.rarity(code));
      if (i < 0) continue;
      owned[i]++;
      if (p.stars(code) >= 3) full[i]++;
    }
    copy(body, "SSR " + owned[0] + "/10 · SR " + owned[1] + "/15 · R " + owned[2] + "/25 · 3성 "
        + (full[0] + full[1] + full[2]) + "종");
    gap(body, 10);
    scene(body, p, 130);
    gap(body, 8);
    copy(body, "현재 착용  ·  " + (p.equippedCostume == null ? "기본 모습"
        : Costumes.rarity(p.equippedCostume) + " " + FieldStore.costumeName(p.equippedCostume) + " "
        + starText(p.stars(p.equippedCostume))));
    copy(body, "같은 스킨을 다시 뽑으면 1성→2성→3성으로 자동 승급돼요. 1성부터 착용 효과가 생겨요.");
    String section = null;
    for (String code : Costumes.ALL) {
      String rarity = Costumes.rarity(code);
      if (!rarity.equals(section)) {
        section = rarity;
        heading(body, rarity.equals(Costumes.SSR) ? "SSR · 캐릭터 코스프레" : rarity.equals(Costumes.SR)
            ? "SR · 판타지 캐릭터" : "R · 직업 옷");
      }
      gap(body, 8);
      LinearLayout c = card(body), r = row();
      add(c, r);
      boolean have = p.ownedCostumes.contains(code), wear = code.equals(p.equippedCostume);
      TextView name = txt(rarity + "  " + FieldStore.costumeName(code)
          + "\n" + (have ? starText(p.stars(code)) + "  " + p.stars(code) + "성" : "미보유"), 16, ink, true);
      name.setTextColor(have ? ink : muted);
      android.graphics.drawable.Drawable icon = getDrawable(PetArt.costumeResource(code)).mutate();
      if (!have) {
        android.graphics.ColorMatrix gray = new android.graphics.ColorMatrix();
        gray.setSaturation(0);
        icon.setColorFilter(new android.graphics.ColorMatrixColorFilter(gray));
        icon.setAlpha(110);
      }
      int height = dp(64);
      icon.setBounds(0, 0, Math.round((float) height * icon.getIntrinsicWidth() / icon.getIntrinsicHeight()), height);
      name.setCompoundDrawablePadding(dp(10));
      name.setCompoundDrawables(icon, null, null, null);
      android.text.SpannableString label = new android.text.SpannableString(name.getText());
      label.setSpan(new android.text.style.ForegroundColorSpan(rarityColor(rarity)), 0, rarity.length(), 0);
      name.setText(label);
      weighted(r, name);
      TextView b =
          button(
              wear ? "벗기기" : have ? "착용" : "미보유",
              false,
              () -> store.equip(wear ? null : code, after(wear ? "스킨을 벗었어요." : "스킨을 착용했어요.")));
      if (!have) inactive(b);
      r.addView(b);
    }
    gap(body, 12);
    add(body, button("스킨 뽑으러 가기", true, () -> go("draw")));
  }

  private boolean drawingOutfit;
  private long drawStartedAt, capsuleDispensedAt;
  private final Handler drawHandler = new Handler(Looper.getMainLooper());
  private CapsuleMachineView capsuleMachine;

  @Override protected void onDestroy() {
    drawHandler.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  void drawPage() {
    page("뽑기");
    PetState p = store.state().pet;
    eyebrow(body, "스킨 도감   /   코스튬 뽑기");
    gap(body, 6);
    add(body, txt("다음 의상은 뭘까?", 28, ink, true));
    gap(body, 12);
    capsuleMachine = new CapsuleMachineView(this);
    capsuleMachine.showDraw(drawingOutfit ? drawStartedAt : 0, capsuleDispensedAt);
    body.addView(capsuleMachine, -1, dp(218));
    gap(body, 12);
    LinearLayout c = card(body);
    java.util.Map<String, Integer> stars = PetCostumes.starsOf(p.ownedCostumes, p.costumeStars);
    if (preview()) {
      for (String code : store.review.prefs.getStringSet("outfits", java.util.Collections.emptySet())) stars.put(code, 3);
    }
    int remaining = PetCostumes.candidates(stars).size();
    if (preview()) {
      add(c, txt("미보유 스킨 " + remaining + "종", 20, ink, true));
    } else {
      add(c, txt("한 번에 먹이 " + p.nextDrawCost + "개", 20, ink, true));
      gap(c, 6);
      copy(c, "현재 먹이 " + p.foodBalance + "개 · 뽑을 수 있는 스킨 " + remaining + "종");
      java.util.Map<String, Double> odds = PetCostumes.rarityOdds(stars);
      StringBuilder o = new StringBuilder();
      for (java.util.Map.Entry<String, Double> e : odds.entrySet()) {
        if (o.length() > 0) o.append(" · ");
        double pct = e.getValue() * 100;
        o.append(e.getKey()).append(' ').append(pct == Math.rint(pct)
            ? String.valueOf((long) pct) : String.format(java.util.Locale.KOREA, "%.1f", pct)).append('%');
      }
      if (o.length() > 0) copy(c, "확률  " + o);
    }
    PetActionError error = PetCostumes.drawError(p.level, p.foodBalance, stars);
    String hint =
        error == null
            ? "같은 스킨이 나오면 자동으로 성급이 올라가요 (최대 3성)."
            : error == PetActionError.LEVEL_LOCKED
                ? "성체가 되는 Lv.16에 열려요."
                : error == PetActionError.ALL_OWNED ? "50종 모두 3성이에요." : "먹이가 부족해요.";
    gap(c, 8);
    copy(c, preview() && remaining > 0 ? "테스트 모드에서는 먹이 없이 미보유 의상을 뽑아 착용할 수 있어요."
        : remaining == 0 ? "50종 모두 3성이에요." : hint);
    gap(c, 10);
    String drawLabel = preview() ? "테스트 뽑기 · 무료" : "먹이 " + p.nextDrawCost + "개로 뽑기";
    TextView b = button(drawingOutfit ? "뽑는 중…" : drawLabel,
        true, () -> {
          if (drawingOutfit) return;
          drawingOutfit = true;
          drawStartedAt = SystemClock.uptimeMillis();
          capsuleDispensedAt = 0;
          render();
          if (preview()) store.sampleOutfit(this::onOutfitDrawn);
          else store.draw(this::onOutfitDrawn);
        });
    if (drawingOutfit || (preview() ? remaining == 0 : error != null)) inactive(b);
    add(c, b);
    gap(body, 10);
    add(body, button("스킨 도감 보기", false, () -> go("catalog")));
  }

  private boolean viewingDraw() {
    return !isFinishing() && !isDestroyed() && "draw".equals(screen);
  }

  private void onOutfitDrawn(String code, String rarity, int stars, String problem) {
    if (!viewingDraw() || problem != null) {
      drawingOutfit = false;
      if (viewingDraw()) {
        render();
        toast(problem);
      }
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
      drawHandler.postDelayed(() -> revealOutfit(code, rarity, stars), CapsuleMachineView.REVEAL_MS);
    }, delay);
  }

  private void revealOutfit(String code, String rarity, int stars) {
    drawingOutfit = false;
    if (!viewingDraw()) {
      capsuleDispensedAt = 0;
      return;
    }
    render();
    LinearLayout scene = column();
    scene.addView(new FieldScene(this, 16, code, stars, store.petEnvironment()), -1, dp(190));
    TextView grade = txt((rarity == null ? "" : rarity + "  ") + starText(stars) + "  " + stars + "성"
        + (stars == 0 ? " · 새 스킨" : " · 자동 승급"), 17, rarity == null ? ink : rarityColor(rarity), true);
    grade.setGravity(android.view.Gravity.CENTER);
    scene.addView(grade);
    boolean wearing = code.equals(store.state().pet.equippedCostume);
    AlertDialog.Builder dialog = new AlertDialog.Builder(this)
        .setTitle(FieldStore.costumeName(code) + (stars == 0 ? " 획득" : " " + stars + "성 달성"))
        .setView(scene)
        .setOnDismissListener(d -> {
          capsuleDispensedAt = 0;
          if (viewingDraw()) capsuleMachine.showDraw(0, 0);
        });
    if (wearing) dialog.setPositiveButton("확인", null);
    else dialog.setPositiveButton("지금 착용", (d, w) -> store.equip(code, after("스킨을 착용했어요.")))
        .setNegativeButton("나중에", null);
    dialog.show();
  }

  private boolean sitesExpanded;

  void dailyPage() {
    page("일일 퀘스트");
    LinearLayout target = body;
    TextView loading = txt("오늘의 퀘스트를 불러오는 중…", 16, muted, false);
    add(target, loading);
    if (preview()) {
      loading.setText("닉네임으로 접속하면 오늘의 퀘스트를 확인할 수 있어요.");
      return;
    }
    store.db.getDailyQuests(store.id, result -> {
      if (!current(target)) return;
      if (!result.ok) { retry(target, loading, FieldStore.message(result.error)); return; }
      DailyQuests q = result.data;
      target.removeView(loading);
      eyebrow(target, q.day + "  ·  매일 00:00 초기화 (한국시간)");
      int total = q.firstFood + q.normalFood + q.shadowFood + q.feedbackFood;
      add(target, txt("오늘 획득한 먹이 " + total + "개", 24, ink, true));
      int completed = q.completedSites.size();
      LinearLayout first = card(target);
      add(first, txt("센서별 첫 수집", 17, ink, true));
      copy(first, completed + " / " + q.sites.size() + "곳 · 새 지점마다 먹이 +" + PetRewards.FIRST_SENSOR_DAY_FOOD);
      bar(first, completed, Math.max(1, q.sites.size()));
      copy(first, "오늘 지급된 먹이 " + q.firstFood + "개");
      LinearLayout details = column();
      for (int n : q.sites) copy(details, (q.completedSites.contains(n) ? "✓ 획득 완료" : "미완료")
          + "   ·   센서 " + n);
      TextView toggleSites = button(sitesExpanded ? "지점 접기" : "지점별 달성 보기", false, () -> {});
      toggleSites.setOnClickListener(v -> {
        sitesExpanded = !sitesExpanded;
        details.setVisibility(sitesExpanded ? View.VISIBLE : View.GONE);
        toggleSites.setText(sitesExpanded ? "지점 접기" : "지점별 달성 보기");
      });
      add(first, toggleSites);
      add(first, details);
      details.setVisibility(sitesExpanded ? View.VISIBLE : View.GONE);
      repeatQuest(target, "일반지역 수집", q.normal, PetRewards.NORMAL_FIVE_FOOD, q.normalFood);
      repeatQuest(target, "음영지역 수집", q.shadow, PetRewards.SHADOW_FIVE_FOOD, q.shadowFood);
      LinearLayout feedback = card(target);
      add(feedback, txt("현장 피드백", 17, ink, true));
      copy(feedback, "오늘 획득 " + q.feedbackFood + "개");
      copy(feedback, "근거 1건부터 · 글마다 먹이 " + PetRewards.FEEDBACK_FOOD + "개, 사진 1장이면 "
          + PetRewards.FEEDBACK_FOOD_WITH_PHOTO + "개 · 하루 상한 없음");
      add(feedback, button("피드백 작성", false, this::openForm));
      add(target, button("새로고침", false, this::render));
    });
  }

  private void repeatQuest(LinearLayout target, String title, int count, int reward, int earned) {
    LinearLayout item = card(target);
    add(item, txt(title + " · 반복", 17, ink, true));
    int progress = count % 5;
    copy(item, "오늘 " + count + "회 수집 · 지급된 먹이 " + earned + "개");
    if (count >= 5) copy(item, "✓ 오늘 " + (count / 5) + "회차 달성");
    bar(item, progress, 5);
    copy(item, "다음 보상까지 " + (5-progress) + "회 · 먹이 +" + reward);
  }

  void ranking() {
    page("탐사대 랭킹");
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
    heading(body, "상위 50명");
    copy(body, "레벨과 진행도가 같으면 같은 순위예요.");
    gap(body, 8);
    LinearLayout list = card(body);
    for (RankRow entry : r.top) {
      addRankRow(list, entry);
      gap(list, 8);
    }
    LinearLayout me = card(body);
    eyebrow(me, "내 순위");
    gap(me, 6);
    addRankRow(me, r.me);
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
    LinearLayout filters = row();
    add(body, filters);
    weighted(filters, button("센서 " + boardSensor + " ▾", false, () ->
        pick("게시판 센서", sensorNumbers(), false, n -> { boardSensor = n; render(); })));
    weighted(filters, button(ReviewField.slot(boardHour) + " ▾", false, () ->
        pick("수집 시간대", ReviewField.HOURS, true, h -> { boardHour = h; render(); })));
    if (!preview()) {
      add(body, button("불편 유형 · " + (boardIssue == null ? "전체" : ResultText.issue(boardIssue)) + " ▾", false,
          this::pickBoardIssue));
      add(body, button("피드백 작성", true, this::openForm));
      add(body, button("환경 개선 결과", false, () -> startActivity(
          com.opensrc.cet.results.SiteResultsActivity.createIntent(this, boardSensor))));
      LinearLayout target = body;
      TextView status = txt("의견을 불러오는 중…", 15, muted, false);
      add(target, status);
      store.db.getFeedbackBoard(boardSensor, boardHour, null, r -> {
        if (!current(target)) return;
        if (!r.ok) { retry(target, status, FieldStore.message(r.error)); return; }
        target.removeView(status);
        FeedbackBoard board = r.data;
        SiteSlot<Issue> slot = board.summary;
        heading(target, board.siteName + " · " + ResultText.slot(boardHour)
            + (slot == null ? "" : " · " + ResultText.status(slot.status)));
        if (slot != null) {
          copy(target, "최근 14일 의견 " + slot.responseN + "건 · 불편 " + slot.uncomfortableN
              + "건 (" + ResultText.rate(slot.discomfortRate) + ") · 불편 접수 " + slot.distinctDiscomfortDays + "일");
          if (!slot.topIssues.isEmpty()) copy(target, "주요 불편 · " + ResultText.topIssues(slot.topIssues));
        }
        if (board.days.isEmpty()) copy(target, "이 시간대에 등록된 의견이 없어요.");
        int shown = 0;
        for (BoardDay day : board.days) {
          List<BoardPost> posts = new ArrayList<>();
          for (BoardPost post : day.posts) if (boardIssue == null || post.issues.contains(boardIssue)) posts.add(post);
          if (posts.isEmpty()) continue;
          // 같은 수집일 안에서는 최근 제출순
          posts.sort((a, b) -> b.submittedAt.compareTo(a.submittedAt));
          heading(target, day.collectionDate + " 수집");
          for (BoardPost post : posts) {
            shown++;
            LinearLayout item = card(target);
            item.setClickable(true);
            item.setOnClickListener(v -> postDetail(board.siteName, day.collectionDate, post));
            eyebrow(item, "제출 " + java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm")
                .withZone(java.time.ZoneId.of("Asia/Seoul")).format(post.submittedAt)
                + " · " + evidenceLabel(post.evidenceCount, post.photoUrl != null));
            List<String> issues = new ArrayList<>();
            for (Issue issue : post.issues) issues.add(ResultText.issue(issue));
            copy(item, TEMP[post.feltTemp.ordinal()] + " · " + HUMID[post.feltHumidity.ordinal()]
                + " · " + String.join(", ", issues));
            if (post.memo != null && !post.memo.isEmpty()) {
              TextView memo = txt(post.memo, 15, ink, false);
              memo.setMaxLines(2);
              memo.setEllipsize(TextUtils.TruncateAt.END);
              add(item, memo);
            }
            copy(item, "눌러서 자세히 보기" + (post.photoUrl != null ? " · 사진 있음" : ""));
          }
        }
        if (!board.days.isEmpty() && shown == 0) copy(target, "이 불편 유형의 의견이 없어요.");
      });
      return;
    }
    List<ReviewField.Post> posts = store.review.posts(boardSensor, boardHour);
    SiteSlot<Issue> summary = store.review.summary(boardSensor, boardHour, posts);
    heading(body, "센서 " + boardSensor + " · " + ReviewField.slot(boardHour) + " · " + ResultText.status(summary.status));
    LinearLayout totals = card(body);
    copy(totals, "최근 14일 의견 " + summary.responseN + "건 중 불편 " + summary.uncomfortableN
        + "건 (" + ResultText.rate(summary.discomfortRate) + ") · 불편 접수 " + summary.distinctDiscomfortDays + "일");
    if (!summary.topIssues.isEmpty()) copy(totals, "주요 불편 · " + ResultText.topIssues(summary.topIssues));
    gap(body, 8);
    add(body, button("피드백 작성", true, this::openForm));
    if (posts.isEmpty()) copy(body, "이 시간대에는 아직 의견이 없어요.");
    java.time.LocalDate day = null;
    for (ReviewField.Post post : posts) {
      if (!post.day.equals(day)) { day = post.day; heading(body, day + " 수집"); }
      LinearLayout c = card(body);
      eyebrow(c, "제출 " + MainActivity.time(post.at) + " · 근거 " + post.evidence + "건");
      gap(c, 4);
      add(c, txt(post.text, 15, ink, false));
      gap(body, 6);
    }
  }

  private void pickBoardIssue() {
    Issue[] values = Issue.values();
    String[] labels = new String[values.length + 1];
    labels[0] = "전체";
    for (int i = 0; i < values.length; i++) labels[i + 1] = ResultText.issue(values[i]);
    new AlertDialog.Builder(this).setTitle("불편 유형")
        .setItems(labels, (d, which) -> { boardIssue = which == 0 ? null : values[which - 1]; render(); })
        .show();
  }

  /** 게시글 상세: 전체 메모, 체감 온도·습도, 불편 유형, 근거 수, 사진(누르면 크게) */
  void postDetail(String siteName, java.time.LocalDate collectionDate, BoardPost post) {
    LinearLayout box = column();
    pad(box, 4, 4);
    eyebrow(box, siteName + " · " + collectionDate + " " + ResultText.slot(boardHour) + " 수집");
    copy(box, "제출 " + java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm")
        .withZone(java.time.ZoneId.of("Asia/Seoul")).format(post.submittedAt));
    copy(box, "수집 근거 " + post.evidenceCount + "건");
    copy(box, "체감 온도 · " + TEMP[post.feltTemp.ordinal()]);
    copy(box, "체감 습도 · " + HUMID[post.feltHumidity.ordinal()]);
    List<String> issues = new ArrayList<>();
    for (Issue issue : post.issues) issues.add(ResultText.issue(issue));
    copy(box, "불편 유형 · " + String.join(", ", issues));
    gap(box, 6);
    add(box, txt(post.memo == null || post.memo.isEmpty() ? "(메모 없음)" : post.memo, 16, ink, false));
    if (post.photoUrl != null) {
      gap(box, 8);
      TextView status = txt("사진을 불러오는 중…", 14, muted, false);
      add(box, status);
      ImageView image = new ImageView(this);
      image.setAdjustViewBounds(true);
      image.setMaxHeight(dp(260));
      image.setContentDescription("현장 사진 · 누르면 크게 보기");
      image.setOnClickListener(v -> showPhoto(post.photoUrl));
      box.addView(image, -1, -2);
      PHOTO_IO.execute(() -> {
        android.graphics.Bitmap bitmap = null;
        try { bitmap = FeedbackPhotos.decode(FeedbackPhotos.download(post.photoUrl), 900); }
        catch (java.io.IOException ignored) {}
        android.graphics.Bitmap loaded = bitmap;
        runOnUiThread(() -> {
          if (loaded == null) { status.setText("사진을 불러오지 못했어요."); return; }
          status.setText("사진을 누르면 크게 볼 수 있어요.");
          image.setImageBitmap(loaded);
        });
      });
    }
    ScrollView scroll = new ScrollView(this);
    scroll.addView(box);
    new AlertDialog.Builder(this).setTitle("의견 자세히 보기").setView(scroll)
        .setPositiveButton("닫기", null).show();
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
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle("현장 사진").setView(box)
        .setPositiveButton("닫기", null).show();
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
            store.refreshUser(error -> {});
            openBoard();
            String food = result.awardedFood > 0
                ? "지급된 먹이 " + result.awardedFood + "개" + (key != null ? " · 사진 1장 첨부" : "")
                : "이번 글에는 먹이가 지급되지 않았어요.";
            new AlertDialog.Builder(this).setTitle(result.replayed ? "이미 등록된 의견이에요" : "의견을 등록했어요")
                .setMessage(food + "\n최근 14일 의견 " + result.responseBefore + "건 → " + result.responseAfter + "건")
                .setPositiveButton("확인", null).show();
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
      String result = store.review.submit(formSensor, formHour, text,
          a != 1 || b != 1 || !selected.contains(Issue.NONE), selected, d.photo != null);
      boardSensor = formSensor;
      boardHour = formHour;
      resetDraft();
      openBoard();
      new AlertDialog.Builder(this).setTitle("테스트 피드백 결과").setMessage(result)
          .setPositiveButton("게시판 확인", null).show();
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
