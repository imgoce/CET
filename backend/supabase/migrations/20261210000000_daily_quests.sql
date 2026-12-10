-- 한국시간 수집일별 반복 보상. 기존 지급 이력과 누적 통계는 보존한다.
begin;

create index if not exists collections_credited_user_day_idx
    on public.collections (user_id, collected_at) where credited;

create or replace function private.daily_counts(p_user uuid, p_day date)
returns table (normal bigint, shadow bigint)
language sql stable set search_path = public as $$
    select count(*) filter (where not is_shadow_before), count(*) filter (where is_shadow_before)
    from public.collections
    where user_id = p_user and credited
      and collected_at >= (p_day::timestamp at time zone 'Asia/Seoul')
      and collected_at < ((p_day + 1)::timestamp at time zone 'Asia/Seoul');
$$;

create or replace function private.user_state(p_user_id uuid)
returns jsonb
language sql
stable
set search_path = public
as $$
    select jsonb_build_object(
        'userId',          u.user_id,
        'nickname',        u.nickname,
        'pet',             private.pet_state(u.user_id),
        'normalTotal',     u.normal_total,
        'shadowTotal',     u.shadow_total,
        'normalRemainder', d.normal % 5,
        'shadowRemainder', d.shadow % 5
    )
    from public.users u
    cross join private.daily_counts(u.user_id, private.kst_date(now())) d
    where u.user_id = p_user_id;
$$;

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
    v_is_shadow := v_sensor_no = any (private.shadow_sensor_nos());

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
            v_grants := v_grants || jsonb_build_array(jsonb_build_object('reason', 'FIRST_SENSOR_DAY', 'food', 2));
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
                     then jsonb_build_object('reason', 'SHADOW_FIVE', 'food', 2)
                     else jsonb_build_object('reason', 'NORMAL_FIVE', 'food', 1)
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

create or replace function public.get_daily_quests(p_user_id uuid)
returns jsonb language sql stable security definer set search_path = public as $$
    with today as (select private.kst_date(now()) as day)
    select jsonb_build_object(
        'day', day, 'normal', counts.normal, 'shadow', counts.shadow,
        'sites', (select jsonb_agg(sensor_no order by sensor_no) from public.sensors),
        'completedSites', coalesce((select jsonb_agg(sensor_no order by sensor_no)
            from public.first_sensor_days where user_id = p_user_id and kst_date = day), '[]'::jsonb),
        'firstFood', food.first_food, 'normalFood', food.normal_food,
        'shadowFood', food.shadow_food, 'feedbackFood', food.feedback_food
    )
    from today cross join lateral private.daily_counts(p_user_id, day) counts
    cross join lateral (
        select coalesce(sum(food) filter (where reason = 'FIRST_SENSOR_DAY'),0) first_food,
               coalesce(sum(food) filter (where reason = 'NORMAL_FIVE'),0) normal_food,
               coalesce(sum(food) filter (where reason = 'SHADOW_FIVE'),0) shadow_food,
               coalesce(sum(food) filter (where reason = 'FEEDBACK'),0) feedback_food
        from public.grants
        where user_id = p_user_id and granted_at >= (day::timestamp at time zone 'Asia/Seoul')
          and granted_at < ((day + 1)::timestamp at time zone 'Asia/Seoul')
    ) food
    where exists (select 1 from public.users where user_id = p_user_id);
$$;

revoke all on function public.get_daily_quests(uuid) from public;
grant execute on function public.get_daily_quests(uuid) to anon, authenticated;

commit;
