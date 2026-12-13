package com.opensrc.cet;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * 진화 컷신 (계약 r6.2 §11): 이전 단계 모습이 빛나며 깜빡이다가 빛이 터지고, 새 단계 모습이 커지며 나타난다.
 * 앱의 성장 단계 그림(알·새끼·해츨링·성체)을 그대로 쓴다.
 */
final class EvolutionView extends View {
  static final int BACKGROUND_COLOR = 0xff2b2346;
  private static final long DURATION_MS = 3400;
  private final PetArt art;
  private final int fromLevel, toLevel;
  private final String costume;
  private final int stars;
  private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
  private long startedAt;
  private Runnable onComplete;

  EvolutionView(Context c, int fromLevel, int toLevel, String costume, int stars, Runnable onComplete) {
    super(c);
    art = new PetArt(c);
    this.fromLevel = fromLevel;
    this.toLevel = toLevel;
    this.costume = costume;
    this.stars = stars;
    this.onComplete = onComplete;
    setContentDescription("진화 장면");
  }

  @Override protected void onDraw(Canvas c) {
    if (startedAt == 0) startedAt = SystemClock.uptimeMillis();
    float t = Math.min(1f, (SystemClock.uptimeMillis() - startedAt) / (float) DURATION_MS);
    float w = getWidth(), h = getHeight(), cx = w / 2, feet = h * .80f, size = h * .78f;
    p.setShader(null);
    c.drawColor(BACKGROUND_COLOR);
    // 은은한 배경 빛
    float glow = t < .45f ? t / .45f : t < .6f ? 1 : 1 - (t - .6f) * 1.2f;
    p.setShader(new RadialGradient(cx, feet - size * .45f, h * .7f,
        (Math.round(200 * glow) << 24) | 0xfff3b0, 0x00fff3b0, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, h, p);
    p.setShader(null);
    if (t < .47f) {
      // 이전 모습: 점점 빨라지는 깜빡임과 흔들림
      float k = t / .47f;
      float blink = (float) (.5 + .5 * Math.sin(k * k * 40));
      art.setFlash(Math.min(1f, k * 1.2f) * blink);
      c.save();
      c.rotate((float) Math.sin(k * 60) * 3f * k, cx, feet);
      art.draw(c, cx, feet - size * .47f, size, fromLevel, null, 0, null);
      c.restore();
    } else if (t < .6f) {
      // 빛 폭발
      float k = (t - .47f) / .13f;
      p.setColor(0xffffffff);
      p.setAlpha(Math.round(255 * (1 - k * .4f)));
      c.drawCircle(cx, feet - size * .45f, size * (.2f + .9f * k), p);
      p.setStrokeWidth(h * .012f);
      for (int i = 0; i < 12; i++) {
        double a = i * Math.PI / 6;
        float r0 = size * (.25f + .5f * k), r1 = r0 + size * .25f;
        c.drawLine(cx + (float) Math.cos(a) * r0, feet - size * .45f + (float) Math.sin(a) * r0,
            cx + (float) Math.cos(a) * r1, feet - size * .45f + (float) Math.sin(a) * r1, p);
      }
      p.setAlpha(255);
    } else {
      // 새 모습: 흰 빛이 걷히며 커진다
      float k = Math.min(1f, (t - .6f) / .3f);
      float grow = .55f + .45f * (1 - (1 - k) * (1 - k)) + .06f * (float) Math.sin(k * Math.PI);
      art.setFlash(1 - k);
      c.save();
      c.scale(grow, grow, cx, feet);
      art.draw(c, cx, feet - size * .47f, size, toLevel, costume, stars, null);
      c.restore();
      art.setFlash(0);
      p.setColor(0xffffe9a8);
      for (int i = 0; i < 10; i++) {
        float u = ((i * 97) % 100) / 100f;
        float rise = (k + u) % 1f;
        p.setAlpha(Math.round(255 * (1 - rise)));
        float spread = ((i * 37) % 100) / 100f;
        c.drawCircle(cx + (spread - .5f) * size * 1.2f, feet - rise * size, h * .012f, p);
      }
      p.setAlpha(255);
    }
    art.setFlash(0);
    if (t >= 1f && onComplete != null) {
      post(onComplete);
      onComplete = null;
    }
    if (t < 1f || PetArt.hasStarEffect(toLevel, costume, stars)) postInvalidateOnAnimation();
  }
}
