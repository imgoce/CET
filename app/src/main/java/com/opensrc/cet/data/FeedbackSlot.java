package com.opensrc.cet.data;

/** getFeedbackSlots 의 시간대 1개 (계약서 v1.5.1-r3 §09). */
public final class FeedbackSlot {
    /** 9·12·15·18 */
    public final int slotStartHour;
    /** 본인 근거 건수. 이미 글을 썼으면 제출 당시 확정 건수 */
    public final int evidenceCount;
    public final boolean alreadySubmitted;
    /** 근거 30건 이상이고 이 묶음의 첫 글이면 true (하루 먹이를 다 받았어도 true) */
    public final boolean canSubmit;
    /** 지금 제출하면 받을 먹이. 제출 불가면 0 */
    public final int previewFood;

    public FeedbackSlot(int slotStartHour, int evidenceCount, boolean alreadySubmitted,
                        boolean canSubmit, int previewFood) {
        this.slotStartHour = slotStartHour;
        this.evidenceCount = evidenceCount;
        this.alreadySubmitted = alreadySubmitted;
        this.canSubmit = canSubmit;
        this.previewFood = previewFood;
    }
}
