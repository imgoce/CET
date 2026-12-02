package com.opensrc.cet.results;

import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;
import com.opensrc.cet.data.Issue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 시간대별 그래프의 좌표 계산 (AG-6). 그리기는 {@link SlotChartView}가 한다.
 *
 * <ul>
 *   <li>막대 = 불편 비율 (0~100%), 점·선 = 온도 중앙값.</li>
 *   <li>값이 없는 시간대는 막대·점을 그리지 않고 비워 둔다. 선도 그 구간에서 끊는다.</li>
 *   <li>라벨은 표와 같은 {@link ResultText} 함수로 만든다 → 표와 그래프의 값이 같다.</li>
 * </ul>
 */
public final class SlotChartModel {

    /** 한 시간대 */
    public static final class Point {
        public final int slotStartHour;
        public final String slotLabel;
        /** 0~1, 응답 0건이면 null */
        public final Double rateFraction;
        public final String rateLabel;
        /** 온도 축 안의 위치 0(아래)~1(위), 표본 없으면 null */
        public final Double tempFraction;
        public final String tempLabel;

        Point(int slotStartHour, Double rateFraction, Double tempFraction, Double temp) {
            this.slotStartHour = slotStartHour;
            this.slotLabel = ResultText.slot(slotStartHour);
            this.rateFraction = rateFraction;
            this.rateLabel = ResultText.rate(rateFraction);
            this.tempFraction = tempFraction;
            this.tempLabel = ResultText.temperature(temp);
        }
    }

    public final List<Point> points;
    /** 온도 축 범위. 온도 값이 하나도 없으면 null */
    public final Double tempAxisMin;
    public final Double tempAxisMax;

    private SlotChartModel(List<Point> points, Double tempAxisMin, Double tempAxisMax) {
        this.points = Collections.unmodifiableList(points);
        this.tempAxisMin = tempAxisMin;
        this.tempAxisMax = tempAxisMax;
    }

    /** 한 지점의 시간대들 (보통 4개, 시간순) */
    public static SlotChartModel of(List<SiteSlot<Issue>> slots) {
        Double min = null;
        Double max = null;
        for (SiteSlot<Issue> slot : slots) {
            if (slot.tempMedian != null) {
                min = min == null ? slot.tempMedian : Math.min(min, slot.tempMedian);
                max = max == null ? slot.tempMedian : Math.max(max, slot.tempMedian);
            }
        }
        Double axisMin = null;
        Double axisMax = null;
        if (min != null) {
            // 위아래 2℃ 여유, 최소 폭 6℃ (한 값만 있어도 가운데에 오도록)
            axisMin = Math.floor(min) - 2;
            axisMax = Math.ceil(max) + 2;
            if (axisMax - axisMin < 6) {
                double mid = (axisMin + axisMax) / 2;
                axisMin = mid - 3;
                axisMax = mid + 3;
            }
        }
        List<Point> points = new ArrayList<>();
        for (SiteSlot<Issue> slot : slots) {
            Double tempFraction = slot.tempMedian == null || axisMin == null
                    ? null : (slot.tempMedian - axisMin) / (axisMax - axisMin);
            points.add(new Point(slot.slotStartHour, slot.discomfortRate, tempFraction, slot.tempMedian));
        }
        return new SlotChartModel(points, axisMin, axisMax);
    }

    /** i 번째 점과 다음 점을 선으로 잇는가 (둘 다 온도가 있을 때만) */
    public boolean connectsToNext(int i) {
        return i + 1 < points.size()
                && points.get(i).tempFraction != null && points.get(i + 1).tempFraction != null;
    }

    /** 그래프 전체가 비었는가 (응답도 온도도 없음) */
    public boolean isEmpty() {
        for (Point p : points) {
            if (p.rateFraction != null || p.tempFraction != null) {
                return false;
            }
        }
        return true;
    }

    /** 접근성 설명: 시간대별 온도와 불편 비율 */
    public String contentDescription() {
        StringBuilder sb = new StringBuilder("시간대별 온도와 불편 비율. ");
        for (Point p : points) {
            sb.append(p.slotLabel).append(" 온도 ").append(p.tempLabel)
                    .append(", 불편 ").append(p.rateLabel).append(". ");
        }
        return sb.toString().trim();
    }
}
