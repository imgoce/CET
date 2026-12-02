package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import com.opensrc.cet.data.Costumes;
import com.opensrc.cet.pet.PetEnvironment;
import com.opensrc.cet.pet.PetGrowth;

/** The map and detail pages use the same mascot, head anchor and effect layers. */
final class PetArt {
  private final Drawable mascot;
  private final Paint effect = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Drawable[] headwear;

  PetArt(Context context) {
    mascot = context.getDrawable(R.drawable.uwang_base);
    headwear = new Drawable[Costumes.ALL.size()];
    for (int i = 0; i < headwear.length; i++) {
      int id = costumeResource(Costumes.ALL.get(i));
      if (id != 0) headwear[i] = context.getDrawable(id);
    }
  }

  static int costumeResource(String code) {
    if (code == null) return 0;
    switch (code) {
      case Costumes.SPROUT: return R.drawable.costume_sprout;
      case Costumes.RIBBON: return R.drawable.costume_ribbon;
      case Costumes.STAR: return R.drawable.costume_star;
      case Costumes.CROWN: return R.drawable.costume_crown;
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
    // Keep the original aspect ratio, including the transparent margin.
    int halfWidth = Math.round(45f * mascot.getIntrinsicWidth() / mascot.getIntrinsicHeight());
    mascot.setBounds(-halfWidth, -43, halfWidth, 47);
    mascot.draw(c);

    int index = Costumes.ALL.indexOf(costume);
    if (index >= 0 && headwear[index] != null) {
      Drawable accessory = headwear[index];
      int halfAccessoryWidth = Math.round(12f * accessory.getIntrinsicWidth() / accessory.getIntrinsicHeight());
      accessory.setBounds(-halfAccessoryWidth, -56, halfAccessoryWidth, -32);
      accessory.draw(c);
    }
    if (environment != null && environment.action == PetEnvironment.Action.SWEAT) {
      effect.setColor(0xff357992);
      c.drawOval(26, -23, 32, -12, effect);
      effect.setColor(0xffc9f2fc);
      c.drawOval(27, -21, 29, -16, effect);
    }
    c.restore();
  }
}
