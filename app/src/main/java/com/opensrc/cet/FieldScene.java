package com.opensrc.cet;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.opensrc.cet.pet.PetEnvironment;

final class FieldScene extends View {
  final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  final PetArt mascot;
  final int level;
  final String costume;
  final PetEnvironment env;

  FieldScene(Context c, int l, String skin, PetEnvironment env) {
    super(c);
    mascot = new PetArt(c);
    level = l;
    costume = skin;
    this.env = env;
    setContentDescription("우왕이와 선택 지점의 환경");
  }

  protected void onDraw(Canvas c) {
    float w = getWidth(), h = getHeight();
    int bg = 0xffffe9ef, ground = 0xffedc9d6;
    if (env != null && env.background == PetEnvironment.Background.DESERT) {
      bg = 0xfff5e8c8;
      ground = 0xffdac594;
    }
    if (env != null && env.background == PetEnvironment.Background.DROPLETS) {
      bg = 0xffd9ece7;
      ground = 0xffb4d6ce;
    }
    p.setColor(bg);
    c.drawRoundRect(0, 0, w, h, 28, 28, p);
    c.save();
    Path clip = new Path();
    clip.addRoundRect(0, 0, w, h, 28, 28, Path.Direction.CW);
    c.clipPath(clip);
    p.setColor(0xfff8f4cf);
    c.drawCircle(w * .76f, h * .25f, h * .13f, p);
    p.setColor(ground);
    c.drawOval(-w * .2f, h * .63f, w * .9f, h * 1.48f, p);
    c.drawOval(w * .45f, h * .69f, w * 1.25f, h * 1.34f, p);
    p.setColor(0xffab8e99);
    p.setStrokeWidth(h * .009f);
    for (int i = 0; i < 9; i++) {
      float x = w * (.08f + i * .108f), y = h * (i % 2 == 0 ? .81f : .89f);
      c.drawLine(x, y, x - h * .02f, y - h * .024f, p);
      c.drawLine(x, y, x + h * .018f, y - h * .032f, p);
    }
    if (env != null && env.background == PetEnvironment.Background.DROPLETS) {
      for (int i = 0; i < 12; i++)
        {
          float dx = w * ((i % 6 + .4f) / 6), dy = h * (i < 6 ? .18f : .37f);
          p.setColor(0xff88bcb6);
          c.drawOval(dx - 2, dy - 5, dx + 2, dy + 5, p);
        }
    }
    mascot.draw(c, w * .50f, h * .55f, h * .90f, level, costume, env);
    c.restore();
  }
}
