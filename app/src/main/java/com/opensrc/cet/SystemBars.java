package com.opensrc.cet;

import android.view.View;
import android.view.Window;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

public final class SystemBars {
  private SystemBars() {}

  public static void hideStatusBar(Window window) {
    WindowInsetsControllerCompat controller =
        WindowCompat.getInsetsController(window, window.getDecorView());
    controller.setSystemBarsBehavior(
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    controller.hide(WindowInsetsCompat.Type.statusBars());
  }

  /**
   * 하단 메뉴가 안드로이드 제스처 막대(또는 3버튼 내비게이션)와 겹치지 않도록
   * 시스템 내비게이션 영역만큼 여백을 더한다. 레이아웃에 적힌 원래 여백은 한 번만 기억해 두어
   * 화면을 다시 그려도 여백이 누적되지 않는다.
   */
  public static void padForNavigationBar(View view) {
    int[] base = (int[]) view.getTag(R.id.home_navigation);
    if (base == null) {
      base = new int[] {view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), view.getPaddingBottom()};
      view.setTag(R.id.home_navigation, base);
    }
    int[] original = base;
    ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
      Insets bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
      v.setPadding(original[0] + bars.left, original[1], original[2] + bars.right, original[3] + bars.bottom);
      return insets;
    });
    ViewCompat.requestApplyInsets(view);
  }
}
