package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

import com.opensrc.cet.pet.PetEnvironment;
import com.opensrc.cet.pet.PetGrowth;

/** The map and detail pages use the same mascot, outfits and environmental effects. */
final class PetArt {
  private static final float[] STAGE_HEIGHTS = {.62f, .76f, .90f, 1f};
  private final Drawable[] stages;
  private final Paint effect = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Context context;
  private int loadedOutfit;
  private Drawable dressed;

  PetArt(Context context) {
    stages = new Drawable[] {
        context.getDrawable(R.drawable.uwang_egg),
        context.getDrawable(R.drawable.uwang_child),
        context.getDrawable(R.drawable.uwang_teen),
        context.getDrawable(R.drawable.uwang_base)
    };
    this.context = context;
  }

  static int costumeResource(String code) {
    if (code == null) return 0;
    switch (code) {
      case "SPROUT": return R.drawable.wear_safety;
      case "DETECTIVE": return R.drawable.wear_detective;
      case "CHEF": return R.drawable.wear_chef;
      case "STEALTH": return R.drawable.wear_stealth;
      case "GHOST": return R.drawable.wear_ghost;
      case "WADERS": return R.drawable.wear_waders;
      case "DIVER": return R.drawable.wear_diver;
      case "BAT": return R.drawable.wear_bat;
      case "SUPER": return R.drawable.wear_super;
      case "STAR": return R.drawable.wear_armor;
      case "CAPTAIN": return R.drawable.wear_captain;
      case "GOWN_BLUE": return R.drawable.wear_gown_blue;
      case "RIBBON": return R.drawable.wear_gown_gold;
      case "CAPE": return R.drawable.wear_cape;
      case "NINJA": return R.drawable.wear_ninja;
      case "HAKAMA": return R.drawable.wear_hakama;
      case "HANBOK_M": return R.drawable.wear_hanbok_m;
      case "HANBOK_F": return R.drawable.wear_hanbok_f;
      case "CROWN": return R.drawable.wear_royal;
      case "RESEARCHER": return R.drawable.wear_researcher;
      case "DOCTOR": return R.drawable.wear_doctor;
      default: return 0;
    }
  }

  static boolean animates(PetEnvironment env) {
    return env != null && (env.action == PetEnvironment.Action.SHIVER
        || env.action == PetEnvironment.Action.SWEAT || env.background != PetEnvironment.Background.DEFAULT);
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
    c.save();
    c.translate(x, y);
    float scale = size / 100f;
    PetGrowth.Stage stage = PetGrowth.stageFor(level);
    float height = STAGE_HEIGHTS[stage.ordinal()];
    // Keep the feet anchored as the sprite grows.
    c.translate(0, scale * 47 * (1 - height));
    c.scale(scale * height, scale * height);
    boolean cold = environment != null && environment.action == PetEnvironment.Action.SHIVER;
    if (cold) {
      c.rotate((float) Math.sin(android.os.SystemClock.uptimeMillis() / 48.0) * 4f);
      effect.setColor(0xff6995b5);
      c.drawOval(-44, -10, -42, 2, effect);
      c.drawOval(42, -10, 44, 2, effect);
    }
    int outfit = stage == PetGrowth.Stage.ADULT ? costumeResource(costume) : 0;
    if (loadedOutfit != outfit) {
      dressed = outfit == 0 ? null : context.getDrawable(outfit);
      loadedOutfit = outfit;
    }
    Drawable figure = dressed == null ? stages[stage.ordinal()] : dressed;
    int halfWidth = Math.round(45f * figure.getIntrinsicWidth() / figure.getIntrinsicHeight());
    figure.setBounds(-halfWidth, -43, halfWidth, 47);
    figure.draw(c);
    if (environment != null && environment.action == PetEnvironment.Action.COUGH) {
      effect.setColor(0xffe1e7e9);
      c.drawCircle(33, -8, 4, effect);
      c.drawCircle(42, -12, 6, effect);
    }
    if (environment != null
        && environment.action == PetEnvironment.Action.SWEAT) {
      float drift = (android.os.SystemClock.uptimeMillis() % 1000L) / 1000f;
      c.translate(2f * drift, 20f * drift);
      effect.setColor(0xff357992);
      c.drawOval(26, -23, 32, -12, effect);
      effect.setColor(0xffc9f2fc);
      c.drawOval(27, -21, 29, -16, effect);
    }
    c.restore();
  }
}
