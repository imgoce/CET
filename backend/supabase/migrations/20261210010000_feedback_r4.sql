-- ============================================================
-- 계약 v1.5.1-r4 §09·§12·§14 · 요구사항 FB-1~3, RW-4, RW-5, AG-1, FQ-1
-- 피드백 개정
--   1. 하루 전체를 KST 3시간씩 8구간(0·3·6·9·12·15·18·21)으로 나눈다. 집계는 34곳 × 8구간 = 272행.
--   2. 본인 유효 근거 1건부터 제출할 수 있다.
--   3. 기본 보상: 1~29건 3 + floor(3N/10), 30~59건 12, 60~89건 15, 90건 이상 18.
--      글에 사진 한 장이 연결되면 +2. 실제 지급 = min(기본 + 사진, 60 − 당일 받은 피드백 먹이).
--   4. 현장 사진 한 장: Storage 버킷 feedback-photos, 키 = '{userId}/{feedbackId}.jpg'.
--      앱이 올린 뒤 그 키로 제출한다. 게시가 확정된 사진은 덮어쓰거나 지울 수 없다.
--      게시판 BoardPost 에 photoKey 를 싣고, Java 어댑터가 공개 열람 URL(photoUrl)로 바꾼다.
-- ============================================================

-- ============================================================
-- 1. 시간대: 00:00 은 새 수집일의 00~03시, 23:59 는 당일 21~24시
-- ============================================================
create or replace function private.slot_start_hour(p_ts timestamptz)
returns integer
language sql
immutable
as $$
    select (extract(hour from p_ts at time zone 'Asia/Seoul')::integer / 3) * 3;
$$;

create or replace function private.valid_slot(p_slot integer)
returns boolean
language sql
immutable
as $$
    select p_slot is not null and p_slot between 0 and 21 and p_slot % 3 = 0;
$$;

-- 근거 건수 → 기본 보상 (0건은 0)
create or replace function private.feedback_base_food(p_evidence integer)
returns integer
language sql
immutable
as $$
    select case
        when p_evidence >= 90 then 18
        when p_evidence >= 60 then 15
        when p_evidence >= 30 then 12
        when p_evidence >= 1  then 3 + (3 * p_evidence) / 10
        else 0
    end;
$$;

-- 표의 4구간·30건 제약을 새 계약으로 바꾼다 (자동 이름이라 정의로 찾는다)
do $$
declare
    r record;
begin
    for r in
        select c.conrelid::regclass as tbl, c.conname
        from pg_constraint c
        where c.contype = 'c'
          and c.conrelid in ('public.feedbacks'::regclass, 'public.quest_prompts'::regclass)
          and (pg_get_constraintdef(c.oid) like '%slot_start_hour%'
               or pg_get_constraintdef(c.oid) like '%evidence_count%'
               or pg_get_constraintdef(c.oid) like '%awarded_food%')
    loop
        execute format('alter table %s drop constraint %I', r.tbl, r.conname);
    end loop;
end;
$$;

alter table public.feedbacks
    add constraint feedbacks_slot_start_hour_r4 check (slot_start_hour between 0 and 21 and slot_start_hour % 3 = 0),
    add constraint feedbacks_evidence_count_r4  check (evidence_count >= 1),
    add constraint feedbacks_awarded_food_r4    check (awarded_food between 0 and 20);

alter table public.quest_prompts
    add constraint quest_prompts_slot_start_hour_r4 check (slot_start_hour between 0 and 21 and slot_start_hour % 3 = 0);

-- 글에 연결한 사진 키 (최대 1장). 사진 한 장은 한 글에만 쓰인다
alter table public.feedbacks add column photo_key text unique;

-- ============================================================
-- 2. 공통 SQL 집계: 34곳 × 8구간
-- ============================================================
create or replace function private.slot_response_counts(p_as_of date)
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
    cross join generate_series(0, 21, 3) as h(slot)
    left join (
        select f.sensor_no, f.slot_start_hour, count(*) as n
        from public.feedbacks f
        where f.collection_date between p_as_of - 13 and p_as_of
        group by f.sensor_no, f.slot_start_hour
    ) c on c.sensor_no = s.sensor_no and c.slot_start_hour = h.slot
    order by s.sensor_no, h.slot;
$$;

-- ============================================================
-- 3. 사진 저장소 (Supabase Storage)
--    공개 읽기 버킷. 앱은 publishable key(anon)로 올리고, 아래 정책이 키 모양과 게시 여부를 확인한다.
-- ============================================================
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('feedback-photos', 'feedback-photos', true, 5242880, array['image/jpeg'])
on conflict (id) do nothing;

-- '{userId}/{feedbackId}.jpg' 이고, 등록된 사용자이며, 아직 어떤 글에도 연결되지 않은 키만 쓰기·삭제 가능
create or replace function public.feedback_photo_writable(p_name text)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select p_name ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.jpg$'
       and exists (select 1 from public.users u where u.user_id::text = split_part(p_name, '/', 1))
       and not exists (select 1 from public.feedbacks f where f.photo_key = p_name);
$$;

revoke all on function public.feedback_photo_writable(text) from public;
grant execute on function public.feedback_photo_writable(text) to anon, authenticated;

drop policy if exists feedback_photos_insert on storage.objects;
drop policy if exists feedback_photos_update on storage.objects;
drop policy if exists feedback_photos_delete on storage.objects;
drop policy if exists feedback_photos_select on storage.objects;

create policy feedback_photos_select on storage.objects
    for select to anon, authenticated
    using (bucket_id = 'feedback-photos');
create policy feedback_photos_insert on storage.objects
    for insert to anon, authenticated
    with check (bucket_id = 'feedback-photos' and public.feedback_photo_writable(name));
create policy feedback_photos_update on storage.objects
    for update to anon, authenticated
    using (bucket_id = 'feedback-photos' and public.feedback_photo_writable(name))
    with check (bucket_id = 'feedback-photos' and public.feedback_photo_writable(name));
create policy feedback_photos_delete on storage.objects
    for delete to anon, authenticated
    using (bucket_id = 'feedback-photos' and public.feedback_photo_writable(name));

-- ============================================================
-- 4. getFeedbackSlots: 8구간, 근거 1건부터, 사진 유무별 예상 지급량
-- ============================================================
create or replace function public.get_feedback_slots(p_user_id uuid, p_sensor_no integer)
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
                       'slotStartHour',        x.slot,
                       'evidenceCount',        coalesce(x.posted_evidence, x.evidence),
                       'alreadySubmitted',     x.posted_evidence is not null,
                       'canSubmit',            x.posted_evidence is null and x.evidence >= 1,
                       'previewFood',          case when x.posted_evidence is null and x.evidence >= 1
                                                    then least(private.feedback_base_food(x.evidence), v_left)
                                                    else 0 end,
                       'previewFoodWithPhoto', case when x.posted_evidence is null and x.evidence >= 1
                                                    then least(private.feedback_base_food(x.evidence) + 2, v_left)
                                                    else 0 end
                   ) order by x.slot)
            from (
                select h.slot,
                       (select count(*)::integer
                        from private.feedback_evidence_ids(p_user_id, p_sensor_no, v_today, h.slot)) as evidence,
                       (select f.evidence_count from public.feedbacks f
                        where f.user_id = p_user_id and f.sensor_no = p_sensor_no
                          and f.collection_date = v_today and f.slot_start_hour = h.slot) as posted_evidence
                from generate_series(0, 21, 3) as h(slot)
            ) x
            where x.evidence > 0 or x.posted_evidence is not null
        ), '[]'::jsonb)
    );
end;
$$;

-- ============================================================
-- 5. submitFeedback: 근거 1건부터, 새 보상, 사진 키 확인과 연결
--    판정 순서는 r3 와 같다. 사진 키는 '{userId}/{feedbackId}.jpg' 이고 Storage 에 올라와 있어야 한다.
-- ============================================================
create or replace function public.submit_feedback(p_input jsonb)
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
    v_photo_key      text := nullif(p_input ->> 'photoKey', '');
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

    -- 1) 재전송: 처음 결과를 돌려준다 (글·사진·지급 각 1회)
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
    if not private.valid_slot(v_slot) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 0, 3, 6, 9, 12, 15, 18, 21 중 하나입니다');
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
        v_memo := null;
    end if;
    if char_length(v_memo) > 100 then
        perform private.app_error('INVALID_INPUT', 400, '메모는 100자 이하입니다');
    end if;
    -- 사진 키: 이 사용자·이 피드백 UUID 로 올린 이미지여야 한다
    if v_photo_key is not null then
        if v_photo_key <> v_user_id::text || '/' || v_feedback_id::text || '.jpg'
           or not exists (select 1 from storage.objects o
                          where o.bucket_id = 'feedback-photos' and o.name = v_photo_key) then
            perform private.app_error('INVALID_INPUT', 400, '이 글에 연결할 수 없는 사진입니다. 사진을 다시 올려 주세요');
        end if;
    end if;

    -- 3) 수집일 = 오늘(KST 접수일)
    if v_date < v_today then
        perform private.app_error('FEEDBACK_EXPIRED', 400, '수집일이 지났습니다. 같은 날에만 제출할 수 있습니다');
    end if;
    if v_date > v_today then
        perform private.app_error('INVALID_INPUT', 400, '아직 오지 않은 수집일입니다');
    end if;

    perform private.lock_slot(v_sensor_no, v_slot);

    -- 4) 같은 묶음은 기기와 관계없이 글 1건
    if exists (select 1 from public.feedbacks
               where user_id = v_user_id and collection_date = v_date
                 and sensor_no = v_sensor_no and slot_start_hour = v_slot) then
        perform private.app_error('FEEDBACK_EXISTS', 409, '이 센서·시간대에는 이미 글을 썼습니다');
    end if;

    -- 5) 본인 근거 1건 이상
    select coalesce(array_agg(id), '{}') into v_evidence
    from private.feedback_evidence_ids(v_user_id, v_sensor_no, v_date, v_slot) id;
    v_evidence_n := cardinality(v_evidence);

    if v_evidence_n < 1 then
        perform private.app_error('NOT_ELIGIBLE', 403, '이 센서·시간대에 오늘 인정받은 수집 기록이 없습니다');
    end if;

    -- 6) 지급량: (기본 + 사진 보너스) 와 하루 남은 한도 중 작은 값
    v_daily := private.daily_feedback_food(v_user_id, v_today);
    select count(*) into v_today_count
    from public.feedbacks where user_id = v_user_id and submitted_kst_date = v_today;
    v_award := greatest(0, least(private.feedback_base_food(v_evidence_n)
                                 + case when v_photo_key is null then 0 else 2 end,
                                 60 - v_daily));

    -- 7) 응답 수 전후 (사진은 응답 수에 더하지 않는다)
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
        input_fingerprint, result, photo_key
    ) values (
        v_feedback_id, v_user_id, v_sensor_no, v_date, v_slot,
        v_felt_temp, v_felt_humidity, v_issues, v_memo, v_evidence_n,
        v_submitted_at, v_today, v_award, v_before, v_after,
        v_fingerprint, v_result, v_photo_key
    );

    insert into public.feedback_evidence (feedback_id, collection_id)
    select v_feedback_id, unnest(v_evidence);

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
-- 6. getFeedbackBoard: 8구간, 글마다 photoKey (어댑터가 photoUrl 로 바꾼다)
-- ============================================================
create or replace function public.get_feedback_board(p_sensor_no integer, p_slot_start_hour integer,
                                                     p_collection_date date default null)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_as_of     date := private.kst_date(now());
    v_from      timestamptz;
    v_to        timestamptz;
    v_site_name text;
begin
    select site_name into v_site_name from public.sensors where sensor_no = p_sensor_no;
    if v_site_name is null then
        perform private.app_error('INVALID_INPUT', 400, '등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if not private.valid_slot(p_slot_start_hour) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 0, 3, 6, 9, 12, 15, 18, 21 중 하나입니다');
    end if;

    v_from := (v_as_of - 13)::timestamp at time zone 'Asia/Seoul';
    v_to   := (v_as_of + 1)::timestamp at time zone 'Asia/Seoul';

    return jsonb_build_object(
        'asOfDate', v_as_of,
        'siteName', v_site_name,
        'days', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'collectionDate', d.collection_date,
                       'posts',          d.posts
                   ) order by d.collection_date desc)
            from (
                select f.collection_date,
                       jsonb_agg(jsonb_build_object(
                           'feedbackId',    f.feedback_id,
                           'submittedAt',   f.submitted_at,
                           'evidenceCount', f.evidence_count,
                           'feltTemp',      f.felt_temp,
                           'feltHumidity',  f.felt_humidity,
                           'issues',        to_jsonb(f.issues),
                           'memo',          f.memo,
                           'photoKey',      f.photo_key
                       ) order by f.submitted_at desc, f.feedback_id) as posts
                from public.feedbacks f
                where f.sensor_no = p_sensor_no
                  and f.slot_start_hour = p_slot_start_hour
                  and (p_collection_date is null or f.collection_date = p_collection_date)
                group by f.collection_date
            ) d
        ), '[]'::jsonb),
        'analysis', jsonb_build_object(
            'samples', coalesce((
                select jsonb_agg(jsonb_build_object(
                           'sensorNo',     m.sensor_no,
                           'measuredAt',   m.measured_at,
                           'temperatureC', m.temperature_c,
                           'humidityRh',   m.humidity_rh
                       ) order by m.measured_at)
                from public.measurements m
                where m.sensor_no = p_sensor_no
                  and m.measured_at >= v_from and m.measured_at < v_to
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
                       ) order by f.slot_start_hour, f.collection_date, f.submitted_at)
                from public.feedbacks f
                where f.sensor_no = p_sensor_no
                  and f.collection_date between v_as_of - 13 and v_as_of
            ), '[]'::jsonb),
            'responseCounts', (
                select jsonb_agg(jsonb_build_object(
                           'sensorNo',      r.sensor_no,
                           'slotStartHour', r.slot_start_hour,
                           'responseN',     r.response_n,
                           'needsFeedback', r.needs_feedback
                       ) order by r.slot_start_hour)
                from private.slot_response_counts(v_as_of) r
                where r.sensor_no = p_sensor_no
            )
        )
    );
end;
$$;

-- ============================================================
-- 7. 현장 의뢰 안내: 8구간
-- ============================================================
create or replace function public.claim_quest_prompt(p_user_id uuid, p_collection_date date,
                                                     p_sensor_no integer, p_slot_start_hour integer)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_now      timestamptz := now();
    v_today    date := private.kst_date(v_now);
    v_n        integer;
    v_inserted integer;
begin
    if p_user_id is null or p_collection_date is null then
        perform private.app_error('INVALID_INPUT', 400, 'userId, collectionDate가 필요합니다');
    end if;
    if p_sensor_no is null or not exists (select 1 from public.sensors where sensor_no = p_sensor_no) then
        perform private.app_error('INVALID_INPUT', 400, '등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if not private.valid_slot(p_slot_start_hour) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 0, 3, 6, 9, 12, 15, 18, 21 중 하나입니다');
    end if;

    perform 1 from public.users where user_id = p_user_id for update;
    if not found then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;
    perform private.lock_slot(p_sensor_no, p_slot_start_hour);

    v_n := private.slot_response_count(v_today, p_sensor_no, p_slot_start_hour);

    if p_collection_date <> v_today
       or private.slot_start_hour(v_now) is distinct from p_slot_start_hour
       or v_n >= 10 then
        return jsonb_build_object('show', false, 'responseN', v_n);
    end if;

    insert into public.quest_prompts (user_id, prompt_date, sensor_no, slot_start_hour, response_n)
    values (p_user_id, v_today, p_sensor_no, p_slot_start_hour, v_n)
    on conflict do nothing;
    get diagnostics v_inserted = row_count;

    return jsonb_build_object('show', v_inserted = 1, 'responseN', v_n);
end;
$$;

comment on function public.submit_feedback(jsonb) is
    'submitFeedback (§09 r4). 근거 1건부터, 사진 키(선택) 확인·연결. 실패: INVALID_INPUT, ID_CONFLICT, USER_NOT_FOUND, FEEDBACK_EXPIRED, FEEDBACK_EXISTS, NOT_ELIGIBLE';
comment on function public.get_feedback_slots(uuid, integer) is
    'getFeedbackSlots (§09 r4). 오늘(KST) 8구간 중 본인 근거가 있는 시간대, previewFood·previewFoodWithPhoto. 실패: INVALID_INPUT, USER_NOT_FOUND';
