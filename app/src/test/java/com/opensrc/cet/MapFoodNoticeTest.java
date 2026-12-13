package com.opensrc.cet;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class MapFoodNoticeTest {
  @Test public void pendingRewardsAppearForTwoSecondsFromFirstDisplay() {
    MapFoodNotice notice = new MapFoodNotice();
    notice.add(5);
    notice.add(10);
    assertEquals(15, notice.visibleAmount(40_000));
    assertEquals(15, notice.visibleAmount(41_999));
    assertEquals(0, notice.visibleAmount(42_000));
  }

  @Test public void onlyANewPositiveRewardRestartsTheTimer() {
    MapFoodNotice notice = new MapFoodNotice();
    notice.add(5);
    assertEquals(5, notice.visibleAmount(100));
    notice.add(20);
    assertEquals(20, notice.visibleAmount(600));
    notice.add(0);
    assertEquals(20, notice.visibleAmount(2_100));
    assertEquals(0, notice.visibleAmount(2_600));
  }
}
