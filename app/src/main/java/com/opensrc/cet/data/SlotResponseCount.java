package com.opensrc.cet.data;

/**
 * 센서·시간대별 최근 14일 공식 응답 수 (계약서 v1.5.1-r3 §12). ③ SQL 이 계산한다.
 * 등록 센서 34곳 × 시간대 4개 모든 조합이 한 행씩 온다. 글이 없으면 responseN=0.
 */
public final class SlotResponseCount {
    public final int sensorNo;
    /** 9·12·15·18 */
    public final int slotStartHour;
    public final int responseN;
    /** responseN < 10 이면 true (현장 의뢰 대상, 점검 판정은 INSUFFICIENT) */
    public final boolean needsFeedback;

    public SlotResponseCount(int sensorNo, int slotStartHour, int responseN, boolean needsFeedback) {
        this.sensorNo = sensorNo;
        this.slotStartHour = slotStartHour;
        this.responseN = responseN;
        this.needsFeedback = needsFeedback;
    }
}
