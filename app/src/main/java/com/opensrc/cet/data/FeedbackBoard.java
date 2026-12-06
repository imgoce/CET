package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * getFeedbackBoard 결과 (계약서 v1.5.1-r3 §12).
 *
 * <p>days 와 analysis 는 서버의 같은 스냅샷에서 온다. analysis 는 이 센서의 최근 KST 14일 분석 입력이며
 * 날짜 필터를 적용하지 않는다. 계약서의 summary(SiteSlot)는 ⑤의 aggregateSites 에 analysis 를 넣어
 * 요청한 시간대를 골라 만든다 (integrate 에서 어댑터가 채움).
 */
public final class FeedbackBoard {
    public final LocalDate asOfDate;
    public final String siteName;
    /** 수집일 내림차순 */
    public final List<BoardDay> days;
    public final AnalysisInputs analysis;

    public FeedbackBoard(LocalDate asOfDate, String siteName, List<BoardDay> days, AnalysisInputs analysis) {
        this.asOfDate = Objects.requireNonNull(asOfDate, "asOfDate");
        this.siteName = Objects.requireNonNull(siteName, "siteName");
        this.days = Collections.unmodifiableList(new ArrayList<>(days));
        this.analysis = Objects.requireNonNull(analysis, "analysis");
    }
}
