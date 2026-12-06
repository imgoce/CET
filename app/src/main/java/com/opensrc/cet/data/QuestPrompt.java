package com.opensrc.cet.data;

/**
 * claimQuestPrompt 결과 (계약서 v1.5.1-r3 §12).
 * show=true 는 이 학생·날짜·지점·시간대의 첫 유효 요청일 때만 (기기 무관). 안내 문구에 responseN 을 넣는다.
 */
public final class QuestPrompt {
    public final boolean show;
    public final int responseN;

    public QuestPrompt(boolean show, int responseN) {
        this.show = show;
        this.responseN = responseN;
    }
}
