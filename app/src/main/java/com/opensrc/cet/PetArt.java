package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.opensrc.cet.data.Costumes;
import com.opensrc.cet.pet.PetEnvironment;
import com.opensrc.cet.pet.PetGrowth;

/**
 * 지도·상세 화면이 함께 쓰는 우왕이, 스킨, 환경 효과, 성급 효과.
 * 스킨은 캐릭터 전체 그림이라 기본 모습을 대신한다(얼굴이 겹치지 않는다). 성급 효과는 투명 레이어로
 * 착용한 스킨의 뒤·앞에 그린다. 등급(R·SR·SSR) × 1~3성 = 9개 조합 (계약 r6.2 §11).
 */
final class PetArt {
  private static final float[] STAGE_HEIGHTS = {.62f, .76f, .90f, 1f};
  /** 스킨 그림(418×406, 발끝 398) 한 픽셀이 차지하는 도형 단위. 얼굴 크기를 기본 모습과 맞춘다. */
  private static final float SKIN_UNIT = .25f;
  private final Drawable[] stages;
  private final Paint effect = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint fx = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final RectF oval = new RectF();
  private final Context context;
  private int loadedOutfit;
  private Drawable dressed;
  private final boolean grayscaleCostume;
  /** 진화 컷신용 흰 빛 덮기 0~1 */
  private float flash;

  void setFlash(float amount) {
    flash = Math.max(0, Math.min(1, amount));
  }

  PetArt(Context context) {
    this(context, false);
  }

  PetArt(Context context, boolean grayscaleCostume) {
    stages = new Drawable[] {
        context.getDrawable(R.drawable.uwang_egg),
        context.getDrawable(R.drawable.uwang_child),
        context.getDrawable(R.drawable.uwang_teen),
        context.getDrawable(R.drawable.uwang_base)
    };
    this.context = context;
    this.grayscaleCostume = grayscaleCostume;
  }

  static ColorMatrixColorFilter grayscaleCostumeFilter() {
    ColorMatrix matrix = new ColorMatrix();
    matrix.setSaturation(0);
    return new ColorMatrixColorFilter(matrix);
  }

  static int costumeResource(String code) {
    if (code == null) return 0;
    switch (code) {
      case "FIRE_BREATH": return R.drawable.skin_fire_breath;
      case "STAR": return R.drawable.skin_star;
      case "CAPTAIN": return R.drawable.skin_captain;
      case "BAT": return R.drawable.skin_bat;
      case "SUPER": return R.drawable.skin_super;
      case "ORANGE_GI": return R.drawable.skin_orange_gi;
      case "LION_UNIFORM": return R.drawable.skin_lion_uniform;
      case "CLOUD_CLOAK": return R.drawable.skin_cloud_cloak;
      case "LOUIS_XIV": return R.drawable.skin_louis_xiv;
      case "GAKURAN": return R.drawable.skin_gakuran;
      case "CROWN": return R.drawable.skin_crown;
      case "DETECTIVE": return R.drawable.skin_detective;
      case "ELVIS": return R.drawable.skin_elvis;
      case "FREDDIE": return R.drawable.skin_freddie;
      case "MJ": return R.drawable.skin_mj;
      case "TOKKO": return R.drawable.skin_tokko;
      case "SANTA": return R.drawable.skin_santa;
      case "ELF": return R.drawable.skin_elf;
      case "PUMPKIN": return R.drawable.skin_pumpkin;
      case "HAKAMA": return R.drawable.skin_hakama;
      case "SILK_COAT": return R.drawable.skin_silk_coat;
      case "CAPE": return R.drawable.skin_cape;
      case "NINJA": return R.drawable.skin_ninja;
      case "GHOST": return R.drawable.skin_ghost;
      case "WHITE_TUX": return R.drawable.skin_white_tux;
      case "ASTRONAUT": return R.drawable.skin_astronaut;
      case "FARMER": return R.drawable.skin_farmer;
      case "BEEKEEPER": return R.drawable.skin_beekeeper;
      case "BUSINESS": return R.drawable.skin_business;
      case "KARATE": return R.drawable.skin_karate;
      case "REAPER": return R.drawable.skin_reaper;
      case "POLICE": return R.drawable.skin_police;
      case "SOLDIER": return R.drawable.skin_soldier;
      case "FIREFIGHTER": return R.drawable.skin_firefighter;
      case "ATTENDANT": return R.drawable.skin_attendant;
      case "AVIATOR": return R.drawable.skin_aviator;
      case "SPROUT": return R.drawable.skin_sprout;
      case "CHEF": return R.drawable.skin_chef;
      case "WADERS": return R.drawable.skin_waders;
      case "DIVER": return R.drawable.skin_diver;
      case "RESEARCHER": return R.drawable.skin_researcher;
      case "DOCTOR": return R.drawable.skin_doctor;
      case "GOWN_BLUE": return R.drawable.skin_gown_blue;
      case "RIBBON": return R.drawable.skin_ribbon;
      case "HANBOK_M": return R.drawable.skin_hanbok_m;
      case "HANBOK_F": return R.drawable.skin_hanbok_f;
      case "ORANGE_COAT": return R.drawable.skin_orange_coat;
      case "BLUE_SILK_COAT": return R.drawable.skin_blue_silk_coat;
      case "VARSITY": return R.drawable.skin_varsity;
      case "STEALTH": return R.drawable.skin_stealth;
      default: return 0;
    }
  }

  static boolean animates(PetEnvironment env) {
    return env != null && (env.action == PetEnvironment.Action.SHIVER
        || env.action == PetEnvironment.Action.SWEAT || env.background != PetEnvironment.Background.DEFAULT);
  }

  /** 성급 효과가 보이는 상태인가 (성체 · 스킨 착용 · 1~3성) */
  static boolean hasStarEffect(int level, String costume, int stars) {
    return stars > 0 && costume != null && costumeResource(costume) != 0
        && PetGrowth.stageFor(level) == PetGrowth.Stage.ADULT;
  }

  void weather(Canvas c, float left, float top, float width, float height, PetEnvironment env, int count) {
    if (env == null || env.background == PetEnvironment.Background.DEFAULT) return;
    boolean dry = env.background == PetEnvironment.Background.DESERT;
    float phase = (android.os.SystemClock.uptimeMillis() % 3200L) / 3200f;
    effect.setColor(dry ? 0xb5ae824a : 0xb56ca9bc);
    float r = Math.min(width, height) * .018f;
    for (int i = 0; i < count; i++) {
      float u = (i * .618f + (dry ? phase : 0)) % 1f;
      float v = (i * .382f + (dry ? 0 : phase)) % 1f;
      float x = left + u * width, y = top + (.08f + .84f * v) * height;
      if (dry) c.drawRoundRect(x, y, x + 4*r, y + r, r, r, effect);
      else c.drawOval(x, y, x + r, y + 2.4f*r, effect);
    }
  }

  void draw(Canvas c, float x, float y, float size, int level,
            String costume, PetEnvironment environment) {
    draw(c, x, y, size, level, costume, 0, environment);
  }

  /** @return 다음 프레임을 다시 그려야 하면 true (환경 효과·성급 효과 애니메이션) */
  boolean draw(Canvas c, float x, float y, float size, int level,
               String costume, int stars, PetEnvironment environment) {
    c.save();
    c.translate(x, y);
    float scale = size / 100f;
    PetGrowth.Stage stage = PetGrowth.stageFor(level);
    float height = STAGE_HEIGHTS[stage.ordinal()];
    // Keep the feet anchored as the sprite grows.
    c.translate(0, scale * 47 * (1 - height));
    c.scale(scale * height, scale * height);
    int outfit = stage == PetGrowth.Stage.ADULT ? costumeResource(costume) : 0;
    boolean effects = outfit != 0 && stars > 0;
    String rarity = Costumes.rarity(costume);
    long now = android.os.SystemClock.uptimeMillis();
    if (effects) starEffect(c, rarity, Math.min(3, stars), now, true);
    boolean cold = environment != null && environment.action == PetEnvironment.Action.SHIVER;
    if (cold) {
      c.save();
      c.rotate((float) Math.sin(now / 48.0) * 4f);
      effect.setColor(0xff6995b5);
      c.drawOval(-44, -10, -42, 2, effect);
      c.drawOval(42, -10, 44, 2, effect);
    }
    if (loadedOutfit != outfit) {
      dressed = outfit == 0 ? null : context.getDrawable(outfit);
      if (dressed != null && grayscaleCostume) {
        dressed = dressed.mutate();
        dressed.setColorFilter(grayscaleCostumeFilter());
      }
      loadedOutfit = outfit;
    }
    if (dressed == null) {
      Drawable figure = stages[stage.ordinal()];
      int halfWidth = Math.round(45f * figure.getIntrinsicWidth() / figure.getIntrinsicHeight());
      figure.setBounds(-halfWidth, -43, halfWidth, 47);
      if (flash > 0) {
        figure.setColorFilter(new android.graphics.PorterDuffColorFilter(alpha(0xffffff, flash),
            android.graphics.PorterDuff.Mode.SRC_ATOP));
      }
      figure.draw(c);
      if (flash > 0) figure.setColorFilter(null);
    } else {
      // 스킨 그림의 발끝(398px)을 기본 모습의 발끝(47)에 맞춘다.
      float w = dressed.getIntrinsicWidth() * SKIN_UNIT, h = dressed.getIntrinsicHeight() * SKIN_UNIT;
      float top = 47 - 398 * SKIN_UNIT;
      dressed.setBounds(Math.round(-w / 2), Math.round(top), Math.round(w / 2), Math.round(top + h));
      dressed.draw(c);
    }
    if (cold) c.restore();
    if (effects) starEffect(c, rarity, Math.min(3, stars), now, false);
    if (environment != null && environment.action == PetEnvironment.Action.COUGH) {
      effect.setColor(0xffe1e7e9);
      c.drawCircle(33, -8, 4, effect);
      c.drawCircle(42, -12, 6, effect);
    }
    if (environment != null
        && environment.action == PetEnvironment.Action.SWEAT) {
      float drift = (now % 1000L) / 1000f;
      c.translate(2f * drift, 20f * drift);
      effect.setColor(0xff357992);
      c.drawOval(26, -23, 32, -12, effect);
      effect.setColor(0xffc9f2fc);
      c.drawOval(27, -21, 29, -16, effect);
    }
    c.restore();
    return effects || animates(environment);
  }

  // ---------------------------------------------------------------------------------------------
  // 성급 효과. 도형 단위 좌표: 발끝 y=47, 머리 위 y≈-52, 몸 중심 (0, 0).
  //   R   : 옅은 파란 고리와 빛줄기        1★ 고리 · 2★ 고리+빛줄기 · 3★ 이중 고리+빛줄기+반짝임
  //   SR  : 금빛 입자와 띠                 1★ 입자 · 2★ 입자+띠 · 3★ 입자+교차 띠 2개+후광
  //   SSR : 별·초승달·궤도                1★ 반짝이는 별 · 2★ 별+초승달 · 3★ 별+초승달+궤도 2개
  // ---------------------------------------------------------------------------------------------

  private void starEffect(Canvas c, String rarity, int stars, long now, boolean back) {
    if (Costumes.SSR.equals(rarity)) ssr(c, stars, now, back);
    else if (Costumes.SR.equals(rarity)) sr(c, stars, now, back);
    else r(c, stars, now, back);
  }

  private static float wave(long now, long period, float offset) {
    return (float) (.5 + .5 * Math.sin(2 * Math.PI * ((now % period) / (double) period + offset)));
  }

  private static int alpha(int rgb, float a) {
    return (Math.max(0, Math.min(255, Math.round(a * 255))) << 24) | (rgb & 0xffffff);
  }

  private void r(Canvas c, int stars, long now, boolean back) {
    final int blue = 0x9fd8ff, deep = 0x5fb4f0;
    fx.setShader(null);
    if (back) {
      if (stars >= 2) {
        // 빛줄기: 고리에서 위로 올라가는 옅은 기둥
        int beams = stars >= 3 ? 5 : 3;
        for (int i = 0; i < beams; i++) {
          float bx = (i - (beams - 1) / 2f) * (stars >= 3 ? 17 : 24);
          float a = .3f + .4f * wave(now, 1600, i * .27f);
          fx.setStyle(Paint.Style.FILL);
          fx.setShader(new android.graphics.LinearGradient(0, 40, 0, -40,
              alpha(blue, a), alpha(blue, 0), Shader.TileMode.CLAMP));
          c.drawRoundRect(bx - 4, -40, bx + 4, 40, 4, 4, fx);
          fx.setShader(null);
        }
      }
      fx.setStyle(Paint.Style.STROKE);
      fx.setStrokeWidth(3f);
      fx.setColor(alpha(blue, .55f + .35f * wave(now, 1400, 0)));
      c.drawOval(-42, 33, 42, 47, fx);
      if (stars >= 3) {
        float grow = (now % 1800L) / 1800f;
        fx.setStrokeWidth(2f);
        fx.setColor(alpha(deep, .7f * (1 - grow)));
        c.drawOval(-42 - 14 * grow, 33 - 3 * grow, 42 + 14 * grow, 47 + 3 * grow, fx);
      }
      fx.setStyle(Paint.Style.FILL);
    } else {
      // 앞쪽 고리 절반은 발 앞을 지나간다
      fx.setStyle(Paint.Style.STROKE);
      fx.setStrokeWidth(3f);
      fx.setColor(alpha(blue, .45f + .35f * wave(now, 1400, 0)));
      oval.set(-42, 33, 42, 47);
      c.drawArc(oval, 10, 160, false, fx);
      fx.setStyle(Paint.Style.FILL);
      if (stars >= 3) {
        for (int i = 0; i < 6; i++) {
          float t = ((now + i * 420L) % 2500L) / 2500f;
          float sx = (float) Math.sin(i * 2.4) * 38, sy = 40 - 86 * t;
          sparkle(c, sx, sy, 3.5f * (1 - t) + 1, alpha(0xffffff, (1 - t) * .9f), alpha(blue, (1 - t)));
        }
      }
    }
  }

  private void sr(Canvas c, int stars, long now, boolean back) {
    final int gold = 0xffc94a, light = 0xfff1b8;
    fx.setShader(null);
    if (back && stars >= 3) {
      float pulse = .55f + .25f * wave(now, 2000, 0);
      fx.setShader(new RadialGradient(0, -6, 62, alpha(gold, .45f * pulse), alpha(gold, 0), Shader.TileMode.CLAMP));
      c.drawCircle(0, -6, 62, fx);
      fx.setShader(null);
    }
    if (stars >= 2) {
      float spin = (now % 3000L) / 3000f * 360f;
      band(c, 14, 50, 11, stars >= 3 ? -14 : 0, spin, gold, light, back);
      if (stars >= 3) band(c, -2, 46, 10, 16, -spin * 1.2f, gold, light, back);
    }
    if (!back) {
      int n = stars >= 3 ? 18 : stars == 2 ? 12 : 8;
      fx.setStyle(Paint.Style.FILL);
      for (int i = 0; i < n; i++) {
        float t = ((now + i * (3000L / n)) % 3000L) / 3000f;
        float px = (float) Math.sin(i * 1.7 + t * 3) * (24 + (i % 4) * 7);
        float py = 42 - 96 * t;
        float a = t < .15f ? t / .15f : (1 - t);
        float pr = 2f + (i % 3) * .8f;
        fx.setColor(alpha(0xd99a00, a * .55f));
        c.drawCircle(px, py, pr + 1.2f, fx);
        fx.setColor(alpha(i % 3 == 0 ? light : gold, a));
        c.drawCircle(px, py, pr, fx);
      }
    }
  }

  /** 기울어진 금빛 띠. 뒤쪽 절반은 몸 뒤, 앞쪽 절반은 몸 앞에 그린다. */
  private void band(Canvas c, float cy, float rx, float ry, float tilt, float spin, int gold, int light, boolean back) {
    c.save();
    c.rotate(tilt, 0, cy);
    oval.set(-rx, cy - ry, rx, cy + ry);
    fx.setStyle(Paint.Style.STROKE);
    fx.setStrokeCap(Paint.Cap.ROUND);
    fx.setStrokeWidth(back ? 3f : 4f);
    fx.setColor(alpha(gold, back ? .55f : .9f));
    c.drawArc(oval, back ? 180 : 0, 180, false, fx);
    // 띠를 따라 도는 반짝임
    float a = (spin % 360 + 360) % 360;
    boolean front = a < 180;
    if (front != back) {
      fx.setStrokeWidth(5f);
      fx.setColor(alpha(light, .95f));
      c.drawArc(oval, a - 12, 24, false, fx);
    }
    fx.setStyle(Paint.Style.FILL);
    c.restore();
  }

  private void ssr(Canvas c, int stars, long now, boolean back) {
    final int violet = 0xb48cff, gold = 0xffd75e, white = 0xffffff, pink = 0xff9ad5;
    fx.setShader(null);
    if (back) {
      float pulse = .5f + .3f * wave(now, 2400, 0);
      fx.setShader(new RadialGradient(0, -10, 66, new int[] {alpha(violet, .42f * pulse),
          alpha(pink, .2f * pulse), alpha(violet, 0)}, new float[] {0, .6f, 1}, Shader.TileMode.CLAMP));
      c.drawCircle(0, -10, 66, fx);
      fx.setShader(null);
      if (stars >= 2) crescent(c, 34, -46, 13, alpha(gold, .95f), now);
    }
    if (stars >= 3) {
      orbit(c, 0, -2, 56, 15, -18, now, 2600, violet, gold, back);
      orbit(c, 0, -2, 52, 13, 22, now + 900, 3400, violet, white, back);
    }
    if (!back) {
      int n = stars >= 3 ? 9 : stars == 2 ? 7 : 5;
      for (int i = 0; i < n; i++) {
        double ang = i * 2 * Math.PI / n + .3;
        float rad = 46 + (i % 2) * 8;
        float sx = (float) Math.cos(ang) * rad, sy = -6 + (float) Math.sin(ang) * rad * .9f;
        float tw = wave(now, 1300 + i * 90, i * .21f);
        star(c, sx, sy, 2.5f + 3.5f * tw, alpha(i % 2 == 0 ? gold : white, .45f + .55f * tw));
      }
    }
  }

  private void orbit(Canvas c, float cx, float cy, float rx, float ry, float tilt, long now, long period,
                     int ring, int dot, boolean back) {
    c.save();
    c.rotate(tilt, cx, cy);
    oval.set(cx - rx, cy - ry, cx + rx, cy + ry);
    fx.setStyle(Paint.Style.STROKE);
    fx.setStrokeWidth(1.8f);
    fx.setColor(alpha(ring, back ? .45f : .8f));
    c.drawArc(oval, back ? 180 : 0, 180, false, fx);
    fx.setStyle(Paint.Style.FILL);
    for (int k = 0; k < 2; k++) {
      double a = 2 * Math.PI * (((now % period) / (double) period) + k * .5);
      boolean front = Math.sin(a) > 0;
      if (front == back) continue;
      float px = cx + (float) Math.cos(a) * rx, py = cy + (float) Math.sin(a) * ry;
      star(c, px, py, 4.2f, alpha(dot, 1f));
    }
    c.restore();
  }

  private void crescent(Canvas c, float cx, float cy, float r, int color, long now) {
    c.save();
    c.rotate(-20 + 6 * wave(now, 3000, 0), cx, cy);
    path.reset();
    path.addCircle(cx, cy, r, Path.Direction.CW);
    Path cut = new Path();
    cut.addCircle(cx + r * .45f, cy - r * .25f, r * .85f, Path.Direction.CW);
    path.op(cut, Path.Op.DIFFERENCE);
    fx.setStyle(Paint.Style.FILL);
    fx.setColor(color);
    c.drawPath(path, fx);
    c.restore();
  }

  private void star(Canvas c, float cx, float cy, float r, int color) {
    path.reset();
    for (int i = 0; i < 10; i++) {
      double a = -Math.PI / 2 + i * Math.PI / 5;
      float rr = i % 2 == 0 ? r : r * .45f;
      float px = cx + (float) Math.cos(a) * rr, py = cy + (float) Math.sin(a) * rr;
      if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
    }
    path.close();
    fx.setStyle(Paint.Style.FILL);
    fx.setColor(color);
    c.drawPath(path, fx);
  }

  private void sparkle(Canvas c, float cx, float cy, float r, int core, int glow) {
    fx.setStyle(Paint.Style.FILL);
    fx.setColor(glow);
    path.reset();
    path.moveTo(cx, cy - r * 2);
    path.lineTo(cx + r * .4f, cy - r * .4f);
    path.lineTo(cx + r * 2, cy);
    path.lineTo(cx + r * .4f, cy + r * .4f);
    path.lineTo(cx, cy + r * 2);
    path.lineTo(cx - r * .4f, cy + r * .4f);
    path.lineTo(cx - r * 2, cy);
    path.lineTo(cx - r * .4f, cy - r * .4f);
    path.close();
    c.drawPath(path, fx);
    fx.setColor(core);
    c.drawCircle(cx, cy, r * .45f, fx);
  }
}
