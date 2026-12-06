package com.opensrc.cet.upload;

import com.opensrc.cet.analysis.CollectionWindowSelector;
import com.opensrc.cet.data.CollectionInput;
import com.opensrc.cet.data.Measurement;
import com.opensrc.cet.data.PublicRoute;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 끝난 10초 구간 하나를 업로더로 넘긴다 (요구사항 DC-5·DC-6, 계약서 §06 4번).
 *
 * <p>⑤가 고른 센서별 측정마다 새 참여 UUID(collectionId)를 붙이고, 같은 구간의 모든 측정에
 * 같은 windowId·windowStartAt·candidateSensorNo 를 붙인다. 공용 전송 실패로 차순위 센서로 바꾸지 않는다.
 * 재시도는 업로더의 대기열이 처음 UUID 그대로 한다.
 */
public final class WindowDispatcher {

    private final CollectionUploader uploader;

    public WindowDispatcher(CollectionUploader uploader) {
        this.uploader = Objects.requireNonNull(uploader, "uploader");
    }

    /** ⑤ CollectionWindowSelector 결과를 그대로 넘길 때 */
    public UUID dispatch(UUID userId, Instant windowStartAt, CollectionWindowSelector.Selection<Measurement> selection,
                         String deviceId, CollectionUploader.Listener listener) {
        Integer candidate = selection.candidateSensorNo().isPresent()
                ? selection.candidateSensorNo().getAsInt() : null;
        return dispatch(userId, windowStartAt, selection.measurements(), candidate, deviceId, listener);
    }

    /**
     * @param measurements 이 구간에서 센서별로 고른 측정 (센서당 1건)
     * @param candidate    개인 기여 후보 센서. 없으면 null (표본만 저장, 기여 0회)
     * @return 이 구간의 windowId
     */
    public UUID dispatch(UUID userId, Instant windowStartAt, List<Measurement> measurements, Integer candidate,
                         String deviceId, CollectionUploader.Listener listener) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(windowStartAt, "windowStartAt");
        Objects.requireNonNull(deviceId, "deviceId");
        UUID windowId = UUID.randomUUID();
        for (Measurement m : measurements) {
            CollectionInput draft = new CollectionInput(UUID.randomUUID(), userId, windowId, windowStartAt,
                    candidate, m, PublicRoute.UPLOADED, null);   // 경로·공용 id 는 업로더가 정한다
            uploader.submit(draft, deviceId, listener);
        }
        return windowId;
    }
}
