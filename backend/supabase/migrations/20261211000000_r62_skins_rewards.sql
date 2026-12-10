-- 계약 v1.5.1-r6.2
--   1. 스킨 50종(SSR 10·SR 15·R 25)과 성급(0~3). 기존 21개 코드·보유·착용·재전송 기록은 그대로 둔다.
--      뽑기는 매회 30개, 3성 스킨은 후보에서 제외하고 후보가 있는 등급끼리 5:25:70 비율로 다시 나눈다.
--      같은 스킨을 다시 뽑으면 1성→2성→3성으로 자동 상승한다. 50종 모두 3성이면 ALL_OWNED(차감 없음).
--   2. 음영지역: KST 00·03·…·21시 경계마다 직전 3시간(측정 시각 기준, 경계까지 저장된 표본)의
--      센서별 고유 측정 수 하위 5곳으로 고정한다. 0건 센서 포함, 동률은 센서 번호순.
--   3. 수집 보상: 센서별 오늘 첫 기여 5개, 일반 5회당 3개, 음영 5회당 10개.
--   4. 피드백 보상: 근거 1건 이상이면 사진 없이 20개, 사진 1장이면 30개. 하루 상한 없음.
begin;

-- ============================================================
-- 1. 스킨 목록과 등급
-- ============================================================
create or replace function private.costume_rarity(p_code text) returns text
language sql immutable set search_path = pg_catalog as $$
    select case
        when p_code = any(array['FIRE_BREATH','STAR','CAPTAIN','BAT','SUPER','ORANGE_GI','LION_UNIFORM',
                                'CLOUD_CLOAK','LOUIS_XIV','GAKURAN']) then 'SSR'
        when p_code = any(array['CROWN','DETECTIVE','ELVIS','FREDDIE','MJ','TOKKO','SANTA','ELF','PUMPKIN',
                                'HAKAMA','SILK_COAT','CAPE','NINJA','GHOST','WHITE_TUX']) then 'SR'
        when p_code = any(array['ASTRONAUT','FARMER','BEEKEEPER','BUSINESS','KARATE','REAPER','POLICE',
                                'SOLDIER','FIREFIGHTER','ATTENDANT','AVIATOR','SPROUT','CHEF','WADERS','DIVER',
                                'RESEARCHER','DOCTOR','GOWN_BLUE','RIBBON','HANBOK_M','HANBOK_F','ORANGE_COAT',
                                'BLUE_SILK_COAT','VARSITY','STEALTH']) then 'R'
    end
$$;

create or replace function private.costume_catalog() returns text[]
language sql immutable set search_path = pg_catalog as $$
    select array['FIRE_BREATH','STAR','CAPTAIN','BAT','SUPER','ORANGE_GI','LION_UNIFORM','CLOUD_CLOAK',
                 'LOUIS_XIV','GAKURAN',
                 'CROWN','DETECTIVE','ELVIS','FREDDIE','MJ','TOKKO','SANTA','ELF','PUMPKIN','HAKAMA',
                 'SILK_COAT','CAPE','NINJA','GHOST','WHITE_TUX',
                 'ASTRONAUT','FARMER','BEEKEEPER','BUSINESS','KARATE','REAPER','POLICE','SOLDIER',
                 'FIREFIGHTER','ATTENDANT','AVIATOR','SPROUT','CHEF','WADERS','DIVER','RESEARCHER','DOCTOR',
                 'GOWN_BLUE','RIBBON','HANBOK_M','HANBOK_F','ORANGE_COAT','BLUE_SILK_COAT','VARSITY','STEALTH']::text[]
$$;

alter table public.owned_costumes
    drop constraint owned_costumes_costume_check,
    add constraint owned_costumes_costume_check check (costume = any(private.costume_catalog())),
    add column stars smallint not null default 0 check (stars between 0 and 3);

create or replace function private.pet_state(p_user_id uuid)
returns jsonb
language sql
stable
set search_path = public
as $$
    select jsonb_build_object(
        'level',           p.level,
        'progress',        p.progress,
        'foodBalance',     p.food_balance,
        'stage',           private.stage_for_level(p.level),
        'drawCount',       p.draw_count,
        'nextDrawCost',    30,
        'ownedCostumes',   coalesce((
            select jsonb_agg(c.costume order by c.acquired_at, c.costume)
            from public.owned_costumes c where c.user_id = p.user_id
        ), '[]'::jsonb),
        'costumeStars',    coalesce((
            select jsonb_object_agg(c.costume, c.stars)
            from public.owned_costumes c where c.user_id = p.user_id
        ), '{}'::jsonb),
        'equippedCostume', p.equipped_costume
    )
    from public.pets p
    where p.user_id = p_user_id;
$$;

create or replace function public.draw_costume(p_user_id uuid, p_request_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_input   jsonb := jsonb_build_object('kind', 'DRAW');
    v_replay  jsonb;
    v_pet     public.pets;
    v_cost    constant bigint := 30;
    v_total   integer;
    v_rarities text[];
    v_pick    double precision;
    v_rarity  text;
    v_drawn   text;
    v_stars   integer;
begin
    v_replay := private.begin_pet_request(p_user_id, p_request_id, v_input);
    if v_replay is not null then
        return v_replay;
    end if;

    select * into v_pet from public.pets where user_id = p_user_id;

    if v_pet.level < 16 then
        perform private.app_error('LEVEL_LOCKED', 403, '성체(Lv 16)부터 뽑기를 할 수 있습니다');
    end if;

    -- 미보유 또는 0~2성 스킨만 후보. 후보가 있는 등급끼리 원래 비율(SSR 5 : SR 25 : R 70)로 나눈다.
    select coalesce(array_agg(distinct private.costume_rarity(c)), array[]::text[]) into v_rarities
    from unnest(private.costume_catalog()) c
    where coalesce((select o.stars from public.owned_costumes o
                    where o.user_id = p_user_id and o.costume = c), -1) < 3;

    v_total := case when 'SSR' = any(v_rarities) then 5 else 0 end
             + case when 'SR'  = any(v_rarities) then 25 else 0 end
             + case when 'R'   = any(v_rarities) then 70 else 0 end;
    if v_total = 0 then
        perform private.app_error('ALL_OWNED', 409, '모든 스킨이 이미 3성입니다');
    end if;
    if v_pet.food_balance < v_cost then
        perform private.app_error('INSUFFICIENT_FOOD', 400, '뽑기 비용만큼 먹이가 없습니다');
    end if;

    v_pick := random() * v_total;
    if 'SSR' = any(v_rarities) and v_pick < 5 then
        v_rarity := 'SSR';
    elsif 'SR' = any(v_rarities)
          and v_pick < (case when 'SSR' = any(v_rarities) then 5 else 0 end) + 25 then
        v_rarity := 'SR';
    elsif 'R' = any(v_rarities) then
        v_rarity := 'R';
    elsif 'SR' = any(v_rarities) then
        v_rarity := 'SR';
    else
        v_rarity := 'SSR';
    end if;

    select c into v_drawn
    from unnest(private.costume_catalog()) c
    where private.costume_rarity(c) = v_rarity
      and coalesce((select o.stars from public.owned_costumes o
                    where o.user_id = p_user_id and o.costume = c), -1) < 3
    order by random()
    limit 1;

    insert into public.owned_costumes as o (user_id, costume, stars) values (p_user_id, v_drawn, 0)
    on conflict (user_id, costume) do update set stars = least(3, o.stars + 1)
    returning stars into v_stars;

    update public.pets
    set food_balance = food_balance - v_cost, draw_count = draw_count + 1, updated_at = now()
    where user_id = p_user_id;

    return private.finish_pet_request(p_user_id, p_request_id, v_input, jsonb_build_object(
        'pet',          private.pet_state(p_user_id),
        'drawnCostume', v_drawn,
        'rarity',       v_rarity,
        'starsAfter',   v_stars,
        'spentFood',    v_cost,
        'replayed',     false
    ));
end;
$$;

-- ============================================================
-- 2. 음영지역: 3시간 고정 구간
-- ============================================================
create or replace function private.shadow_window_start(p_at timestamptz) returns timestamptz
language sql stable set search_path = pg_catalog as $$
    select (date_trunc('hour', p_at at time zone 'Asia/Seoul')
            - make_interval(hours => extract(hour from p_at at time zone 'Asia/Seoul')::integer % 3))
           at time zone 'Asia/Seoul'
$$;

-- 구간 시작 직전 3시간 [시작−3h, 시작)의 측정 수(경계까지 저장된 표본만). 0건 센서 포함, 하위 5곳.
create or replace function private.shadow_window_sites(p_at timestamptz)
returns table (sensor_no integer, unique_measurements bigint)
language sql stable set search_path = public as $$
    with w as (select private.shadow_window_start(p_at) as s)
    select s.sensor_no, count(m.measured_at)
    from public.sensors s
    cross join w
    left join public.measurements m
           on m.sensor_no = s.sensor_no
          and m.measured_at >= w.s - interval '3 hours' and m.measured_at < w.s
          and m.stored_at <= w.s
    group by s.sensor_no
    order by count(m.measured_at), s.sensor_no
    limit 5
$$;

create or replace function private.shadow_sensor_nos_at(p_at timestamptz) returns integer[]
language sql stable set search_path = public as $$
    select array_agg(sensor_no order by unique_measurements, sensor_no) from private.shadow_window_sites(p_at)
$$;

create or replace function private.shadow_sensor_nos() returns integer[]
language sql stable set search_path = public as $$
    select private.shadow_sensor_nos_at(now())
$$;

create or replace function public.get_shadow_sites()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select jsonb_build_object(
        'sites', (
            select jsonb_agg(jsonb_build_object('sensorNo', sensor_no, 'uniqueMeasurements', unique_measurements)
                             order by unique_measurements, sensor_no)
            from private.shadow_window_sites(now())
        ),
        'updatedAt', private.shadow_window_start(now())
    );
$$;

comment on function public.get_shadow_sites() is
    'getShadowSites (§07 r6.2). 현재 3시간 구간의 음영 5곳, 직전 구간 측정 수, 구간 시작 시각';

-- ============================================================
-- 3. 수집 보상 5·3·10 과 수집 시각 구간의 음영 판정
-- ============================================================
create or replace function public.commit_collection(p_input jsonb, p_test boolean default false)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    m                    jsonb := p_input -> 'measurement';
    v_fingerprint        text  := md5(p_input::text);
    v_collection_id      uuid;
    v_user_id            uuid;
    v_window_id          uuid;
    v_window_start       timestamptz;
    v_candidate          integer;
    v_sensor_no          integer;
    v_mac                text;
    v_measured_at        timestamptz;
    v_collected_at       timestamptz;
    v_rssi               integer;
    v_temp               numeric;
    v_humidity           numeric;
    v_co2                integer;
    v_eco2               integer;
    v_aqi                integer;
    v_tvoc               integer;
    v_route              text;
    v_public_id          bigint;
    v_sensor             public.sensors;
    v_prev               record;
    v_replay             boolean;
    v_is_shadow          boolean;
    v_added              boolean;
    v_credited           boolean := false;
    v_first_day          boolean := false;
    v_today              date := private.kst_date(now());
    v_day                date;
    v_today_normal       bigint;
    v_today_shadow       bigint;
    v_group_count        bigint;
    v_grants             jsonb := '[]'::jsonb;
    v_grant              jsonb;
    v_result             jsonb;
begin
    -- ── 입력 해석 ──────────────────────────────────────────────
    begin
        v_collection_id := (p_input ->> 'collectionId')::uuid;
        v_user_id       := (p_input ->> 'userId')::uuid;
        v_window_id     := (p_input ->> 'windowId')::uuid;
        v_window_start  := (p_input ->> 'windowStartAt')::timestamptz;
        v_candidate     := (p_input ->> 'candidateSensorNo')::integer;
        v_route         := p_input ->> 'publicRoute';
        v_public_id     := (p_input ->> 'publicId')::bigint;
        v_sensor_no     := (m ->> 'sensorNo')::integer;
        v_mac           := m ->> 'sensorMac';
        v_measured_at   := (m ->> 'measuredAt')::timestamptz;
        v_collected_at  := (m ->> 'collectedAt')::timestamptz;
        v_rssi          := (m ->> 'rssiDbm')::integer;
        v_temp          := (m ->> 'temperatureC')::numeric;
        v_humidity      := (m ->> 'humidityRh')::numeric;
        v_co2           := (m ->> 'co2Ppm')::integer;
        v_eco2          := (m ->> 'eco2Ppm')::integer;
        v_aqi           := (m ->> 'aqi')::integer;
        v_tvoc          := (m ->> 'tvocPpb')::integer;
    exception when others then
        perform private.app_error('INVALID_INPUT', 400, '입력 형식이 올바르지 않습니다: ' || sqlerrm);
    end;

    -- ── 입력 검사 (§04, §05, §06) ─────────────────────────────
    if v_collection_id is null or v_user_id is null or v_window_id is null or v_window_start is null
       or v_sensor_no is null or v_mac is null or v_measured_at is null
       or v_collected_at is null or v_rssi is null or v_route is null then
        perform private.app_error('INVALID_INPUT', 400, '필수 값이 없습니다');
    end if;

    select * into v_sensor from public.sensors where sensor_no = v_sensor_no;
    if not found or (v_candidate is not null and v_candidate not between 1 and 34) then
        perform private.app_error('INVALID_INPUT', 400, '등록되지 않은 센서 번호입니다');
    end if;
    if v_rssi < -85 then
        perform private.app_error('INVALID_INPUT', 400, 'RSSI가 -85 dBm보다 약합니다');
    end if;
    if v_collected_at < v_window_start or v_collected_at >= v_window_start + interval '10 seconds' then
        perform private.app_error('INVALID_INPUT', 400, 'collectedAt이 해당 10초 구간 밖입니다');
    end if;

    if v_route = 'UPLOADED' then
        if (v_public_id is null and not coalesce(p_test, false)) or v_public_id <= 0 then
            perform private.app_error('INVALID_INPUT', 400, 'UPLOADED 기록에는 양의 정수 publicId가 필요합니다');
        end if;
    elsif v_route = 'TEMP_UNAVAILABLE' then
        if v_public_id is not null or not v_sensor.temp_humidity_unavailable then
            perform private.app_error('INVALID_INPUT', 400, 'TEMP_UNAVAILABLE은 31·32번에만, publicId 없이 사용합니다');
        end if;
    else
        perform private.app_error('INVALID_INPUT', 400, 'publicRoute는 UPLOADED 또는 TEMP_UNAVAILABLE입니다');
    end if;

    -- 31·32 는 온습도를 저장하지 않는다. 연구실 센서는 습도·AQI·TVOC 가 없다.
    if v_sensor.temp_humidity_unavailable then
        v_temp := null;
        v_humidity := null;
    elsif v_temp is null or v_temp not between -30 and 50 then
        perform private.app_error('INVALID_INPUT', 400, '온도는 -30~50℃여야 합니다');
    end if;
    if not v_sensor.is_course_sensor then
        v_humidity := null;
        v_aqi := null;
        v_tvoc := null;
    elsif not v_sensor.temp_humidity_unavailable
          and (v_humidity is null or v_humidity not between 0 and 100) then
        perform private.app_error('INVALID_INPUT', 400, '습도는 0~100%여야 합니다');
    end if;
    if v_sensor.is_course_sensor then
        if v_eco2 is null or v_eco2 not between 400 and 5000 or v_co2 is not null then
            perform private.app_error('INVALID_INPUT', 400, '수업용 센서는 eco2Ppm(400~5000)만 보냅니다');
        end if;
    else
        if v_co2 is null or v_co2 not between 400 and 5000 or v_eco2 is not null then
            perform private.app_error('INVALID_INPUT', 400, '연구실 센서는 co2Ppm(400~5000)만 보냅니다');
        end if;
    end if;

    if not exists (select 1 from public.users where user_id = v_user_id) then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;

    -- ── 테스트 모드: 테스트 공간에만 저장 (DC-7) ───────────────
    if coalesce(p_test, false) then
        select normal, shadow into v_today_normal, v_today_shadow from private.daily_counts(v_user_id, v_today);
        select input_fingerprint into v_prev from public.test_collections where collection_id = v_collection_id;
        v_replay := found;
        if v_replay and v_prev.input_fingerprint <> v_fingerprint then
            perform private.app_error('ID_CONFLICT', 409, '이미 다른 내용에 사용한 collectionId입니다');
        end if;

        insert into public.test_collections (collection_id, user_id, input, input_fingerprint)
        values (v_collection_id, v_user_id, p_input, v_fingerprint)
        on conflict (collection_id) do nothing;

        return (
            select jsonb_build_object(
                'collectionId',     v_collection_id,
                'credited',         false,
                'isShadowBefore',   false,
                'measurementAdded', false,
                'grants',           '[]'::jsonb,
                'foodBalance',      p.food_balance,
                'normalRemainder',  v_today_normal % 5,
                'shadowRemainder',  v_today_shadow % 5,
                'replayed',         v_replay
            )
            from public.users u join public.pets p using (user_id)
            where u.user_id = v_user_id
        );
    end if;

    -- ── 운영: 한 건씩 처리 ────────────────────────────────────
    perform pg_advisory_xact_lock(hashtext('cet.commit_collection'));

    -- 1) 재전송
    select input_fingerprint, result into v_prev from public.collections where collection_id = v_collection_id;
    if found then
        if v_prev.input_fingerprint <> v_fingerprint then
            perform private.app_error('ID_CONFLICT', 409, '이미 다른 내용에 사용한 collectionId입니다');
        end if;
        return v_prev.result || jsonb_build_object('replayed', true);
    end if;

    -- 2) 저장 직전 음영 여부
    v_is_shadow := v_sensor_no = any (private.shadow_sensor_nos_at(v_collected_at));

    -- 3) 환경 측정
    insert into public.measurements (
        sensor_no, measured_at, temperature_c, humidity_rh, co2_ppm, eco2_ppm, aqi, tvoc_ppb, first_collection_id
    ) values (
        v_sensor_no, v_measured_at, v_temp, v_humidity, v_co2, v_eco2, v_aqi, v_tvoc, v_collection_id
    )
    on conflict (sensor_no, measured_at) do nothing;
    v_added := found;

    if v_added then
        update public.sensors set unique_measurements = unique_measurements + 1 where sensor_no = v_sensor_no;
    end if;

    -- 4) 기여 인정
    v_credited := v_candidate is not null and v_sensor_no = v_candidate
        and not exists (
            select 1 from public.collections c
            where c.user_id = v_user_id and c.credited
              and (c.window_id = v_window_id
                   -- 다른 폰의 구간과 겹침: [시작, 시작+10초) 끼리 비교
                   or (c.window_start_at < v_window_start + interval '10 seconds'
                       and v_window_start < c.window_start_at + interval '10 seconds')
                   or (c.sensor_no = v_sensor_no and c.measured_at = v_measured_at))
        );

    v_day := private.kst_date(v_collected_at);
    select normal, shadow into v_today_normal, v_today_shadow
    from private.daily_counts(v_user_id, v_today);

    -- 5) 보상 계산 (지급은 기록 저장 후)
    if v_credited then
        v_first_day := not exists (
            select 1 from public.first_sensor_days
            where user_id = v_user_id and sensor_no = v_sensor_no
              and kst_date = private.kst_date(v_collected_at)
        );

        if v_is_shadow then
            update public.users set shadow_total = shadow_total + 1
            where user_id = v_user_id;
        else
            update public.users set normal_total = normal_total + 1
            where user_id = v_user_id;
        end if;

        if v_first_day then
            v_grants := v_grants || jsonb_build_array(jsonb_build_object('reason', 'FIRST_SENSOR_DAY', 'food', 5));
        end if;
        if v_day = v_today then
            if v_is_shadow then
                v_today_shadow := v_today_shadow + 1;
                v_group_count := v_today_shadow;
            else
                v_today_normal := v_today_normal + 1;
                v_group_count := v_today_normal;
            end if;
        else
            -- 지연 전송도 원래 수집일 기준으로 보상한다.
            select 1 + case when v_is_shadow then shadow else normal end into v_group_count
            from private.daily_counts(v_user_id, v_day);
        end if;
        if v_group_count % 5 = 0 then
            v_grants := v_grants || jsonb_build_array(
                case when v_is_shadow
                     then jsonb_build_object('reason', 'SHADOW_FIVE', 'food', 10)
                     else jsonb_build_object('reason', 'NORMAL_FIVE', 'food', 3)
                end);
        end if;
    end if;

    -- 6) 저장: 기록 → 첫 기여 → 지급
    v_result := (
        select jsonb_build_object(
            'collectionId',     v_collection_id,
            'credited',         v_credited,
            'isShadowBefore',   v_is_shadow,
            'measurementAdded', v_added,
            'grants',           v_grants,
            'foodBalance',      p.food_balance
                                + coalesce((select sum((g ->> 'food')::integer)
                                            from jsonb_array_elements(v_grants) g), 0),
            'normalRemainder',  v_today_normal % 5,
            'shadowRemainder',  v_today_shadow % 5,
            'replayed',         false
        )
        from public.users u join public.pets p using (user_id)
        where u.user_id = v_user_id
    );

    insert into public.collections (
        collection_id, user_id, window_id, window_start_at, candidate_sensor_no,
        sensor_no, sensor_mac, measured_at, collected_at, rssi_dbm,
        temperature_c, humidity_rh, co2_ppm, eco2_ppm, aqi, tvoc_ppb,
        public_route, public_id, credited, is_shadow_before, measurement_added,
        input_fingerprint, result
    ) values (
        v_collection_id, v_user_id, v_window_id, v_window_start, v_candidate,
        v_sensor_no, v_mac, v_measured_at, v_collected_at, v_rssi,
        v_temp, v_humidity, v_co2, v_eco2, v_aqi, v_tvoc,
        v_route, v_public_id, v_credited, v_is_shadow, v_added,
        v_fingerprint, v_result
    );

    if v_first_day then
        insert into public.first_sensor_days (user_id, sensor_no, kst_date, collection_id)
        values (v_user_id, v_sensor_no, private.kst_date(v_collected_at), v_collection_id);
    end if;

    for v_grant in select * from jsonb_array_elements(v_grants) loop
        perform private.grant_food(v_user_id, v_collection_id, v_grant ->> 'reason', (v_grant ->> 'food')::integer);
    end loop;

    return v_result;
end;
$$;

-- ============================================================
-- 4. 피드백 보상 20·30, 하루 상한 없음
-- ============================================================
alter table public.feedbacks
    drop constraint feedbacks_awarded_food_r4,
    add constraint feedbacks_awarded_food_r62 check (awarded_food between 0 and 30);

create or replace function public.get_feedback_slots(p_user_id uuid, p_sensor_no integer)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_today  date := private.kst_date(now());
begin
    if p_user_id is null or not exists (select 1 from public.sensors where sensor_no = p_sensor_no) then
        perform private.app_error('INVALID_INPUT', 400, 'userId와 등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if not exists (select 1 from public.users where user_id = p_user_id) then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;

    return jsonb_build_object(
        'collectionDate', v_today,
        'slots', coalesce((
            select jsonb_agg(jsonb_build_object(
                       'slotStartHour',        x.slot,
                       'evidenceCount',        coalesce(x.posted_evidence, x.evidence),
                       'alreadySubmitted',     x.posted_evidence is not null,
                       'canSubmit',            x.posted_evidence is null and x.evidence >= 1,
                       'previewFood',          case when x.posted_evidence is null and x.evidence >= 1
                                                    then 20
                                                    else 0 end,
                       'previewFoodWithPhoto', case when x.posted_evidence is null and x.evidence >= 1
                                                    then 30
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
    v_award := case when v_photo_key is null then 20 else 30 end;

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

commit;
