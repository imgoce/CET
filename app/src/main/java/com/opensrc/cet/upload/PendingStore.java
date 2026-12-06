package com.opensrc.cet.upload;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 미완료 수집 기록의 기기 보관소 (계약서 §05: 최초 수집 후 24시간까지).
 * 앱을 껐다 켜도 남아야 하면 SharedPreferences·파일 구현으로 바꿔 끼운다.
 */
public interface PendingStore {

    void put(PendingCollection record);

    void remove(UUID collectionId);

    List<PendingCollection> all();

    /** 메모리 구현 (테스트·앱 실행 중 보관) */
    final class InMemory implements PendingStore {
        private final Map<UUID, PendingCollection> map = new LinkedHashMap<>();

        @Override
        public synchronized void put(PendingCollection record) {
            map.put(record.collectionId(), record);
        }

        @Override
        public synchronized void remove(UUID collectionId) {
            map.remove(collectionId);
        }

        @Override
        public synchronized List<PendingCollection> all() {
            return new ArrayList<>(map.values());
        }
    }
}
