package com.opensrc.cet.upload;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;

import java.util.Objects;

/**
 * 기기에 보관하는 수집 기록 한 건 (계약서 v1.5.1-r3 §05). 처음 만든 UUID 와 공용 id 를 끝까지 그대로 쓴다.
 * 바뀌는 것은 상태와 공용 id 뿐이라 새 객체로 바꿔 끼운다.
 */
public final class PendingCollection {

    public enum State {
        /** 공용 API 2 전송 대기 (전송 전 네트워크 실패 3회 재시도 후 대기열) */
        NEED_PUBLIC,
        /**
         * 공용 API 2 요청을 내보내기 직전에 기록한다. 응답을 처리하기 전에 앱이 종료되면 서버가 받았는지 알 수 없으므로
         * 다음 실행 때 PUBLIC_UNKNOWN 으로 바꾸고 자동으로 다시 보내지 않는다 (공용 API 2 에는 중복 방지 키가 없다)
         */
        SENDING_PUBLIC,
        /** 공용 API 2 에 보냈지만 응답을 못 받음. 자동 재전송·보상 없이 보류 */
        PUBLIC_UNKNOWN,
        /** 공용 단계 완료(또는 생략). 팀 DB 저장만 남음 — 같은 UUID·공용 id 로 재시도 */
        NEED_TEAM_DB
    }

    /** 공용 경로·공용 id 를 아직 정하지 않은 commitCollection 요청 (publicRoute 는 임시값) */
    public final CollectionInput draft;
    /** 공용 API 2 의 sender (이 폰의 deviceId) */
    public final String deviceId;
    public final State state;
    /** NEED_TEAM_DB 에서 쓸 경로 */
    public final PublicRoute route;
    /** 공용 API 2 성공 id. 아니면 null */
    public final Long publicId;

    public PendingCollection(CollectionInput draft, String deviceId, State state, PublicRoute route, Long publicId) {
        this.draft = Objects.requireNonNull(draft, "draft");
        this.deviceId = Objects.requireNonNull(deviceId, "deviceId");
        this.state = Objects.requireNonNull(state, "state");
        this.route = Objects.requireNonNull(route, "route");
        this.publicId = publicId;
    }

    PendingCollection with(State newState, PublicRoute newRoute, Long newPublicId) {
        return new PendingCollection(draft, deviceId, newState, newRoute, newPublicId);
    }

    public java.util.UUID collectionId() {
        return draft.collectionId;
    }

    public Measurement measurement() {
        return draft.measurement;
    }

    /** 팀 DB 에 보낼 최종 요청 (처음 UUID 그대로) */
    CollectionInput toInput() {
        CollectionInput d = draft;
        return new CollectionInput(d.collectionId, d.userId, d.windowId, d.windowStartAt,
                d.candidateSensorNo, d.measurement, route, publicId);
    }
}
