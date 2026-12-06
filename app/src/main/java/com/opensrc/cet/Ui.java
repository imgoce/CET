package com.opensrc.cet;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

class Ui extends Activity {
  int ink, primary, paper, muted, lineColor, errorColor;
  static final int WHITE = android.graphics.Color.WHITE;

  @Override protected void onCreate(android.os.Bundle state) {
    super.onCreate(state);
    ink = getColor(R.color.cbnu_ink);
    primary = getColor(R.color.cbnu_primary);
    paper = getColor(R.color.cbnu_paper);
    muted = getColor(R.color.cbnu_muted);
    lineColor = getColor(R.color.cbnu_line);
    errorColor = getColor(R.color.cbnu_error);
  }

  int dp(float value) {
    return Math.round(getResources().getDisplayMetrics().density * value);
  }

  GradientDrawable shape(int color, float radius, boolean border) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    if (border) d.setStroke(dp(1), lineColor);
    return d;
  }

  void pad(View v, int x, int y) {
    v.setPadding(dp(x), dp(y), dp(x), dp(y));
  }

  LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  void add(LinearLayout group, View view) {
    group.addView(view, new LinearLayout.LayoutParams(-1, -2));
  }

  void weighted(LinearLayout group, View view) {
    group.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
  }

  void gap(LinearLayout group, int size) {
    View v = new View(this);
    group.addView(
        v,
        group.getOrientation() == LinearLayout.VERTICAL ? 1 : dp(size),
        group.getOrientation() == LinearLayout.VERTICAL ? dp(size) : 1);
  }

  TextView txt(String s, int sp, int color, boolean bold) {
    TextView v = new TextView(this);
    v.setText(s);
    v.setTextColor(color);
    v.setTextSize(sp);
    v.setIncludeFontPadding(false);
    v.setGravity(Gravity.CENTER_VERTICAL);
    v.setTypeface(
        Typeface.create(
            bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
    return v;
  }

  void copy(LinearLayout p, String s) {
    TextView v = txt(s, 14, muted, false);
    v.setLineSpacing(dp(2), 1);
    add(p, v);
  }

  void heading(LinearLayout p, String s) {
    gap(p, 14);
    add(p, txt(s, 18, ink, true));
    gap(p, 7);
  }

  void eyebrow(LinearLayout p, String s) {
    TextView v = txt(s, 11, primary, true);
    v.setLetterSpacing(.10f);
    add(p, v);
  }

  LinearLayout card(LinearLayout parent) {
    LinearLayout c = column();
    c.setBackground(shape(WHITE, 18, true));
    pad(c, 15, 13);
    add(parent, c);
    return c;
  }

  TextView button(String label, boolean filled, Runnable click) {
    TextView v = txt(label, 15, filled ? WHITE : primary, true);
    v.setGravity(Gravity.CENTER);
    pad(v, 12, 7);
    v.setMinHeight(dp(48));
    v.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(getColor(R.color.cbnu_ripple)),
            shape(filled ? primary : WHITE, 14, !filled),
            null));
    v.setFocusable(true);
    v.setOnClickListener(x -> click.run());
    return v;
  }

  void inactive(TextView b) {
    b.setEnabled(false);
    b.setAlpha(.52f);
  }

  TextView smallTag(LinearLayout p, String s) {
    TextView v = txt(s, 12, primary, true);
    pad(v, 10, 6);
    v.setBackground(shape(paper, 16, true));
    p.addView(v, new LinearLayout.LayoutParams(-2, -2));
    return v;
  }

  ProgressBar bar(LinearLayout p, int current, int max) {
    ProgressBar v = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    v.setMax(Math.max(1, max));
    v.setProgress(current);
    v.setProgressTintList(ColorStateList.valueOf(primary));
    v.setProgressBackgroundTintList(ColorStateList.valueOf(lineColor));
    p.addView(v, -1, dp(8));
    return v;
  }
}
