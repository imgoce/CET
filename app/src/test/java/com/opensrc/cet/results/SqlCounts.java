package com.opensrc.cet.results;

import com.opensrc.cet.data.FeedbackRow;
import com.opensrc.cet.data.SlotResponseCount;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 테스트용: ③ SQL slot_response_counts 와 같은 규칙으로 34×8행 (r4: 00~24시 3시간 구간)을 만든다 (14일 안 글 수, <10 이면 의뢰) */
final class SqlCounts {
    private SqlCounts() {
    }

    static List<SlotResponseCount> of(LocalDate asOf, List<FeedbackRow> feedbacks) {
        List<SlotResponseCount> rows = new ArrayList<>();
        for (int sensor = 1; sensor <= 34; sensor++) {
            for (int hour = 0; hour <= 21; hour += 3) {
                int n = 0;
                for (FeedbackRow f : feedbacks) {
                    if (f.sensorNo == sensor && f.slotStartHour == hour
                            && !f.collectionDate.isBefore(asOf.minusDays(13)) && !f.collectionDate.isAfter(asOf)) {
                        n++;
                    }
                }
                rows.add(new SlotResponseCount(sensor, hour, n, n < 10));
            }
        }
        return rows;
    }
}
