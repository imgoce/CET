package com.opensrc.cet;

import android.app.*;
import android.os.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import com.opensrc.cet.data.*;
import com.opensrc.cet.pet.*;
import java.time.Instant;
import java.util.*;

abstract class FieldPages extends Ui {
  FieldStore store;
  LinearLayout body;
  String screen;

  abstract void go(String page);

  abstract void render();

  abstract void page(String title);

  abstract void openHome();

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
        return "새끼";
      case HATCHLING:
        return "해츨링";
      case ADULT:
        return "성체";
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
        store.selected() == 0
            ? "지도에서 지점을 선택하면 펫이 환경에 반응해요."
            : "선택 지점 " + store.selected() + "번 · " + describeEnvironment());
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
    if (p.foodBalance < 1) inactive(feed);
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
    eyebrow(body, "내 펫의 머리장식");
    gap(body, 6);
    add(body, txt("수집한 장식   " + p.ownedCostumes.size() + " / 4", 26, ink, true));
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
      icon.setBounds(0, 0, dp(32), dp(28));
      name.setCompoundDrawablePadding(dp(10));
      name.setCompoundDrawables(icon, null, null, null);
      weighted(r, name);
      TextView b =
          button(
              wear ? "벗기기" : owned ? "착용" : "미보유",
              false,
              () -> store.equip(wear ? null : code, after(wear ? "장식을 벗었어요." : "장식을 착용했어요.")));
      if (!owned) inactive(b);
      r.addView(b);
    }
    gap(body, 12);
    add(body, button("장식 뽑으러 가기", true, () -> go("draw")));
  }

  void drawPage() {
    page("뽑기");
    PetState p = store.state().pet;
    eyebrow(body, "스킨 도감   /   장식 뽑기");
    gap(body, 6);
    add(body, txt("다음 장식은 뭘까?", 28, ink, true));
    gap(body, 12);
    scene(body, p, 145);
    gap(body, 12);
    LinearLayout c = card(body);
    add(c, txt("한 번에 먹이 " + p.nextDrawCost + "개", 20, ink, true));
    gap(c, 6);
    copy(c, "현재 먹이 " + p.foodBalance + "개   ·   미보유 장식 " + (4 - p.ownedCostumes.size()) + "종");
    PetActionError error =
        PetCostumes.drawError(p.level, p.foodBalance, p.drawCount, p.ownedCostumes);
    String hint =
        error == null
            ? "미보유 머리장식 중 하나를 얻어요."
            : error == PetActionError.LEVEL_LOCKED
                ? "성체가 되는 Lv.16에 열려요."
                : error == PetActionError.ALL_OWNED ? "장식 4종을 모두 모았어요." : "먹이가 부족해요.";
    gap(c, 8);
    copy(c, hint);
    gap(c, 10);
    TextView b =
        button(
            "먹이 " + p.nextDrawCost + "개로 뽑기",
            true,
            () -> store.draw((code, problem) -> {
              if (isFinishing()) return;
              render();
              if (problem != null) {
                toast(problem);
                return;
              }
              new AlertDialog.Builder(this)
                  .setIcon(PetArt.costumeResource(code))
                  .setTitle(FieldStore.costumeName(code) + " 획득")
                  .setMessage("스킨 도감에 새 장식을 추가했어요.")
                  .setPositiveButton(
                      "지금 착용",
                      (d, w) -> store.equip(code, after("새 장식을 착용했어요.")))
                  .setNegativeButton("닫기", null)
                  .show();
            }));
    if (error != null) inactive(b);
    add(c, b);
    gap(body, 10);
    add(body, button("스킨 도감 보기", false, () -> go("catalog")));
  }

  void ranking() {
    page("탐사대 랭킹");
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
    add(me, txt(r.me.rank + "위   " + r.me.nickname, 22, primary, true));
    heading(body, "상위 50명");
    copy(body, "레벨과 진행도가 같으면 같은 순위예요.");
    gap(body, 8);
    LinearLayout list = card(body);
    for (RankRow entry : r.top) {
      TextView v =
          txt(
              entry.rank
                  + "위     "
                  + entry.nickname
                  + "       Lv."
                  + entry.level
                  + " · "
                  + entry.progress
                  + "/"
                  + (entry.level + 1),
              15,
              ink,
              false);
      pad(v, 1, 9);
      add(list, v);
    }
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

  void feedback() {
    page("현장 피드백");
    long now = Instant.now().getEpochSecond();
    String problem = store.feedbackProblem(now);
    eyebrow(body, "수집 지점의 체감 환경");
    gap(body, 7);
    add(body, txt("어떻게 느꼈나요?", 27, ink, true));
    gap(body, 10);
    LinearLayout c = card(body);
    if (problem != null) {
      add(c, txt(problem, 17, ink, true));
      gap(c, 8);
      copy(c, "승인된 수집 1건에 한 번, 10분 이내에 남길 수 있어요. 오늘 " + store.countToday() + " / 3건을 사용했어요.");
      gap(body, 12);
      add(body, button("설정에서 승인 기록 예시 만들기", false, () -> go("settings")));
      return;
    }
    add(
        c,
        txt("센서 " + store.account.getInt("receiptSensor", 7) + "   ·   승인 기록 예시", 17, ink, true));
    gap(c, 6);
    copy(
        c,
        "수집 시각 "
            + MainActivity.time(Instant.ofEpochSecond(store.account.getLong("receiptAt", 0)))
            + " 기준 10분 이내 · 오늘 "
            + store.countToday()
            + " / 3건");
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
              String note = memo.getText().toString().trim();
              if (a < 0 || b < 0 || selected.isEmpty()) {
                msg.setText("체감 온도와 습도, 불편한 점을 선택해 주세요.");
                return;
              }
              if (note.codePointCount(0, note.length()) > 100) {
                msg.setText("메모를 100자 이내로 줄여 주세요.");
                return;
              }
              FeedbackInput f =
                  new FeedbackInput(
                      UUID.randomUUID(),
                      store.id,
                      store.receiptSensor(),
                      store.receiptDate(),
                      store.receiptSlot(),
                      FeltTemp.values()[a],
                      FeltHumidity.values()[b],
                      selected,
                      note.isEmpty() ? null : note);
              String error = store.submit(f);
              if (error != null) {
                msg.setText(error);
                return;
              }
              openHome();
              go("pet");
              reward("모의 피드백 저장 · 서버 전송 안 함");
            }));
  }

  void reward(String label) {
    TextView banner = txt(label, 16, WHITE, true);
    banner.setGravity(17);
    banner.setBackground(shape(primary, 18, false));
    pad(banner, 18, 12);
    FrameLayout root = findViewById(android.R.id.content);
    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            -2, -2, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
    lp.topMargin = dp(65);
    root.addView(banner, lp);
    banner.announceForAccessibility(label);
    banner.postDelayed(() -> root.removeView(banner), 2000);
  }
}
