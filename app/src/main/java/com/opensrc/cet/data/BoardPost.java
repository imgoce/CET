package com.opensrc.cet.data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** 게시판 글 한 건 (계약서 v1.5.1-r3 §12). 다른 학생의 글도 포함된다. */
public final class BoardPost {
    public final UUID feedbackId;
    public final Instant submittedAt;
    /** 제출 당시 확정 근거 건수 */
    public final int evidenceCount;
    public final FeltTemp feltTemp;
    public final FeltHumidity feltHumidity;
    public final List<Issue> issues;
    /** 없으면 null */
    public final String memo;
    /** 게시된 사진의 열람 URL (팀 저장소). 사진 없는 글은 null (계약서 r4 §12) */
    public final String photoUrl;

    public BoardPost(UUID feedbackId, Instant submittedAt, int evidenceCount, FeltTemp feltTemp,
                     FeltHumidity feltHumidity, List<Issue> issues, String memo) {
        this(feedbackId, submittedAt, evidenceCount, feltTemp, feltHumidity, issues, memo, null);
    }

    public BoardPost(UUID feedbackId, Instant submittedAt, int evidenceCount, FeltTemp feltTemp,
                     FeltHumidity feltHumidity, List<Issue> issues, String memo, String photoUrl) {
        this.photoUrl = photoUrl;
        this.feedbackId = Objects.requireNonNull(feedbackId, "feedbackId");
        this.submittedAt = Objects.requireNonNull(submittedAt, "submittedAt");
        this.evidenceCount = evidenceCount;
        this.feltTemp = Objects.requireNonNull(feltTemp, "feltTemp");
        this.feltHumidity = Objects.requireNonNull(feltHumidity, "feltHumidity");
        this.issues = Collections.unmodifiableList(new ArrayList<>(issues));
        this.memo = memo;
    }
}
