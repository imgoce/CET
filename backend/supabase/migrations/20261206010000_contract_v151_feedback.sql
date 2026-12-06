-- ============================================================
-- 계약 v1.5.1-r3 §09·§12·§14 · 요구사항 FB-1, FB-2-1, FB-3, RW-4, RW-5, AG-1, FQ-1
-- 현장 피드백을 "수집 1건 + 10분" 방식에서 "센서·KST 수집일·3시간대 근거" 방식으로 바꾼다.
--
-- 바뀌는 것
--   1. 피드백 표를 새로 만든다. 옛 v1.2 표는 feedbacks_v12 로 이름만 바꿔 보관한다(새 집계에 안 쓴다).
--   2. 근거 연결 표 feedback_evidence (글 1건 ↔ 근거 수집 UUID 전체)
--   3. 공통 SQL 집계 private.slot_response_counts(asOfDate): 34곳 × 4시간대의 14일 응답 수
--      제출 전후 수치·getAnalysisInputs·현장 의뢰가 모두 이 한 곳을 쓴다.
--   4. getFeedbackSlots({userId, sensorNo}) 신설
--   5. submitFeedback 교체: 근거 30건 이상, 12/15/18개, 하루 피드백 먹이 60개, 하루 3건 제한 삭제
--   6. getAnalysisInputs 교체: FeedbackRow 에 collectionDate·slotStartHour, responseCounts 추가
--
-- 시간대: KST [09,12) [12,15) [15,18) [18,21). 그 밖의 수집은 근거·집계에 쓰지 않는다.
-- ============================================================

-- ============================================================
-- 0. 옛 v1.2 피드백 표 보관 (수정·삭제 금지 트리거는 그대로 따라간다)
-- ============================================================
alter table public.feedbacks rename to feedbacks_v12;
alter table public.feedbacks_v12 rename constraint feedbacks_pkey to feedbacks_v12_pkey;
alter table public.feedbacks_v12 rename constraint feedbacks_collection_id_key to feedbacks_v12_collection_id_key;
alter index public.feedbacks_user_day_idx  rename to feedbacks_v12_user_day_idx;
alter index public.feedbacks_collected_idx rename to feedbacks_v12_collected_idx;
comment on table public.feedbacks_v12 is '계약 v1.2 피드백(수집 1건 연결). v1.5.1 부터 쓰지 않는 보관용 기록';

-- ============================================================
-- 1. 도우미
-- ============================================================

-- 수신 시각 → KST 3시간대 시작 시(9·12·15·18). 구간 밖이면 null
create function private.slot_start_hour(p_ts timestamptz)
returns integer
language sql
immutable
as $$
    select case
        when h >= 9  and h < 12 then 9
        when h >= 12 and h < 15 then 12
        when h >= 15 and h < 18 then 15
        when h >= 18 and h < 21 then 18
    end
    from (select extract(hour from p_ts at time zone 'Asia/Seoul')::integer as h) t;
$$;

-- 근거 건수 → 기본 보상 (30~59: 12, 60~89: 15, 90 이상: 18, 그 밖 0)
create function private.feedback_base_food(p_evidence integer)
returns integer
language sql
immutable
as $$
    select case
        when p_evidence >= 90 then 18
        when p_evidence >= 60 then 15
        when p_evidence >= 30 then 12
        else 0
    end;
$$;

-- 같은 센서·시간대의 제출과 의뢰 안내를 한 건씩 처리하기 위한 잠금 (트랜잭션 끝에 풀린다)
create function private.lock_slot(p_sensor_no integer, p_slot_start_hour integer)
returns void
language sql
as $$
    select pg_advisory_xact_lock(9001, p_sensor_no * 100 + p_slot_start_hour);
$$;

-- ============================================================
-- 2. 새 피드백 표 (§14). 수정·삭제 불가.
--    (userId, collectionDate, sensorNo, slotStartHour) 묶음당 글 1건
-- ============================================================
create table public.feedbacks (
    feedback_id         uuid        primary key,
    user_id             uuid        not null references public.users(user_id) on delete cascade,
    sensor_no           integer     not null references public.sensors(sensor_no),
    collection_date     date        not null,   -- KST 수집일 (근거의 collectedAt 기준)
    slot_start_hour     integer     not null check (slot_start_hour in (9, 12, 15, 18)),
    felt_temp           text        not null check (felt_temp in ('COLD', 'OK', 'HOT')),
    felt_humidity       text        not null check (felt_humidity in ('DRY', 'OK', 'HUMID')),
    issues              text[]      not null,
    memo                text,
    evidence_count      integer     not null check (evidence_count >= 30),   -- 제출 당시 확정 근거 건수
    submitted_at        timestamptz not null,
    submitted_kst_date  date        not null,   -- 하루 피드백 먹이 합산 기준
    awarded_food        integer     not null check (awarded_food between 0 and 18),
    response_before     integer     not null,
    response_after      integer     not null,
    input_fingerprint   text        not null,
    result              jsonb       not null,   -- 처음 돌려준 응답 (재전송 시 그대로)
    unique (user_id, collection_date, sensor_no, slot_start_hour),
    check (cardinality(issues) >= 1),
    check (issues <@ array['NONE', 'NO_SHADE', 'STRONG_WIND', 'ODOR', 'NO_SEAT', 'OTHER']),
    check (not ('NONE' = any (issues)) or cardinality(issues) = 1),
    check (memo is null or char_length(memo) <= 100)
);

create index feedbacks_slot_idx     on public.feedbacks (sensor_no, slot_start_hour, collection_date);
create index feedbacks_user_day_idx on public.feedbacks (user_id, submitted_kst_date);

create trigger feedbacks_append_only
    before update or delete on public.feedbacks
    for each row execute function private.forbid_change();

-- 글 ↔ 근거 수집 UUID 전체. 수정·삭제 불가.
create table public.feedback_evidence (
    feedback_id    uuid not null references public.feedbacks(feedback_id) on delete cascade,
    collection_id  uuid not null references public.collections(collection_id) on delete cascade,
    primary key (feedback_id, collection_id)
);

create index feedback_evidence_collection_idx on public.feedback_evidence (collection_id);

create trigger feedback_evidence_append_only
    before update or delete on public.feedback_evidence
    for each row execute function private.forbid_change();

alter table public.feedbacks         enable row level security;
alter table public.feedback_evidence enable row level security;
revoke all on public.feedbacks, public.feedback_evidence from anon, authenticated;

-- ============================================================
-- 3. 공통 SQL 집계 (§12): 34곳 × 4시간대 모두 한 행씩
--    기간: KST 수집일 asOfDate−13일 ~ asOfDate (양끝 포함)
--    응답 1건 = 운영에 저장된 고유 feedbackId 1개 (의뢰 경유·직접 작성·먹이 0개 글 모두 포함)
--    needsFeedback = responseN < 10 (현장 의뢰 대상)
-- ============================================================
create function private.slot_response_counts(p_as_of date)
returns table (sensor_no integer, slot_start_hour integer, response_n integer, needs_feedback boolean)
language sql
stable
set search_path = public
as $$
    select s.sensor_no,
           h.slot,
           coalesce(c.n, 0)::integer,
           coalesce(c.n, 0) < 10
    from public.sensors s
    cross join (values (9), (12), (15), (18)) as h(slot)
    left join (
        select f.sensor_no, f.slot_start_hour, count(*) as n
        from public.feedbacks f
        where f.collection_date between p_as_of - 13 and p_as_of
        group by f.sensor_no, f.slot_start_hour
    ) c on c.sensor_no = s.sensor_no and c.slot_start_hour = h.slot
    order by s.sensor_no, h.slot;
$$;

-- 한 센서·시간대의 응답 수 (위 집계에서 한 행만 읽는다)
create function private.slot_response_count(p_as_of date, p_sensor_no integer, p_slot_start_hour integer)
returns integer
language sql
stable
set search_path = public
as $$
    select r.response_n
    from private.slot_response_counts(p_as_of) r
    where r.sensor_no = p_sensor_no and r.slot_start_hour = p_slot_start_hour;
$$;

-- 본인 근거: 운영 개인 수집 중 credited=true, 해당 센서, collectedAt 의 KST 날짜·시간대가 일치
-- (테스트 기록은 test_collections 에만 있어 포함되지 않는다. collectionId 는 PK 라 중복 없음)
create function private.feedback_evidence_ids(p_user_id uuid, p_sensor_no integer,
                                              p_collection_date date, p_slot_start_hour integer)
returns setof uuid
language sql
stable
set search_path = public
as $$
    select c.collection_id
    from public.collections c
    where c.user_id = p_user_id
      and c.credited
      and c.sensor_no = p_sensor_no
      and private.kst_date(c.collected_at) = p_collection_date
      and private.slot_start_hour(c.collected_at) = p_slot_start_hour;
$$;

-- 해당 KST 제출일에 이미 받은 피드백 먹이 합계 (0~60)
create function private.daily_feedback_food(p_user_id uuid, p_kst_date date)
returns integer
language sql
stable
set search_path = public
as $$
    select coalesce(sum(f.awarded_food), 0)::integer
    from public.feedbacks f
    where f.user_id = p_user_id and f.submitted_kst_date = p_kst_date;
$$;

-- ============================================================
-- 4. getFeedbackSlots({userId, sensorNo}) → {collectionDate, slots: FeedbackSlot[]} (§09)
--    서버 기준 오늘(KST)의 본인 근거가 있거나 이미 글을 쓴 시간대만 돌려준다.
--    FeedbackSlot{slotStartHour, evidenceCount, alreadySubmitted, canSubmit, previewFood}
--    실패: INVALID_INPUT(센서), USER_NOT_FOUND
-- ============================================================
create function public.get_feedback_slots(p_user_id uuid, p_sensor_no integer)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_today  date := private.kst_date(now());
    v_left   integer;
begin
    if p_user_id is null or not exists (select 1 from public.sensors where sensor_no = p_sensor_no) then
        perform private.app_error('INVALID_INPUT', 400, 'userId와 등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if not exists (select 1 from public.users where user_id = p_user_id) then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;

    v_left := greatest(0, 60 - private.daily_feedback_food(p_user_id, v_today));

    return jsonb_build_object(
        'collectionDate', v_today,
        'slots', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'slotStartHour',    x.slot,
                       'evidenceCount',    coalesce(x.posted_evidence, x.evidence),
                       'alreadySubmitted', x.posted_evidence is not null,
                       'canSubmit',        x.posted_evidence is null and x.evidence >= 30,
                       'previewFood',      case when x.posted_evidence is null and x.evidence >= 30
                                                then least(private.feedback_base_food(x.evidence), v_left)
                                                else 0 end
                   ) order by x.slot)
            from (
                select h.slot,
                       (select count(*)::integer
                        from private.feedback_evidence_ids(p_user_id, p_sensor_no, v_today, h.slot)) as evidence,
                       (select f.evidence_count from public.feedbacks f
                        where f.user_id = p_user_id and f.sensor_no = p_sensor_no
                          and f.collection_date = v_today and f.slot_start_hour = h.slot) as posted_evidence
                from (values (9), (12), (15), (18)) as h(slot)
            ) x
            where x.evidence > 0 or x.posted_evidence is not null
        ), '[]'::jsonb)
    );
end;
$$;

-- ============================================================
-- 5. submitFeedback(input) → FeedbackResult (§09, §14)
--    판정 순서
--      1. 같은 feedbackId: 내용이 같으면 처음 결과(자정이 지나도), 다르면 ID_CONFLICT
--      2. 입력 형식 (INVALID_INPUT)
--      3. 수집일 = DB 접수 시각의 KST 날짜 (지났으면 FEEDBACK_EXPIRED)
--      4. 같은 사용자·센서·수집일·시간대 글이 있으면 FEEDBACK_EXISTS
--      5. 본인 근거 30건 이상 (NOT_ELIGIBLE)
--      6. 지급 = min(기본 보상, 60 − 오늘 받은 피드백 먹이). 0개여도 글·응답은 저장
--      7. 글·근거·지급·잔액·응답 수 전후를 한 트랜잭션으로 확정
--    잠금: 사용자 행(하루 60개·같은 묶음, 기기 무관) → 센서·시간대(응답 수 전후)
--    실패: INVALID_INPUT, ID_CONFLICT, USER_NOT_FOUND, FEEDBACK_EXPIRED, FEEDBACK_EXISTS, NOT_ELIGIBLE
-- ============================================================
drop function public.submit_feedback(jsonb);

create function public.submit_feedback(p_input jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_fingerprint    text := md5(p_input::text);
    v_feedback_id    uuid;
    v_user_id        uuid;
    v_sensor_no      integer;
    v_date           date;
    v_slot           integer;
    v_felt_temp      text := p_input ->> 'feltTemp';
    v_felt_humidity  text := p_input ->> 'feltHumidity';
    v_issues         text[];
    v_memo           text := p_input ->> 'memo';
    v_prev           record;
    v_submitted_at   timestamptz := now();
    v_today          date := private.kst_date(now());
    v_evidence       uuid[];
    v_evidence_n     integer;
    v_daily          integer;
    v_today_count    integer;
    v_award          integer;
    v_before         integer;
    v_after          integer;
    v_food           bigint;
    v_grants         jsonb := '[]'::jsonb;
    v_result         jsonb;
begin
    -- ── 입력 해석 ──────────────────────────────────────────────
    begin
        v_feedback_id := (p_input ->> 'feedbackId')::uuid;
        v_user_id     := (p_input ->> 'userId')::uuid;
        v_sensor_no   := (p_input ->> 'sensorNo')::integer;
        v_date        := (p_input ->> 'collectionDate')::date;
        v_slot        := (p_input ->> 'slotStartHour')::integer;
        select coalesce(array_agg(x), '{}') into v_issues
        from jsonb_array_elements_text(coalesce(p_input -> 'issues', '[]'::jsonb)) x;
    exception when others then
        perform private.app_error('INVALID_INPUT', 400, '입력 형식이 올바르지 않습니다: ' || sqlerrm);
    end;

    if v_feedback_id is null or v_user_id is null then
        perform private.app_error('INVALID_INPUT', 400, 'feedbackId, userId가 필요합니다');
    end if;

    -- 같은 사용자의 요청을 한 건씩 처리 (두 폰에서 동시에 내도 하루 60개·같은 묶음 1건)
    perform 1 from public.users where user_id = v_user_id for update;
    if not found then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;

    -- 1) 재전송: 기간·한도를 다시 검사하기 전에 처음 결과를 돌려준다 (§13)
    select input_fingerprint, result into v_prev from public.feedbacks where feedback_id = v_feedback_id;
    if found then
        if v_prev.input_fingerprint <> v_fingerprint then
            perform private.app_error('ID_CONFLICT', 409, '이미 다른 내용에 사용한 feedbackId입니다');
        end if;
        return v_prev.result || jsonb_build_object('replayed', true);
    end if;

    -- 2) 입력 검사
    if v_sensor_no is null or not exists (select 1 from public.sensors where sensor_no = v_sensor_no) then
        perform private.app_error('INVALID_INPUT', 400, '등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if v_date is null then
        perform private.app_error('INVALID_INPUT', 400, 'collectionDate(YYYY-MM-DD)가 필요합니다');
    end if;
    if v_slot is null or v_slot not in (9, 12, 15, 18) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 9, 12, 15, 18 중 하나입니다');
    end if;
    if v_felt_temp is null or v_felt_temp not in ('COLD', 'OK', 'HOT') then
        perform private.app_error('INVALID_INPUT', 400, 'feltTemp는 COLD, OK, HOT 중 하나입니다');
    end if;
    if v_felt_humidity is null or v_felt_humidity not in ('DRY', 'OK', 'HUMID') then
        perform private.app_error('INVALID_INPUT', 400, 'feltHumidity는 DRY, OK, HUMID 중 하나입니다');
    end if;
    if cardinality(v_issues) = 0 then
        perform private.app_error('INVALID_INPUT', 400, 'issues를 1개 이상 선택해야 합니다');
    end if;
    if not (v_issues <@ array['NONE', 'NO_SHADE', 'STRONG_WIND', 'ODOR', 'NO_SEAT', 'OTHER']) then
        perform private.app_error('INVALID_INPUT', 400, '알 수 없는 issues 값이 있습니다');
    end if;
    if cardinality(v_issues) <> (select count(distinct x) from unnest(v_issues) x) then
        perform private.app_error('INVALID_INPUT', 400, 'issues에 중복이 있습니다');
    end if;
    if 'NONE' = any (v_issues) and cardinality(v_issues) > 1 then
        perform private.app_error('INVALID_INPUT', 400, 'NONE(개선 필요 없음)은 다른 불편 사항과 함께 고를 수 없습니다');
    end if;
    if v_memo is not null and btrim(v_memo) = '' then
        v_memo := null;   -- 공백만 있으면 null
    end if;
    if char_length(v_memo) > 100 then
        perform private.app_error('INVALID_INPUT', 400, '메모는 100자 이하입니다');
    end if;

    -- 3) 수집일 = 오늘(KST 접수일)
    if v_date < v_today then
        perform private.app_error('FEEDBACK_EXPIRED', 400, '수집일이 지났습니다. 같은 날에만 제출할 수 있습니다');
    end if;
    if v_date > v_today then
        perform private.app_error('INVALID_INPUT', 400, '아직 오지 않은 수집일입니다');
    end if;

    -- 같은 센서·시간대의 제출·의뢰 안내를 한 건씩 (응답 수 전후가 겹치지 않게)
    perform private.lock_slot(v_sensor_no, v_slot);

    -- 4) 같은 묶음은 기기와 관계없이 글 1건
    if exists (select 1 from public.feedbacks
               where user_id = v_user_id and collection_date = v_date
                 and sensor_no = v_sensor_no and slot_start_hour = v_slot) then
        perform private.app_error('FEEDBACK_EXISTS', 409, '이 센서·시간대에는 이미 글을 썼습니다');
    end if;

    -- 5) 본인 근거 30건 이상
    select coalesce(array_agg(id), '{}') into v_evidence
    from private.feedback_evidence_ids(v_user_id, v_sensor_no, v_date, v_slot) id;
    v_evidence_n := cardinality(v_evidence);

    if v_evidence_n < 30 then
        perform private.app_error('NOT_ELIGIBLE', 403,
            format('근거가 %s/30건입니다. %s건 더 수집하면 작성할 수 있습니다', v_evidence_n, 30 - v_evidence_n));
    end if;

    -- 6) 지급량: 기본 보상과 하루 남은 한도 중 작은 값
    v_daily := private.daily_feedback_food(v_user_id, v_today);
    select count(*) into v_today_count
    from public.feedbacks where user_id = v_user_id and submitted_kst_date = v_today;
    v_award := greatest(0, least(private.feedback_base_food(v_evidence_n), 60 - v_daily));

    -- 7) 응답 수: 글 반영 직전·직후 (같은 KST 접수일 기준 공통 집계)
    v_before := private.slot_response_count(v_today, v_sensor_no, v_slot);
    v_after  := v_before + 1;

    select food_balance into v_food from public.pets where user_id = v_user_id;
    if v_award > 0 then
        v_grants := jsonb_build_array(jsonb_build_object('reason', 'FEEDBACK', 'food', v_award));
    end if;

    v_result := jsonb_build_object(
        'feedbackId',               v_feedback_id,
        'sensorNo',                 v_sensor_no,
        'collectionDate',           v_date,
        'slotStartHour',            v_slot,
        'submittedAt',              v_submitted_at,
        'evidenceCount',            v_evidence_n,
        'todayCount',               v_today_count + 1,
        'awardedFood',              v_award,
        'dailyFeedbackFoodGranted', v_daily + v_award,
        'responseBefore',           v_before,
        'responseAfter',            v_after,
        'grants',                   v_grants,
        'foodBalance',              v_food + v_award,
        'replayed',                 false
    );

    insert into public.feedbacks (
        feedback_id, user_id, sensor_no, collection_date, slot_start_hour,
        felt_temp, felt_humidity, issues, memo, evidence_count,
        submitted_at, submitted_kst_date, awarded_food, response_before, response_after,
        input_fingerprint, result
    ) values (
        v_feedback_id, v_user_id, v_sensor_no, v_date, v_slot,
        v_felt_temp, v_felt_humidity, v_issues, v_memo, v_evidence_n,
        v_submitted_at, v_today, v_award, v_before, v_after,
        v_fingerprint, v_result
    );

    insert into public.feedback_evidence (feedback_id, collection_id)
    select v_feedback_id, unnest(v_evidence);

    -- 쓴 직후 공통 집계를 다시 읽어 확인한다. 어긋나면 전부 되돌린다 (일부만 남지 않게)
    if private.slot_response_count(v_today, v_sensor_no, v_slot) <> v_after then
        raise exception 'responseAfter 불일치 (sensor %, slot %)', v_sensor_no, v_slot;
    end if;

    if v_award > 0 then
        perform private.grant_food(v_user_id, v_feedback_id, 'FEEDBACK', v_award);
    end if;

    return v_result;
end;
$$;

-- ============================================================
-- 6. getAnalysisInputs({asOfDate}) → {samples, feedbacks, responseCounts} (§12)
--    세 배열을 한 번의 호출(같은 스냅샷)에서 읽는다.
--      - samples        : 센서·측정 시각별 고유 환경 표본 (measuredAt 이 KST 14일 안)
--      - feedbacks      : FeedbackRow{feedbackId, sensorNo, collectionDate, slotStartHour, feltTemp, feltHumidity, issues}
--      - responseCounts : SlotResponseCount{sensorNo, slotStartHour, responseN, needsFeedback} 34×4행
--    실패: INVALID_INPUT (asOfDate 없음)
-- ============================================================
create or replace function public.get_analysis_inputs(p_as_of_date date)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_from timestamptz;
    v_to   timestamptz;
begin
    if p_as_of_date is null then
        perform private.app_error('INVALID_INPUT', 400, 'asOfDate(YYYY-MM-DD)가 필요합니다');
    end if;

    -- KST [조회일-13일 00:00, 조회일+1일 00:00)
    v_from := (p_as_of_date - 13)::timestamp at time zone 'Asia/Seoul';
    v_to   := (p_as_of_date + 1)::timestamp at time zone 'Asia/Seoul';

    return jsonb_build_object(
        'samples', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'sensorNo',     m.sensor_no,
                       'measuredAt',   m.measured_at,
                       'temperatureC', m.temperature_c,
                       'humidityRh',   m.humidity_rh
                   ) order by m.sensor_no, m.measured_at)
            from public.measurements m
            where m.measured_at >= v_from and m.measured_at < v_to
        ), '[]'::jsonb),
        'feedbacks', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'feedbackId',     f.feedback_id,
                       'sensorNo',       f.sensor_no,
                       'collectionDate', f.collection_date,
                       'slotStartHour',  f.slot_start_hour,
                       'feltTemp',       f.felt_temp,
                       'feltHumidity',   f.felt_humidity,
                       'issues',         to_jsonb(f.issues)
                   ) order by f.sensor_no, f.slot_start_hour, f.collection_date, f.submitted_at)
            from public.feedbacks f
            where f.collection_date between p_as_of_date - 13 and p_as_of_date
        ), '[]'::jsonb),
        'responseCounts', (
            select jsonb_agg(jsonb_build_object(
                       'sensorNo',      r.sensor_no,
                       'slotStartHour', r.slot_start_hour,
                       'responseN',     r.response_n,
                       'needsFeedback', r.needs_feedback
                   ) order by r.sensor_no, r.slot_start_hour)
            from private.slot_response_counts(p_as_of_date) r
        )
    );
end;
$$;

-- ============================================================
-- 7. 권한과 설명
-- ============================================================
revoke all on function public.submit_feedback(jsonb)                 from public;
revoke all on function public.get_feedback_slots(uuid, integer)      from public;

grant execute on function public.submit_feedback(jsonb)              to anon, authenticated;
grant execute on function public.get_feedback_slots(uuid, integer)   to anon, authenticated;

comment on function public.submit_feedback(jsonb) is
    'submitFeedback (§09). p_input = 계약서 §09 요청 JSON. 반환: FeedbackResult. 실패: INVALID_INPUT, ID_CONFLICT, USER_NOT_FOUND, FEEDBACK_EXPIRED, FEEDBACK_EXISTS, NOT_ELIGIBLE';
comment on function public.get_feedback_slots(uuid, integer) is
    'getFeedbackSlots (§09). 서버 기준 오늘(KST)의 본인 근거 시간대. 실패: INVALID_INPUT, USER_NOT_FOUND';
comment on function public.get_analysis_inputs(date) is
    'getAnalysisInputs (§12). 조회일 포함 최근 KST 14일의 samples·feedbacks·responseCounts. 실패: INVALID_INPUT';
