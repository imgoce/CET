package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

import com.opensrc.cet.pet.PetEnvironment;
import com.opensrc.cet.pet.PetGrowth;

/** The map and detail pages use the same mascot, outfits and environmental effects. */
final class PetArt {
  private final Drawable mascot;
  private final Paint effect = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Context context;
  private int loadedOutfit;
  private Drawable dressed;

  PetArt(Context context) {
    mascot = context.getDrawable(R.drawable.uwang_base);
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

  void draw(Canvas c, float x, float y, float size, int level,
            String costume, PetEnvironment environment) {
    c.save();
    c.translate(x, y);
    float scale = size / 100f;
    float growth = 0.88f + 0.04f * PetGrowth.stageFor(level).ordinal();
    c.scale(scale * growth, scale * growth);
    boolean cold = environment != null && environment.action == PetEnvironment.Action.SHIVER;
    if (cold) {
      c.rotate(-5);
      effect.setColor(0xff6995b5);
      c.drawOval(-44, -10, -42, 2, effect);
      c.drawOval(42, -10, 44, 2, effect);
    }
    int outfit = costumeResource(costume);
    if (loadedOutfit != outfit) {
      dressed = outfit == 0 ? null : context.getDrawable(outfit);
      loadedOutfit = outfit;
    }
    Drawable figure = dressed == null ? mascot : dressed;
    int halfWidth = Math.round(45f * figure.getIntrinsicWidth() / figure.getIntrinsicHeight());
    figure.setBounds(-halfWidth, -43, halfWidth, 47);
    figure.draw(c);
    if (environment != null && environment.action == PetEnvironment.Action.SWEAT) {
      effect.setColor(0xff357992);
      c.drawOval(26, -23, 32, -12, effect);
      effect.setColor(0xffc9f2fc);
      c.drawOval(27, -21, 29, -16, effect);
    }
    c.restore();
  }
}
