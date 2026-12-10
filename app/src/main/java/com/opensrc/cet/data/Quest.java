package com.opensrc.cet.data;

/** 현장 의뢰 한 건 (계약서 v1.5.1-r3 §12). responseN 은 공통 SQL 집계의 같은 행 값 (0~9). */
public final class Quest {
    public final int sensorNo;
    /** 9·12·15·18 */
    public final int slotStartHour;
    public final int responseN;

    public Quest(int sensorNo, int slotStartHour, int responseN) {
        this.sensorNo = sensorNo;
        this.slotStartHour = slotStartHour;
        this.responseN = responseN;
    }
}
