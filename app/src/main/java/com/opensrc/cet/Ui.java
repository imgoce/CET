package com.opensrc.cet;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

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

  void addReadingDivider(LinearLayout content) {
    gap(content, 12);
    View divider = new View(this);
    divider.setBackgroundColor(lineColor);
    content.addView(divider, -1, dp(1));
    gap(content, 12);
  }

  AlertDialog sensorDialog(String title, LinearLayout content) {
    pad(content, 24, 12);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(content);
    AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
        .setView(scroll).setPositiveButton("닫기", null).create();
    dialog.getWindow().setBackgroundDrawable(shape(paper, 20, false));
    return dialog;
  }

  <T> void showSensorChoices(String title, List<T> choices, Function<T, String> label, Consumer<T> select) {
    showSensorChoices(title, choices, null, label, select);
  }

  <T> void showSensorChoices(String title, List<T> choices, T selected,
                             Function<T, String> label, Consumer<T> select) {
    LinearLayout content = column();
    AlertDialog dialog = sensorDialog(title, content);
    for (T choice : choices) {
      if (content.getChildCount() > 0) gap(content, 6);
      TextView item = button(label.apply(choice), false, () -> {
        dialog.dismiss();
        select.accept(choice);
      });
      item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
      if (Objects.equals(selected, choice)) {
        item.setSelected(true);
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(getColor(R.color.cbnu_ripple)),
            shape(0xfff8e8ef, 14, true), null));
      }
      add(content, item);
    }
    dialog.show();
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
