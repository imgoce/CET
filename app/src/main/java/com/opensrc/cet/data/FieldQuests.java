package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** getFieldQuests 결과 (계약서 v1.5.1-r3 §12). 센서 번호·시간대 순. */
public final class FieldQuests {
    /** 서버 기준 오늘 (KST) */
    public final LocalDate asOfDate;
    public final List<Quest> quests;

    public FieldQuests(LocalDate asOfDate, List<Quest> quests) {
        this.asOfDate = Objects.requireNonNull(asOfDate, "asOfDate");
        this.quests = Collections.unmodifiableList(new ArrayList<>(quests));
    }

    /**
     * 공통 SQL 집계 행에서 의뢰를 고른다: needsFeedback=true(응답 0~9건)인 행만 Quest 로 만든다.
     * (⑤의 의뢰 선택 로직이 따로 생기면 이 자리를 그 호출로 바꾼다.)
     */
    public static FieldQuests select(LocalDate asOfDate, List<SlotResponseCount> rows) {
        List<Quest> quests = new ArrayList<>();
        for (SlotResponseCount row : rows) {
            if (row.needsFeedback) {
                quests.add(new Quest(row.sensorNo, row.slotStartHour, row.responseN));
            }
        }
        return new FieldQuests(asOfDate, quests);
    }
}
