package com.opensrc.cet.upload;

import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.CollectionResult;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;
import com.opensrc.cet.db.TeamDb;
import com.opensrc.cet.db.TeamDbError;
import com.opensrc.cet.db.TeamDbResult;
import com.opensrc.cet.publicapi.PublicApiClient;
import com.opensrc.cet.publicapi.UploadResult;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * 수집 기록 한 건을 공용 API 2 → 팀 DB 순서로 저장한다 (계약서 v1.5.1-r3 §05·§06, DC-5~7, EX-4~6).
 *
 * <ul>
 *   <li>일반 측정: 공용 API 2 성공 → publicId 를 기기에 보관 → commitCollection(UPLOADED, publicId)</li>
 *   <li>31·32(온습도 수리 전): 공용 호출 생략 → commitCollection(TEMP_UNAVAILABLE, null)</li>
 *   <li>테스트 모드: 공용 요청 0건 → 테스트 저장 공간에만 commitCollection</li>
 *   <li>공용 전송 전 네트워크 실패만 5초 간격 최대 3회 재시도, 그래도 안 되면 대기열</li>
 *   <li>보냈는데 응답 유실 → PUBLIC_UNKNOWN 보류 (자동 재전송·보상 없음)</li>
 *   <li>공용 400 입력 오류 → 같은 값으로 다시 보내지 않고 버린다</li>
 *   <li>공용 성공 후 팀 DB 만 실패 → 같은 UUID·공용 id 로 팀 DB 만 재시도 ({@link #retryPending})</li>
 *   <li>미완료 기록은 최초 수집(collectedAt) 후 24시간까지 보관</li>
 * </ul>
 *
 * 호출 스레드는 각 단계의 콜백 스레드를 따른다. 결과는 {@link Listener} 로 한 번 알린다.
 */
public final class CollectionUploader {

    public static final Duration RETRY_DELAY = Duration.ofSeconds(5);
    public static final int MAX_RETRIES = 3;
    public static final Duration KEEP_FOR = Duration.ofHours(24);

    /** 공용 API 2 업로드 (PublicApiClient::upload) */
    public interface PublicUploader {
        void upload(Measurement measurement, String deviceId, PublicApiClient.Callback<UploadResult> callback);
    }

    /** 팀 DB 저장 (teamDb::commitCollection). 테스트 모드면 테스트용 TeamDb 의 것을 넘긴다 */
    public interface Committer {
        void commit(CollectionInput input, TeamDb.Callback<CollectionResult> callback);
    }

    /** 일정 시간 뒤 실행 (Android 는 Handler.postDelayed) */
    public interface Scheduler {
        void schedule(Runnable task, Duration delay);
    }

    /** 처리 결과 */
    public enum Outcome {
        /** 팀 DB 저장 완료. result 가 있다 */
        SAVED,
        /** 공용 전송 전 네트워크 실패 → 대기열 (NEED_PUBLIC) */
        QUEUED_PUBLIC,
        /** 공용 응답 유실 → 보류 (PUBLIC_UNKNOWN) */
        PUBLIC_UNKNOWN,
        /** 공용 400 입력 오류 → 버림 */
        PUBLIC_INPUT_ERROR,
        /** 팀 DB 일시 실패 → 대기열 (NEED_TEAM_DB) */
        QUEUED_TEAM_DB,
        /** 팀 DB 가 요청을 거절함 (INVALID_INPUT·ID_CONFLICT·USER_NOT_FOUND) → 버림 */
        REJECTED,
        /** 수집 후 24시간이 지난 미완료 요청을 폐기함 (EX-4-1). 보상 0회 */
        EXPIRED
    }

    public interface Listener {
        /**
         * @param result SAVED 일 때만 있다
         * @param error  실패 사유 (공용 오류 문구 또는 팀 DB 오류). 성공이면 null
         */
        void onDone(PendingCollection record, Outcome outcome, CollectionResult result, String error);
    }

    private final PublicUploader publicApi;
    private final Committer committer;
    private final PendingStore store;
    private final Scheduler scheduler;
    private final Clock clock;
    private final boolean testMode;

    public CollectionUploader(PublicUploader publicApi, Committer committer, PendingStore store,
                              Scheduler scheduler, Clock clock, boolean testMode) {
        this.publicApi = Objects.requireNonNull(publicApi, "publicApi");
        this.committer = Objects.requireNonNull(committer, "committer");
        this.store = Objects.requireNonNull(store, "store");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.testMode = testMode;
    }

    /** 31·32: 온습도 수리 전이라 공용 API 2 를 생략한다 */
    public static boolean skipsPublic(int sensorNo) {
        return sensorNo == 31 || sensorNo == 32;
    }

    /**
     * 완료된 구간의 측정 한 건을 저장한다. draft 의 publicRoute·publicId 는 무시하고 여기서 정한다.
     * 같은 측정을 다시 보낼 때는 이 메서드가 아니라 {@link #retryPending} 을 쓴다 (같은 UUID 유지).
     */
    public void submit(CollectionInput draft, String deviceId, Listener listener) {
        Objects.requireNonNull(listener, "listener");
        int sensorNo = draft.measurement.sensorNo;
        if (skipsPublic(sensorNo)) {
            commit(new PendingCollection(draft, deviceId, PendingCollection.State.NEED_TEAM_DB,
                    PublicRoute.TEMP_UNAVAILABLE, null), listener);
        } else if (testMode) {
            commit(new PendingCollection(draft, deviceId, PendingCollection.State.NEED_TEAM_DB,
                    PublicRoute.UPLOADED, null), listener);
        } else {
            PendingCollection record = new PendingCollection(draft, deviceId,
                    PendingCollection.State.NEED_PUBLIC, PublicRoute.UPLOADED, null);
            store.put(record);
            uploadPublic(record, 0, listener);
        }
    }

    /**
     * 이미 공용 경로를 마친 측정을 새 참여 UUID 로 팀 DB 에만 저장한다.
     * 앞 구간에서 표본으로 보낸 측정이 이번 구간의 개인 기여 후보가 됐을 때 쓴다.
     * 공용 API 2 에는 다시 보내지 않고 처음 받은 publicRoute·publicId 를 그대로 쓴다 (공용 중복 기록 방지).
     */
    public void submitPublished(CollectionInput draft, String deviceId, PublicRoute route, Long publicId,
                                Listener listener) {
        Objects.requireNonNull(listener, "listener");
        commit(new PendingCollection(draft, deviceId, PendingCollection.State.NEED_TEAM_DB, route, publicId),
                listener);
    }

    /**
     * 대기열을 다시 처리한다 (앱 시작·네트워크 복구 때). 24시간이 지난 기록은 버린다.
     * PUBLIC_UNKNOWN 은 자동으로 다시 보내지 않는다.
     */
    public void retryPending(Listener listener) {
        Objects.requireNonNull(listener, "listener");
        for (PendingCollection record : store.all()) {
            if (expired(record)) {
                // EX-4-1: 만료된 미완료 요청은 폐기하고 화면에 미완료 상태를 알린다
                store.remove(record.collectionId());
                listener.onDone(record, Outcome.EXPIRED, null, null);
                continue;
            }
            switch (record.state) {
                case NEED_PUBLIC:
                    uploadPublic(record, 0, listener);
                    break;
                case NEED_TEAM_DB:
                    commit(record, listener);
                    break;
                case PUBLIC_UNKNOWN:
                default:
                    break;
            }
        }
    }

    boolean expired(PendingCollection record) {
        return clock.instant().isAfter(record.measurement().collectedAt.plus(KEEP_FOR));
    }

    private void uploadPublic(PendingCollection record, int retries, Listener listener) {
        publicApi.upload(record.measurement(), record.deviceId, result -> {
            switch (result.status) {
                case SUCCESS: {
                    PendingCollection uploaded = record.with(PendingCollection.State.NEED_TEAM_DB,
                            PublicRoute.UPLOADED, result.publicId);
                    store.put(uploaded);   // 공용 id 를 먼저 보관한 뒤 팀 DB 쓰기
                    commit(uploaded, listener);
                    break;
                }
                case NOT_SENT:
                    if (retries < MAX_RETRIES) {
                        scheduler.schedule(() -> uploadPublic(record, retries + 1, listener), RETRY_DELAY);
                    } else {
                        store.put(record);
                        listener.onDone(record, Outcome.QUEUED_PUBLIC, null, result.error);
                    }
                    break;
                case UNKNOWN: {
                    PendingCollection held = record.with(PendingCollection.State.PUBLIC_UNKNOWN,
                            PublicRoute.UPLOADED, null);
                    store.put(held);
                    listener.onDone(held, Outcome.PUBLIC_UNKNOWN, null, result.error);
                    break;
                }
                case INPUT_ERROR:
                default:
                    store.remove(record.collectionId());
                    listener.onDone(record, Outcome.PUBLIC_INPUT_ERROR, null, result.error);
                    break;
            }
        });
    }

    private void commit(PendingCollection record, Listener listener) {
        committer.commit(record.toInput(), (TeamDbResult<CollectionResult> r) -> {
            if (r.ok) {
                store.remove(record.collectionId());
                listener.onDone(record, Outcome.SAVED, r.data, null);
                return;
            }
            TeamDbError e = r.error;
            if (e != null && e.retryable) {
                store.put(record);
                listener.onDone(record, Outcome.QUEUED_TEAM_DB, null, e.toString());
            } else {
                store.remove(record.collectionId());
                listener.onDone(record, Outcome.REJECTED, null, e == null ? null : e.toString());
            }
        });
    }
}
