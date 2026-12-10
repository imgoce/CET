package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

final class SkinPreviewView extends View {
  private final PetArt art;
  private final String costume;
  private int stars;

  SkinPreviewView(Context context, String costume, boolean unowned) {
    super(context);
    this.costume = costume;
    art = new PetArt(context, unowned);
  }

  void setStars(int stars) {
    this.stars = stars;
    invalidate();
  }

  @Override protected void onDraw(Canvas canvas) {
    float size = Math.min(getHeight() * .78f, getWidth() * .62f);
    if (art.draw(canvas, getWidth() * .5f, getHeight() * .49f, size, 16, costume, stars, null)) {
      postInvalidateOnAnimation();
    }
  }
}
