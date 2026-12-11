package com.opensrc.cet;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.Button;

/** Raised button surfaces with a pressed state across the app's action controls. */
public final class ActionButtonStyle {
  public enum Tone {
    PRIMARY(0xffbf2d5e, 0xffa91d4d, 0xff971742, 0xff781334),
    HEADER(0xffbf3865, 0xffa52351, 0xffd76d92, 0xff721230),
    OUTLINE(0xffffffff, 0xfffff2f7, 0xffdec1ce, 0xffcda8b9),
    ROSE(0xfffff5f9, 0xfff4dce8, 0xffd7a3b7, 0xffbf8da2),
    LAVENDER(0xfffaf6ff, 0xffeee4f8, 0xffdac7e6, 0xffc4afd5),
    DARK(0xff694559, 0xff503446, 0xff795269, 0xff301c2a);

    final int top, bottom, border, base;

    Tone(int top, int bottom, int border, int base) {
      this.top = top;
      this.bottom = bottom;
      this.border = border;
      this.base = base;
    }
  }

  private static final int PRESSED = android.R.attr.state_pressed;
  private static final int ENABLED = android.R.attr.state_enabled;
  private static final int SELECTED = android.R.attr.state_selected;
  private static final int[] DEFAULT = new int[0];

  private ActionButtonStyle() {}

  public static void apply(View view, Tone tone, float radiusDp) {
    view.setBackground(create(view.getContext(), tone, radiusDp, false));
  }

  public static void applySelection(View view, float radiusDp) {
    view.setBackground(create(view.getContext(), Tone.OUTLINE, radiusDp, true));
  }

  private static Drawable create(Context context, Tone tone, float radiusDp, boolean selectable) {
    float density = context.getResources().getDisplayMetrics().density;
    int depth = Math.max(2, Math.round(3 * density));
    int edge = Math.max(1, Math.round(density));
    float radius = radiusDp * density;
    StateListDrawable states = new StateListDrawable();
    if (selectable) {
      states.addState(new int[] {SELECTED, -ENABLED}, face(Tone.PRIMARY, radius, edge));
      states.addState(new int[] {SELECTED, PRESSED}, surface(Tone.PRIMARY, radius, depth, edge, true));
      states.addState(new int[] {SELECTED}, surface(Tone.PRIMARY, radius, depth, edge, false));
    }
    states.addState(new int[] {-ENABLED}, face(tone, radius, edge));
    states.addState(new int[] {PRESSED}, surface(tone, radius, depth, edge, true));
    states.addState(DEFAULT, surface(tone, radius, depth, edge, false));

    int rippleColor = tone == Tone.PRIMARY || tone == Tone.HEADER || tone == Tone.DARK
        ? 0x33ffffff : 0x26b92454;
    ColorStateList ripple = selectable
        ? new ColorStateList(new int[][] {new int[] {SELECTED}, DEFAULT}, new int[] {0x33ffffff, rippleColor})
        : ColorStateList.valueOf(rippleColor);
    return new RippleDrawable(ripple, states, null);
  }

  private static Drawable surface(Tone tone, float radius, int depth, int edge, boolean pressed) {
    GradientDrawable base = new GradientDrawable();
    base.setColor(tone.base);
    base.setCornerRadius(radius);
    LayerDrawable layers = new LayerDrawable(new Drawable[] {base, face(tone, radius, edge)});
    layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
    layers.setLayerInset(0, 0, depth, 0, 0);
    layers.setLayerInset(1, 0, pressed ? depth : 0, 0, pressed ? 0 : depth);
    // Keep the button's text, icon padding and hit area fixed while the surface moves.
    layers.setPadding(0, 0, 0, 0);
    return layers;
  }

  private static GradientDrawable face(Tone tone, float radius, int edge) {
    GradientDrawable face = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        new int[] {tone.top, tone.bottom});
    face.setCornerRadius(radius);
    face.setStroke(edge, tone.border);
    return face;
  }

  static AlertDialog show(AlertDialog dialog) {
    dialog.show();
    styleDialogButton(dialog.getButton(AlertDialog.BUTTON_POSITIVE), Tone.PRIMARY);
    styleDialogButton(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), Tone.OUTLINE);
    styleDialogButton(dialog.getButton(AlertDialog.BUTTON_NEUTRAL), Tone.OUTLINE);
    return dialog;
  }

  private static void styleDialogButton(Button button, Tone tone) {
    if (button == null || button.getVisibility() != View.VISIBLE) return;
    button.setTextColor(tone == Tone.PRIMARY ? Color.WHITE : button.getContext().getColor(R.color.cbnu_primary));
    button.setBackgroundTintList(null);
    button.setStateListAnimator(null);
    apply(button, tone, 12);
  }
}
