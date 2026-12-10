package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** getFeedbackSlots 결과 (계약서 v1.5.1-r3 §09). 근거가 1건 이상이거나 이미 글을 쓴 시간대만 온다. */
public final class FeedbackSlots {
    /** 서버 기준 오늘 (KST) */
    public final LocalDate collectionDate;
    public final List<FeedbackSlot> slots;

    public FeedbackSlots(LocalDate collectionDate, List<FeedbackSlot> slots) {
        this.collectionDate = Objects.requireNonNull(collectionDate, "collectionDate");
        this.slots = Collections.unmodifiableList(new ArrayList<>(slots));
    }
}
