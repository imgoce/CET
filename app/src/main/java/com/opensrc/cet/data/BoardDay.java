package com.opensrc.cet.data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 게시판의 수집일 묶음 (계약서 v1.5.1-r3 §12). posts 는 submittedAt 내림차순. */
public final class BoardDay {
    public final LocalDate collectionDate;
    public final List<BoardPost> posts;

    public BoardDay(LocalDate collectionDate, List<BoardPost> posts) {
        this.collectionDate = Objects.requireNonNull(collectionDate, "collectionDate");
        this.posts = Collections.unmodifiableList(new ArrayList<>(posts));
    }
}
