# 화면에서 팀 DB 부르는 법 (① 정운형용 · 계약 v1.5.1-r3)

③ 곽예찬이 만든 메서드를 화면에 붙일 때 보는 문서다. 모든 메서드는 `TeamDb`에 있고, 결과는 **메인 스레드**에서 `TeamDbResult`로 온다.

```java
TeamDb db = new SupabaseTeamDb(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, false); // 테스트 모드면 true

db.getFieldQuests(r -> {
    if (!r.ok) { showError(FieldStore.message(r.error)); return; }   // r.error.code 는 TeamDbErrorCode
    FieldQuests q = r.data;
});
```

실패했을 때 `r.error.retryable == true`(`DB_UNAVAILABLE`)이면 **같은 ID로** 다시 보내면 된다.

---

## 1. 피드백 (§09) — 이제 "센서 + 오늘 + 3시간대" 단위

옛 방식(수집 1건 + 10분, 하루 3건)은 없어졌다. 근거 = 그 시간대에 내가 인정받은 수집. **30건 이상**이면 쓸 수 있다.

### 1-1. 쓸 수 있는 시간대 보기 `getFeedbackSlots(userId, sensorNo)`

```java
db.getFeedbackSlots(userId, sensorNo, r -> {
    FeedbackSlots s = r.data;            // s.collectionDate = 오늘(KST, 서버 기준)
    for (FeedbackSlot slot : s.slots) {  // 근거가 1건 이상이거나 이미 쓴 시간대만 온다
        // slot.slotStartHour    9 / 12 / 15 / 18
        // slot.evidenceCount    근거 수 → "근거 24/30건"
        // slot.alreadySubmitted 이미 씀 → 버튼 비활성
        // slot.canSubmit        30건 이상 && 아직 안 씀
        // slot.previewFood      받을 먹이 (12/15/18, 오늘 60개 한도 반영)
    }
});
```

### 1-2. 제출 `submitFeedback(FeedbackInput)`

```java
FeedbackInput in = new FeedbackInput(
        feedbackId,              // 화면 열 때 UUID.randomUUID() 한 번. 재시도는 같은 값
        userId, sensorNo,
        slots.collectionDate,    // 1-1 에서 받은 날짜
        slotStartHour,           // 9·12·15·18
        FeltTemp.HOT, FeltHumidity.OK,
        Arrays.asList(Issue.NO_SHADE),   // NONE 은 혼자만
        memoOrNull);             // 100자 이하
db.submitFeedback(in, r -> {
    FeedbackResult f = r.data;
    // f.awardedFood (0일 수도 있음), f.foodBalance, f.grants (0개면 빈 배열)
    // f.responseBefore → f.responseAfter  예: "이 시간대 의견 9 → 10건"
    // f.replayed == true 면 재전송 결과 (먹이 또 안 줌)
});
```

| 오류 코드 | 화면 문구 예 |
|---|---|
| `NOT_ELIGIBLE` | 근거가 30건이 안 돼요 (`r.error.message` 에 "근거가 n/30건" 포함) |
| `FEEDBACK_EXISTS` | 이 시간대에는 이미 글을 썼어요 |
| `FEEDBACK_EXPIRED` | 날짜가 지났어요. 그날 안에만 쓸 수 있어요 |
| `INVALID_INPUT` | 선택 항목과 메모를 확인해 주세요 |

> `DAILY_LIMIT` 은 더 이상 오지 않는다 (하루 3건 제한 삭제).

---

## 2. 게시판 (§12) `getFeedbackBoard(sensorNo, slotStartHour, dateOrNull)`

```java
db.getFeedbackBoard(sensorNo, 12, null /* 날짜 필터 없으면 null */, r -> {
    FeedbackBoard b = r.data;
    // 제목: b.siteName + " · 12~15시"
    // 요약: b.summary (결과 화면과 같은 값)
    //   b.summary.status == Status.CANDIDATE → 제목 옆 "점검 후보"
    //   "최근 14일 유효 의견 " + b.summary.responseN + "건 중 불편 " + b.summary.uncomfortableN + "건"
    //   b.summary.discomfortRate (0~1, null 가능), b.summary.distinctDiscomfortDays, b.summary.topIssues
    for (BoardDay day : b.days) {            // 최근 날짜가 위
        for (BoardPost p : day.posts) {      // 늦게 쓴 글이 위
            // p.submittedAt, p.evidenceCount("근거 35건"), p.feltTemp, p.feltHumidity, p.issues, p.memo(null 가능)
        }
    }
});
```

다른 학생 글도 나온다. 날짜 필터는 글 목록에만 걸리고 요약은 항상 최근 14일이다.

---

## 3. 우왕이의 현장 의뢰 (§12)

### 3-1. 지도에 의뢰 표시 `getFieldQuests()`

```java
db.getFieldQuests(r -> {
    for (Quest q : r.data.quests) {   // 응답 0~9건인 센서·시간대만
        // q.sensorNo, q.slotStartHour, q.responseN → 지도 마커에 의뢰 표시
    }
});
```

### 3-2. 자동 안내 `claimQuestPrompt(userId, today, sensorNo, slotStartHour)`

앱이 고르는 것: **현재 KST 시간대**의 의뢰 중 폰 GPS에서 **50m 이하**인 가장 가까운 한 곳 (같은 거리면 작은 센서 번호). 시간대 밖·GPS 없음·대상 없음이면 부르지 않는다.

```java
db.claimQuestPrompt(userId, todayKst, q.sensorNo, q.slotStartHour, r -> {
    if (r.ok && r.data.show) {
        // 팝업은 show 가 true 일 때만. 학생·날짜·지점·시간대마다 딱 한 번 (다른 폰 포함)
        showBubble("이곳은 점심시간 이용 후기가 " + r.data.responseN + "건뿐이야. 잠깐 쉬기에 어땠어?");
    }
});
```

의뢰를 눌러 피드백 화면을 열면 1번 흐름(센서·시간대 선택 → 제출)을 그대로 쓴다.

---

## 4. 수집 업로드 (§05·§06) — `CollectionUploader`

BLE로 10초 구간이 끝나면 센서별 측정 한 건마다 `submit` 한 번. 공용 API 2 → 팀 DB 순서, 재시도·대기열은 업로더가 한다.

```java
// 앱 시작 때 한 번 만들기
Handler main = new Handler(Looper.getMainLooper());
PublicApiClient publicApi = new PublicApiClient();
CollectionUploader uploader = new CollectionUploader(
        publicApi::upload,
        db::commitCollection,                       // 테스트 모드면 testMode=true 인 SupabaseTeamDb 의 것
        SavedPendingStore.of(context),              // 앱을 꺼도 대기열 유지 (24시간)
        (task, delay) -> main.postDelayed(task, delay.toMillis()),
        Clock.systemUTC(),
        testMode);

// 앱 시작·네트워크 복구 때: 남은 기록 다시 보내기
uploader.retryPending(listener);

// 구간 하나가 끝났을 때 (측정마다)
CollectionInput draft = new CollectionInput(
        UUID.randomUUID(),       // collectionId
        userId,
        windowId,                // 구간마다 하나. 같은 구간의 모든 측정에 같은 값
        windowStartAt,
        candidateSensorNoOrNull, // ⑤가 고른 개인 기여 후보. 없으면 null (표본만 저장)
        measurement,             // ⑤가 만든 Measurement (collectedAt 은 구간 안)
        PublicRoute.UPLOADED, null);   // 경로·공용 id 는 업로더가 정한다 (아무 값이나 OK)
uploader.submit(draft, deviceId, listener);
```

```java
CollectionUploader.Listener listener = (record, outcome, result, error) -> {
    switch (outcome) {
        case SAVED:              // result.credited, result.grants → 보상 2초 표시, result.foodBalance
            break;
        case QUEUED_PUBLIC:      // 인터넷 문제. 대기열에 넣음 → "나중에 다시 보낼게요"
        case QUEUED_TEAM_DB:     // 공용은 됐고 팀 DB만 실패. 대기열
            break;
        case PUBLIC_UNKNOWN:     // 보냈는데 응답 못 받음. 자동 재전송 안 함 (보상 없음)
        case PUBLIC_INPUT_ERROR: // 공용 서버가 입력 오류라고 함. 버림
        case REJECTED:           // 팀 DB가 거절. 버림
            break;
    }
};
```

- 31·32번은 업로더가 알아서 공용 호출을 건너뛴다 (`TEMP_UNAVAILABLE`).
- 테스트 모드는 공용 요청 0건, 팀 DB 테스트 공간에만 저장된다.
- 재전송할 때 새 UUID를 만들지 않는다. `retryPending` 이 처음 UUID를 그대로 쓴다.

---

## 바뀐 데이터 모양 한눈에

| 클래스 | 바뀐 점 |
|---|---|
| `FeedbackInput` | `collectionId` 삭제 → `sensorNo`, `collectionDate`, `slotStartHour` |
| `FeedbackRow` | `collectedAt` 삭제 → `collectionDate`, `slotStartHour` |
| `AnalysisInputs` | `responseCounts` 추가 (34곳 × 4시간대의 SQL 응답 수) |
| `CollectionInput.candidateSensorNo` | `int` → `Integer` (null 가능) |
| 새 클래스 | `FeedbackSlot(s)`, `FeedbackBoard`, `BoardDay`, `BoardPost`, `FieldQuests`, `Quest`, `QuestPrompt`, `SlotResponseCount`, `upload.*` |

질문은 ③ 곽예찬에게.
