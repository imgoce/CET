package com.opensrc.cet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Draws the capsule animation around the result supplied by the existing gacha flow. */
final class CapsuleMachineView extends View {
  static final long MIX_MS = 980;
  static final long REVEAL_MS = 800;
  private static final float WIDTH = 560;
  private static final float HEIGHT = 850;
  private static final float CAPSULE_SIZE = 116;

  private final Bitmap machine;
  private final Bitmap capsule;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
  private final RectF cabinet = new RectF(0, 0, WIDTH, HEIGHT);
  private final RectF capsuleBounds = new RectF();
  private final Path glass = new Path();
  private long startedAt;
  private long dispensedAt;

  CapsuleMachineView(Context context) {
    super(context);
    machine = BitmapFactory.decodeResource(getResources(), R.drawable.gacha_machine);
    capsule = BitmapFactory.decodeResource(getResources(), R.drawable.gacha_capsule);
    glass.moveTo(127, 192);
    glass.cubicTo(63, 230, 45, 309, 48, 371);
    glass.cubicTo(50, 437, 77, 487, 116, 522);
    glass.lineTo(442, 522);
    glass.cubicTo(483, 482, 507, 428, 511, 365);
    glass.cubicTo(514, 302, 485, 227, 434, 192);
    glass.close();
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  void showDraw(long startedAt, long dispensedAt) {
    this.startedAt = startedAt;
    this.dispensedAt = dispensedAt;
    invalidate();
  }

  @Override protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    float scale = Math.min(getWidth() / WIDTH, getHeight() / HEIGHT);
    canvas.save();
    canvas.translate((getWidth() - scale * WIDTH) / 2, (getHeight() - scale * HEIGHT) / 2);
    canvas.scale(scale, scale);
    canvas.drawBitmap(machine, null, cabinet, paint);

    long now = SystemClock.uptimeMillis();
    if (dispensedAt != 0) {
      long elapsed = now - dispensedAt;
      drawCapsule(canvas, elapsed);
      if (elapsed < REVEAL_MS) postInvalidateOnAnimation();
    } else if (startedAt != 0) {
      double phase = (now - startedAt) / 72.0;
      canvas.save();
      canvas.clipPath(glass);
      canvas.translate(10 * (float) Math.sin(phase), 8 * (float) Math.cos(phase * 1.4));
      canvas.scale(1.12f, 1.12f, WIDTH / 2, 390);
      canvas.drawBitmap(machine, null, cabinet, paint);
      canvas.restore();
      postInvalidateOnAnimation();
    }
    canvas.restore();
  }

  private void drawCapsule(Canvas canvas, long elapsed) {
    float drop = Math.min(1f, elapsed / 430f);
    float open = Math.max(0f, Math.min(1f, (elapsed - 500) / 275f));
    float y = 590 + 97 * drop * drop;
    canvas.save();
    canvas.clipRect(181, 620, 375, 801);
    if (open == 0f) {
      drawCapsuleHalf(canvas, y, 0f, CAPSULE_SIZE);
    } else {
      drawCapsuleHalf(canvas, y, 55f, CAPSULE_SIZE);
      drawCapsuleHalf(canvas, y - 29 * open, 0f, 55f);
    }
    canvas.restore();
  }

  private void drawCapsuleHalf(Canvas canvas, float y, float start, float end) {
    canvas.save();
    canvas.clipRect(221, y + start, 221 + CAPSULE_SIZE, y + end);
    capsuleBounds.set(221, y, 221 + CAPSULE_SIZE, y + CAPSULE_SIZE);
    canvas.drawBitmap(capsule, null, capsuleBounds, paint);
    canvas.restore();
  }
}
