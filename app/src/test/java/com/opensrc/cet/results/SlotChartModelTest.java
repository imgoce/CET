package com.opensrc.cet.results;

import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.data.AnalysisInputs;
import com.opensrc.cet.data.FeedbackRow;
import com.opensrc.cet.data.FeltHumidity;
import com.opensrc.cet.data.FeltTemp;
import com.opensrc.cet.data.Issue;
import com.opensrc.cet.data.Sample;
import com.opensrc.cet.data.SlotResponseCount;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SlotChartModelTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 1);

    private static Instant at(int hour) {
        return AS_OF.atTime(hour, 30).atZone(ZoneId.of("Asia/Seoul")).toInstant();
    }

    @Test
    public void ag6_graphLabelsMatchTableAndEmptySlotsStayEmpty() {
        List<Sample> samples = new ArrayList<>();
        samples.add(new Sample(18, at(9), 10.0, null));
        samples.add(new Sample(18, at(16), 14.0, null));
        samples.add(new Sample(18, at(19), 12.5, null));
        List<FeedbackRow> feedbacks = new ArrayList<>();
        feedbacks.add(new FeedbackRow(UUID.randomUUID(), 18, AS_OF, 9, FeltTemp.COLD, FeltHumidity.OK,
                Collections.singletonList(Issue.NONE)));
        feedbacks.add(new FeedbackRow(UUID.randomUUID(), 18, AS_OF, 9, FeltTemp.OK, FeltHumidity.OK,
                Collections.singletonList(Issue.NONE)));

        List<SiteSlot<Issue>> slots = SiteResults.site(
                SiteResults.aggregate(AS_OF, new AnalysisInputs(samples, feedbacks, SqlCounts.of(AS_OF, feedbacks))), 18).slots;
        SlotChartModel chart = SlotChartModel.of(slots);

        assertEquals(8, chart.points.size());   // r4: 00~24시 8구간
        for (int i = 0; i < 8; i++) {
            // 표와 같은 함수로 만든 라벨 → 표와 그래프 값이 같다
            assertEquals(ResultText.temperature(slots.get(i).tempMedian), chart.points.get(i).tempLabel);
            assertEquals(ResultText.rate(slots.get(i).discomfortRate), chart.points.get(i).rateLabel);
        }
        assertEquals(0.5, chart.points.get(3).rateFraction, 1e-9);
        assertNull(chart.points.get(4).rateFraction); // 응답 없음 → 빈 구간
        assertNull(chart.points.get(4).tempFraction); // 12–15시 온도 없음 → 빈 구간
        assertFalse(chart.connectsToNext(2));         // 06–09시 빈 구간
        assertFalse(chart.connectsToNext(3));         // 빈 구간을 건너 선을 잇지 않는다
        assertFalse(chart.connectsToNext(4));
        assertTrue(chart.connectsToNext(5));
        assertFalse(chart.connectsToNext(6));         // 21–24시 빈 구간

        // 축: 10~14℃ → 8~16℃
        assertEquals(8.0, chart.tempAxisMin, 0);
        assertEquals(16.0, chart.tempAxisMax, 0);
        assertEquals(0.25, chart.points.get(3).tempFraction, 1e-9);
        assertEquals(0.75, chart.points.get(5).tempFraction, 1e-9);
        assertFalse(chart.isEmpty());
    }

    @Test
    public void ag6_noDataAtAll() {
        List<SiteSlot<Issue>> slots = SiteResults.site(SiteResults.aggregate(AS_OF,
                new AnalysisInputs(Collections.<Sample>emptyList(), Collections.<FeedbackRow>emptyList(), SqlCounts.of(AS_OF, Collections.<FeedbackRow>emptyList()))), 1).slots;
        SlotChartModel chart = SlotChartModel.of(slots);
        assertTrue(chart.isEmpty());
        assertNull(chart.tempAxisMin);
        assertEquals("--", chart.points.get(0).tempLabel);
        assertEquals("--", chart.points.get(0).rateLabel);
    }

    @Test
    public void ag6_singleTemperatureIsCentered() {
        List<Sample> samples = Collections.singletonList(new Sample(18, at(13), 20.0, null));
        List<SiteSlot<Issue>> slots = SiteResults.site(SiteResults.aggregate(AS_OF,
                new AnalysisInputs(samples, Collections.<FeedbackRow>emptyList(), SqlCounts.of(AS_OF, Collections.<FeedbackRow>emptyList()))), 18).slots;
        SlotChartModel chart = SlotChartModel.of(slots);
        assertEquals(0.5, chart.points.get(4).tempFraction, 1e-9);
    }
}
