package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class FeedbackFeed {
    public final List<Entry> posts;
    public final boolean hasMore;
    public final Map<LocalDate, Long> dayCounts;

    public FeedbackFeed(List<Entry> posts, boolean hasMore, Map<LocalDate, Long> dayCounts) {
        this.posts = Collections.unmodifiableList(new ArrayList<>(posts));
        this.hasMore = hasMore;
        this.dayCounts = Collections.unmodifiableMap(new HashMap<>(dayCounts));
    }

    public static final class Entry {
        public final int sensorNo;
        public final String siteName;
        public final LocalDate collectionDate;
        public final int slotStartHour;
        public final BoardPost post;

        public Entry(int sensorNo, String siteName, LocalDate collectionDate, int slotStartHour, BoardPost post) {
            this.sensorNo = sensorNo;
            this.siteName = siteName;
            this.collectionDate = collectionDate;
            this.slotStartHour = slotStartHour;
            this.post = post;
        }
    }
}
