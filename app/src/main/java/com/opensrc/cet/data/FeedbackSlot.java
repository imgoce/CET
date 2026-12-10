package com.opensrc.cet.data;

/** getFeedbackSlots 의 시간대 1개 (계약서 v1.5.1-r4 §09). */
public final class FeedbackSlot {
    /** 0·3·6·9·12·15·18·21 (KST 3시간 구간 시작) */
    public final int slotStartHour;
    /** 본인 근거 건수. 이미 글을 썼으면 제출 당시 확정 건수 */
    public final int evidenceCount;
    public final boolean alreadySubmitted;
    /** 근거 1건 이상이고 이 묶음의 첫 글이면 true (하루 먹이를 다 받았어도 true) */
    public final boolean canSubmit;
    /** 사진 없이 지금 제출하면 받을 먹이 (일일 잔여 한도 적용). 제출 불가면 0 */
    public final int previewFood;
    /** 사진 한 장을 붙여 지금 제출하면 받을 먹이 (일일 잔여 한도 적용). 제출 불가면 0 */
    public final int previewFoodWithPhoto;

    public FeedbackSlot(int slotStartHour, int evidenceCount, boolean alreadySubmitted,
                        boolean canSubmit, int previewFood, int previewFoodWithPhoto) {
        this.slotStartHour = slotStartHour;
        this.evidenceCount = evidenceCount;
        this.alreadySubmitted = alreadySubmitted;
        this.canSubmit = canSubmit;
        this.previewFood = previewFood;
        this.previewFoodWithPhoto = previewFoodWithPhoto;
    }

    /** r3 응답(사진 예상값 없음)용 */
    public FeedbackSlot(int slotStartHour, int evidenceCount, boolean alreadySubmitted,
                        boolean canSubmit, int previewFood) {
        this(slotStartHour, evidenceCount, alreadySubmitted, canSubmit, previewFood, previewFood);
    }

    /** 사진 유무에 따른 예상 지급량 */
    public int previewFood(boolean withPhoto) {
        return withPhoto ? previewFoodWithPhoto : previewFood;
    }
}
