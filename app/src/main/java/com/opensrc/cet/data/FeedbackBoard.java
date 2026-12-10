package com.opensrc.cet.data;

import com.opensrc.cet.analysis.SiteAggregator.SiteSlot;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * getFeedbackBoard 결과 (계약서 v1.5.1-r3 §12).
 *
 * <p>days 와 analysis 는 서버의 같은 스냅샷에서 온다. analysis 는 이 센서의 최근 KST 14일 분석 입력이며
 * 날짜 필터를 적용하지 않는다. summary 는 어댑터가 analysis 를 ⑤의 aggregateSites 에 넣어
 * 요청한 센서·시간대 한 칸을 고른 것이다 (계약서 §12 "게시판 응답을 만드는 위치").
 */
public final class FeedbackBoard {
    public final LocalDate asOfDate;
    public final String siteName;
    /** 수집일 내림차순 */
    public final List<BoardDay> days;
    public final AnalysisInputs analysis;
    /** 요청한 센서·시간대의 최근 KST 14일 집계 (환경 개선 결과 화면과 같은 함수). 어댑터가 채우기 전에는 null */
    public final SiteSlot<Issue> summary;

    public FeedbackBoard(LocalDate asOfDate, String siteName, List<BoardDay> days, AnalysisInputs analysis) {
        this(asOfDate, siteName, days, analysis, null);
    }

    public FeedbackBoard(LocalDate asOfDate, String siteName, List<BoardDay> days, AnalysisInputs analysis,
                         SiteSlot<Issue> summary) {
        this.asOfDate = Objects.requireNonNull(asOfDate, "asOfDate");
        this.siteName = Objects.requireNonNull(siteName, "siteName");
        this.days = Collections.unmodifiableList(new ArrayList<>(days));
        this.analysis = Objects.requireNonNull(analysis, "analysis");
        this.summary = summary;
    }

    /** summary 를 채운 새 객체 */
    public FeedbackBoard withSummary(SiteSlot<Issue> slot) {
        return new FeedbackBoard(asOfDate, siteName, days, analysis, slot);
    }
}
