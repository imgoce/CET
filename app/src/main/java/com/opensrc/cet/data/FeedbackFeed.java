package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class FeedbackFeed {
    public final List<Entry> posts;
    public final boolean hasMore;

    public FeedbackFeed(List<Entry> posts, boolean hasMore) {
        this.posts = Collections.unmodifiableList(new ArrayList<>(posts));
        this.hasMore = hasMore;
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
