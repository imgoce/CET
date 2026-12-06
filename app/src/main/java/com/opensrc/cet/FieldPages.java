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
  LinearLayout body;
  String screen;
  int boardSensor = 7, boardHour = 12;
  int formSensor, formHour;

  void enterReview() {
    startActivity(new android.content.Intent(this, MainActivity.class).putExtra("uiReview", true));
  }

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
        new FieldScene(this, (int) pet.level, pet.equippedCostume, store.petEnvironment()),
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
    add(body, button("로그인 없이 UI 테스트", false, this::enterReview));
    copy(body, "같은 닉네임으로 다른 기기에서 접속하면 같은 펫을 이어서 키워요.");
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
    TextView[] feedButton = new TextView[1];
    TextView feed =
        button(
            "먹이 1개 주기",
            true,
            () -> {
              inactive(feedButton[0]);
              store.feed(
                  error -> {
                    if (isFinishing()) return;
                    render();
                    if (error != null) {
                      toast(error);
                      return;
                    }
                    PetState next = store.state().pet;
                    toast(
                        next.stage != p.stage
                            ? "진화했어요! " + stage(next.stage) + " Lv." + next.level
                            : next.level > p.level ? "레벨 업! Lv." + next.level : "먹이를 1개 먹었어요.");
                  });
            });
    feedButton[0] = feed;
    if (preview() || p.foodBalance < 1) inactive(feed);
    add(c, feed);
    heading(body, "승인된 수집 기여");
    LinearLayout quota = card(body);
    add(quota, txt("일반 지역   " + u.normalRemainder + " / 5", 15, ink, true));
    bar(quota, u.normalRemainder, 5);
    gap(quota, 8);
    add(quota, txt("음영 지역   " + u.shadowRemainder + " / 5", 15, ink, true));
    bar(quota, u.shadowRemainder, 5);
    gap(body, 12);
    add(body, button("탐사대 랭킹", false, () -> go("rank")));
  }

  String describeEnvironment() {
    PetEnvironment env = store.petEnvironment();
    String act =
        env.action == PetEnvironment.Action.SWEAT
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
    eyebrow(body, "우왕이의 의상");
    gap(body, 6);
    add(body, txt("수집한 코스튬   " + p.ownedCostumes.size() + " / " + Costumes.ALL.size(), 26, ink, true));
    gap(body, 10);
    scene(body, p, 110);
    gap(body, 8);
    copy(body, "현재 착용  ·  " + FieldStore.costumeName(p.equippedCostume));
    for (String code : Costumes.ALL) {
      gap(body, 8);
      LinearLayout c = card(body), r = row();
      add(c, r);
      boolean owned = p.ownedCostumes.contains(code), wear = code.equals(p.equippedCostume);
      TextView name = txt(FieldStore.costumeName(code), 18, ink, true);
      android.graphics.drawable.Drawable icon = getDrawable(PetArt.costumeResource(code));
      int height = dp(62);
      icon.setBounds(0, 0, Math.round((float) height * icon.getIntrinsicWidth() / icon.getIntrinsicHeight()), height);
      name.setCompoundDrawablePadding(dp(10));
      name.setCompoundDrawables(icon, null, null, null);
      weighted(r, name);
      TextView b =
          button(
              wear ? "벗기기" : owned ? "착용" : "미보유",
              false,
              () -> store.equip(wear ? null : code, after(wear ? "코스튬을 벗었어요." : "코스튬을 착용했어요.")));
      if (!owned) inactive(b);
      r.addView(b);
    }
    gap(body, 12);
    add(body, button("코스튬 뽑으러 가기", true, () -> go("draw")));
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
    int remaining = Costumes.ALL.size() - p.ownedCostumes.size();
    if (preview()) {
      add(c, txt("미보유 코스튬 " + remaining + "종", 20, ink, true));
    } else {
      add(c, txt("한 번에 먹이 " + p.nextDrawCost + "개", 20, ink, true));
      gap(c, 6);
      copy(c, "현재 먹이 " + p.foodBalance + "개 · 미보유 코스튬 " + remaining + "종");
    }
    PetActionError error =
        PetCostumes.drawError(p.level, p.foodBalance, p.drawCount, p.ownedCostumes);
    String hint =
        error == null
            ? "미보유 코스튬 중 하나를 얻어요."
            : error == PetActionError.LEVEL_LOCKED
                ? "성체가 되는 Lv.16에 열려요."
                : error == PetActionError.ALL_OWNED ? "코스튬을 모두 모았어요." : "먹이가 부족해요.";
    gap(c, 8);
    copy(c, preview() && remaining > 0 ? "테스트 모드에서는 먹이 없이 미보유 의상을 뽑아 착용할 수 있어요."
        : remaining == 0 ? "코스튬을 모두 모았어요." : hint);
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

  private void onOutfitDrawn(String code, String problem) {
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
      drawHandler.postDelayed(() -> revealOutfit(code), CapsuleMachineView.REVEAL_MS);
    }, delay);
  }

  private void revealOutfit(String code) {
    drawingOutfit = false;
    if (!viewingDraw()) {
      capsuleDispensedAt = 0;
      return;
    }
    render();
    LinearLayout scene = column();
    scene.addView(new FieldScene(this, 16, code, store.petEnvironment()), -1, dp(190));
    new AlertDialog.Builder(this)
        .setTitle(FieldStore.costumeName(code) + " 획득")
        .setView(scene)
        .setPositiveButton("지금 착용", (d, w) -> store.equip(code, after("코스튬을 착용했어요.")))
        .setNegativeButton("나중에", null)
        .setOnDismissListener(dialog -> {
          capsuleDispensedAt = 0;
          if (viewingDraw()) capsuleMachine.showDraw(0, 0);
        }).show();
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
    LinearLayout me = card(body);
    eyebrow(me, "내 순위");
    gap(me, 6);
    addRankRow(me, r.me);
    heading(body, "상위 50명");
    copy(body, "레벨과 진행도가 같으면 같은 순위예요.");
    gap(body, 8);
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
    add(player, txt("Lv." + entry.level + " · " + entry.progress + "/" + (entry.level + 1),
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
      heading(body, "게시판 연동 대기");
      copy(body, "팀 서버 연결 후 지점별 의견과 최근 14일의 점검 결과가 표시돼요. 지도의 현장 의뢰도 서버 승인 후 열려요.");
      add(body, button("피드백 작성", false, this::openForm));
      add(body, button("환경 개선 결과 보기", false, () -> startActivity(
          com.opensrc.cet.results.SiteResultsActivity.createIntent(this, null))));
      return;
    }
    LinearLayout filters = row();
    add(body, filters);
    weighted(filters, button("센서 " + boardSensor + " ▾", false, () ->
        pick("게시판 센서", ReviewField.SENSORS, false, n -> { boardSensor = n; render(); })));
    weighted(filters, button(ReviewField.slot(boardHour) + " ▾", false, () ->
        pick("수집 시간대", ReviewField.HOURS, true, h -> { boardHour = h; render(); })));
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

  private void pick(String title, int[] values, boolean hours, java.util.function.IntConsumer select) {
    String[] labels = new String[values.length];
    for (int i = 0; i < values.length; i++) {
      labels[i] = hours ? ReviewField.slot(values[i]) : "센서 " + values[i];
    }
    new AlertDialog.Builder(this).setTitle(title)
        .setItems(labels, (dialog, index) -> select.accept(values[index])).show();
  }

  void openForm() {
    formSensor = 0;
    formHour = 0;
    go("feedback");
  }

  void feedback() {
    page("현장 피드백 작성");
    if (!preview()) {
      heading(body, "수집 근거 조회 연동 대기");
      copy(body, "연동 후 당일에 직접 수집한 센서와 시간대를 고를 수 있어요.");
      return;
    }
    eyebrow(body, "테스트 수집일  " + ReviewField.DAY);
    heading(body, "어디에서 수집했나요?");
    LinearLayout c = card(body);
    add(c, button(formSensor == 0 ? "센서 선택" : "센서 " + formSensor + " ▾", false, () ->
        pick("센서 선택", ReviewField.SENSORS, false, n -> {
          formSensor = n; formHour = 0; render();
        })));
    if (formSensor == 0) return;
    int[] hours = java.util.Arrays.stream(ReviewField.HOURS)
        .filter(h -> store.review.evidence(formSensor, h) > 0).toArray();
    add(c, button(formHour == 0 ? "수집 시간대 선택" : ReviewField.slot(formHour) + " ▾", false, () ->
        pick("내 수집 기록이 있는 시간대", hours, true, h -> { formHour = h; render(); })));
    if (formHour == 0) return;
    int n = store.review.evidence(formSensor, formHour);
    if (store.review.submitted(formSensor, formHour)) {
      copy(c, "이미 작성했어요 · 제출 근거 " + n + "건");
      return;
    }
    if (n < 30) {
      copy(c, "근거 " + n + "/30건 · " + (30-n) + "건 더 수집하면 작성 가능");
      return;
    }
    copy(c, "근거 " + n + "건 · 이번 제출 보상 " + store.review.food(formSensor, formHour) + "개");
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
    add(body, memo);
    TextView msg = txt("", 14, errorColor, true);
    msg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    add(body, msg);
    gap(body, 8);
    add(
        body,
        button(
            "피드백 제출",
            true,
            () -> {
              int a = temp.indexOfChild(temp.findViewById(temp.getCheckedRadioButtonId())),
                  b =
                      humidity.indexOfChild(
                          humidity.findViewById(humidity.getCheckedRadioButtonId()));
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
              List<String> issueNames = new ArrayList<>();
              for (Issue issue : selected) issueNames.add(labels[issue.ordinal()]);
              String text = ((RadioButton) temp.getChildAt(a)).getText() + " · "
                  + ((RadioButton) humidity.getChildAt(b)).getText() + " · "
                  + String.join(", ", issueNames) + (note.isEmpty() ? "" : "\n" + note);
              String result = store.review.submit(formSensor, formHour, text,
                  a != 1 || b != 1 || !selected.contains(Issue.NONE), selected);
              boardSensor = formSensor;
              boardHour = formHour;
              openBoard();
              new AlertDialog.Builder(this).setTitle("테스트 피드백 결과").setMessage(result)
                  .setPositiveButton("게시판 확인", null).show();
            }));
  }

}
