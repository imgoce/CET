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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 화면 데이터가 요구사항 검증 기준을 만족하는지, ④ 집계를 실제로 거쳐 확인한다. */
public class SiteResultsTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 1);
    private final List<Sample> samples = new ArrayList<>();
    private final List<FeedbackRow> feedbacks = new ArrayList<>();

    private static Instant at(int daysAgo, int hour) {
        return AS_OF.minusDays(daysAgo).atTime(hour, 10).atZone(ZoneId.of("Asia/Seoul")).toInstant();
    }

    private void feedback(int sensor, int daysAgo, int hour, FeltTemp t, FeltHumidity h, Issue... issues) {
        feedbacks.add(new FeedbackRow(UUID.randomUUID(), sensor, AS_OF.minusDays(daysAgo),
                9 + (hour - 9) / 3 * 3, t, h, Arrays.asList(issues)));
    }

    private void comfortable(int sensor, int daysAgo, int hour) {
        feedback(sensor, daysAgo, hour, FeltTemp.OK, FeltHumidity.OK, Issue.NONE);
    }

    private List<SiteSlot<Issue>> slots() {
        return SiteResults.aggregate(AS_OF, new AnalysisInputs(samples, feedbacks, SqlCounts.of(AS_OF, feedbacks)));
    }

    private SiteSlot<Issue> slot(int sensor, int startHour) {
        for (SiteSlot<Issue> s : slots()) {
            if (s.sensorNo == sensor && s.slotStartHour == startHour) {
                return s;
            }
        }
        throw new AssertionError("no slot");
    }

    @Test
    public void ag4_everySiteHasEightTimeSlots() {
        List<SiteResults.SiteGroup> groups = SiteResults.group(slots(), false);
        assertEquals(34, groups.size());
        for (SiteResults.SiteGroup g : groups) {
            assertEquals(8, g.slots.size());   // r4
            assertEquals("00–03시", ResultText.slot(g.slots.get(0).slotStartHour));
            assertEquals("09–12시", ResultText.slot(g.slots.get(3).slotStartHour));
            assertEquals("18–21시", ResultText.slot(g.slots.get(6).slotStartHour));
            assertEquals("21–24시", ResultText.slot(g.slots.get(7).slotStartHour));
        }
    }

    @Test
    public void ag4_onlyTwoIssueKindsShowsTwo() {
        feedback(7, 0, 13, FeltTemp.OK, FeltHumidity.OK, Issue.NO_SHADE);
        feedback(7, 1, 13, FeltTemp.OK, FeltHumidity.OK, Issue.NO_SHADE, Issue.ODOR);
        comfortable(7, 2, 13);
        assertEquals("그늘 없음 2 · 냄새 1", ResultText.topIssues(slot(7, 12).topIssues));
    }

    @Test
    public void ag4_tiesFollowChoiceOrderAndKeepTopThree() {
        for (int day = 0; day < 2; day++) {
            feedback(18, day, 10, FeltTemp.OK, FeltHumidity.OK, Issue.OTHER);
            feedback(18, day, 10, FeltTemp.OK, FeltHumidity.OK, Issue.ODOR);
            feedback(18, day, 10, FeltTemp.OK, FeltHumidity.OK, Issue.STRONG_WIND);
            feedback(18, day, 10, FeltTemp.OK, FeltHumidity.OK, Issue.NO_SHADE);
        }
        assertEquals("그늘 없음 2 · 바람 강함 2 · 냄새 2", ResultText.topIssues(slot(18, 9).topIssues));
    }

    @Test
    public void ag4_statusLabels() {
        // 응답 10건 중 불편 5건이 서로 다른 3일 → 점검 후보
        for (int i = 0; i < 5; i++) {
            feedback(1, i % 3, 16, FeltTemp.HOT, FeltHumidity.OK, Issue.NO_SHADE);
            comfortable(1, i, 16);
        }
        // 같은 조건이지만 불편이 2일에만 → 일반
        for (int i = 0; i < 5; i++) {
            feedback(2, i % 2, 16, FeltTemp.HOT, FeltHumidity.OK, Issue.NO_SHADE);
            comfortable(2, i, 16);
        }
        // 응답 9건 전부 불편 → 판단 자료 부족
        for (int i = 0; i < 9; i++) {
            feedback(3, i, 16, FeltTemp.COLD, FeltHumidity.DRY, Issue.STRONG_WIND);
        }
        assertEquals("점검 후보", ResultText.status(slot(1, 15).status));
        assertEquals("50%", ResultText.rate(slot(1, 15).discomfortRate));
        assertEquals("일반", ResultText.status(slot(2, 15).status));
        assertEquals("판단 자료 부족", ResultText.status(slot(3, 15).status));
        assertEquals("100%", ResultText.rate(slot(3, 15).discomfortRate));

        // 응답 0건: 비율 --
        assertEquals("판단 자료 부족", ResultText.status(slot(4, 15).status));
        assertEquals("--", ResultText.rate(slot(4, 15).discomfortRate));

        List<SiteResults.SiteGroup> candidates = SiteResults.group(slots(), true);
        assertEquals(1, candidates.size());
        assertEquals(1, candidates.get(0).sensorNo);
        assertEquals(1, candidates.get(0).candidateSlots);
        assertEquals(10, candidates.get(0).totalResponses);
    }

    @Test
    public void ag5_labSensorWithoutHumidityStillShowsTemperatureAndResponses() {
        samples.add(new Sample(18, at(0, 9), 20.0, 55.0)); // 연구실 센서 습도는 집계하지 않는다
        samples.add(new Sample(18, at(1, 10), 24.0, null));
        samples.add(new Sample(18, at(2, 11), null, null));
        comfortable(18, 0, 9);

        SiteSlot<Issue> s = slot(18, 9);
        assertEquals("22℃", ResultText.temperature(s.tempMedian)); // [20, 24, null] → 22
        assertEquals("표본 2", ResultText.samples(s.tempN));
        assertEquals("--", ResultText.humidity(s.humidityMedian));
        assertEquals("표본 0", ResultText.samples(s.humidityN));
        assertEquals("응답 1", ResultText.responses(s.responseN));
    }

    @Test
    public void nf8_screenValuesMatchDirectCalculation() {
        samples.add(new Sample(7, at(0, 12), 10.0, 40.0));
        samples.add(new Sample(7, at(0, 13), 11.0, 50.0));
        samples.add(new Sample(7, at(0, 13), 11.0, 50.0)); // 같은 측정 중복
        samples.add(new Sample(7, at(0, 14), 14.5, null));
        feedback(7, 0, 12, FeltTemp.COLD, FeltHumidity.OK, Issue.NONE);
        comfortable(7, 0, 13);
        comfortable(7, 1, 13);

        SiteSlot<Issue> s = slot(7, 12);
        assertEquals("11℃", ResultText.temperature(s.tempMedian)); // [10, 11, 14.5]
        assertEquals(3, s.tempN);
        assertEquals("45%", ResultText.humidity(s.humidityMedian)); // [40, 50]
        assertEquals(2, s.humidityN);
        assertEquals("33%", ResultText.rate(s.discomfortRate)); // 1 / 3
    }

    @Test
    public void siteLookupAndPeriod() {
        SiteResults.SiteGroup g = SiteResults.site(slots(), 34);
        assertEquals(34, g.sensorNo);
        assertNull(SiteResults.site(Collections.<SiteSlot<Issue>>emptyList(), 1));
        assertEquals("11/18 ~ 12/1 · 최근 14일", ResultText.period(AS_OF));
        assertTrue(ResultText.topIssues(slot(5, 9).topIssues).isEmpty());
    }
}
