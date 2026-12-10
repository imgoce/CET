package com.opensrc.cet.results;

import com.opensrc.cet.analysis.SiteAggregator.IssueCount;
import com.opensrc.cet.analysis.SiteAggregator.Status;
import com.opensrc.cet.data.Issue;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * 결과 화면 문구 (AG-4·AG-5·AG-6). 표와 그래프가 같은 함수를 써서 값이 항상 같다.
 * 값이 없으면 "--" (분모 0인 비율, 표본 0개인 중앙값).
 */
public final class ResultText {

    public static final String EMPTY = "--";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M/d");

    private ResultText() {
    }

    /** 점검 후보 / 일반 / 판단 자료 부족 */
    public static String status(Status status) {
        switch (status) {
            case CANDIDATE:
                return "점검 후보";
            case NORMAL:
                return "일반";
            default:
                return "판단 자료 부족";
        }
    }

    /** 9 → "09–12시" */
    public static String slot(int startHour) {
        return String.format(Locale.ROOT, "%02d–%02d시", startHour, startHour + 3);
    }

    /** 온도 중앙값 "22℃", "22.5℃", 없으면 "--" */
    public static String temperature(Double median) {
        return median == null ? EMPTY : number(median) + "℃";
    }

    /** 습도 중앙값 "61%", 없으면 "--" */
    public static String humidity(Double median) {
        return median == null ? EMPTY : number(median) + "%";
    }

    /** 표본 수 "표본 2" */
    public static String samples(int n) {
        return "표본 " + n;
    }

    /** 응답 수 "응답 12" */
    public static String responses(int n) {
        return "응답 " + n;
    }

    /** 불편 비율 0~1 → "58%". 응답 0건(null)이면 "--" */
    public static String rate(Double rate) {
        return rate == null ? EMPTY : Math.round(rate * 100) + "%";
    }

    /** 불편 항목 이름 */
    public static String issue(Issue issue) {
        switch (issue) {
            case NO_SHADE:
                return "그늘 없음";
            case STRONG_WIND:
                return "바람 강함";
            case ODOR:
                return "냄새";
            case NO_SEAT:
                return "앉을 곳 없음";
            case OTHER:
                return "기타";
            default:
                return "개선 필요 없음";
        }
    }

    /**
     * 상위 불편 항목 (최대 3개, ④가 정렬한 순서 그대로) "그늘 없음 2 · 바람 강함 2 · 냄새 2".
     * 없으면 빈 문자열.
     */
    public static String topIssues(List<IssueCount<Issue>> issues) {
        StringBuilder sb = new StringBuilder();
        for (IssueCount<Issue> count : issues) {
            if (count.issue == Issue.NONE) {
                continue; // ④가 이미 뺐지만 화면에서도 '개선 필요 없음'은 순위에 넣지 않는다
            }
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(issue(count.issue)).append(' ').append(count.count);
        }
        return sb.toString();
    }

    /** "11/18 ~ 12/1 · 최근 14일" */
    public static String period(LocalDate asOfDate) {
        return DAY.format(asOfDate.minusDays(13)) + " ~ " + DAY.format(asOfDate) + " · 최근 14일";
    }

    /** 정수면 소수점 없이, 아니면 소수 한 자리 */
    static String number(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
