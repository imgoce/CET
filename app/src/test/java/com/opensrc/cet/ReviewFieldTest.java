package com.opensrc.cet;

import static org.junit.Assert.assertEquals;

import com.opensrc.cet.analysis.SiteAggregator;
import com.opensrc.cet.data.Issue;
import java.util.Collections;
import org.junit.Test;

/** 테스트 모드 게시판 요약: 글이 0건인 시간대도 결과가 있어야 한다 ("Unknown review slot" 재발 방지) */
public class ReviewFieldTest {

    @Test
    public void 글이_없는_시간대도_자료부족으로_요약한다() {
        ReviewField review = new ReviewField(null);   // summary 는 기기 저장소를 쓰지 않는다

        for (int sensor : ReviewField.SENSORS) {
            for (int hour : ReviewField.HOURS) {
                SiteAggregator.SiteSlot<Issue> s = review.summary(sensor, hour, Collections.emptyList());
                assertEquals(sensor, s.sensorNo);
                assertEquals(hour, s.slotStartHour);
                assertEquals(0, s.responseN);
                assertEquals(SiteAggregator.Status.INSUFFICIENT, s.status);
            }
        }
    }
}
