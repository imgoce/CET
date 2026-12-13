-- 전체 마이그레이션을 적용한 빈 테스트 DB에서 실행한다. 초기 음영 센서는 1~5번이다.
begin;
set local plpgsql.check_asserts = on;

create function pg_temp.collection_input(owner_id uuid, sensor integer, collected timestamptz)
returns jsonb language sql as $$
    select jsonb_build_object(
        'collectionId', gen_random_uuid(), 'windowId', gen_random_uuid(), 'userId', owner_id,
        'windowStartAt', collected, 'candidateSensorNo', sensor, 'publicRoute', 'UPLOADED', 'publicId', 1,
        'measurement', jsonb_build_object('sensorNo', sensor, 'sensorMac', 'B8:27:EB:00:00:01',
            'measuredAt', collected, 'collectedAt', collected, 'rssiDbm', -60,
            'temperatureC', 21, 'co2Ppm', 700))
$$;

do $$
declare
    owner_id uuid := (public.register_user(gen_random_uuid(), 'questcheck')->>'userId')::uuid;
    today date := private.kst_date(now());
    midnight timestamptz := today::timestamp at time zone 'Asia/Seoul';
    request jsonb;
    result jsonb;
    quests jsonb;
    photo text;
    i integer;
begin
    -- 자정 직전 일반 4회. 새 날짜 첫 기여는 첫 수집 보상만 받고 1/5에서 시작한다.
    for i in 1..4 loop
        request := pg_temp.collection_input(owner_id, 20, midnight - (5-i) * interval '10 seconds');
        result := public.commit_collection(request, false);
    end loop;
    assert (result->>'foodBalance')::int = 5, 'previous day: only first collection earns food';
    for i in 1..5 loop
        request := pg_temp.collection_input(owner_id, 20, midnight + (i-1) * interval '10 seconds');
        result := public.commit_collection(request, false);
        assert (result->>'normalRemainder')::int = i % 5, 'normal daily progress';
        assert (result->>'foodBalance')::int = case when i = 5 then 13 else 10 end, 'normal rewards';
    end loop;

    -- 새 음영 센서 다섯 곳. 5번째 첫 수집에서 첫 보상과 음영 보상을 함께 받는다.
    for i in 1..5 loop
        request := pg_temp.collection_input(owner_id, i, midnight + i * interval '1 minute');
        result := public.commit_collection(request, false);
        assert (result->>'isShadowBefore')::boolean and (result->>'shadowRemainder')::int = i % 5,
            'shadow progress';
    end loop;
    assert result->'grants' = '[{"reason":"FIRST_SENSOR_DAY","food":5},{"reason":"SHADOW_FIVE","food":10}]'::jsonb,
        'fifth new shadow sensor earns 15';
    assert (result->>'foodBalance')::int = 48, 'collection balance';
    result := public.commit_collection(request, false);
    assert (result->>'replayed')::boolean, 'collection replay';
    result := public.commit_collection(request || jsonb_build_object('collectionId', gen_random_uuid()), false);
    assert (result->>'credited')::boolean = false and result->'grants' = '[]'::jsonb, 'duplicate window';
    assert (public.get_user_state(owner_id)#>>'{pet,foodBalance}')::int = 48, 'no duplicate collection food';

    -- 같은 시간대의 서로 다른 센서 5곳에 사진 없이 한 글씩, 6번째 글에는 사진 첨부.
    for i in 1..6 loop
        request := jsonb_build_object('feedbackId', gen_random_uuid(), 'userId', owner_id,
            'sensorNo', case when i = 6 then 20 else i end, 'collectionDate', today,
            'slotStartHour', 0, 'feltTemp', 'OK', 'feltHumidity', 'OK', 'issues', jsonb_build_array('NONE'));
        if i = 6 then
            photo := owner_id::text || '/' || (request->>'feedbackId') || '.jpg';
            insert into storage.objects(bucket_id, name) values ('feedback-photos', photo);
            request := request || jsonb_build_object('photoKey', photo);
        end if;
        result := public.submit_feedback(request);
        assert (result->>'awardedFood')::int = case when i = 6 then 30 else 20 end, 'feedback award';
        assert (result->>'dailyFeedbackFoodGranted')::int = case when i = 6 then 130 else i*20 end,
            'full feedback award after each submission';
    end loop;
    result := public.submit_feedback(request);
    assert (result->>'replayed')::boolean, 'feedback replay';
    request := (request - 'photoKey') || jsonb_build_object('feedbackId', gen_random_uuid());
    begin
        perform public.submit_feedback(request);
        raise exception 'duplicate feedback accepted';
    exception when sqlstate 'PT409' then
        assert sqlerrm = 'FEEDBACK_EXISTS', 'same user, sensor, date and slot';
    end;
    begin
        perform public.submit_feedback(request || jsonb_build_object('sensorNo', 21));
        raise exception 'feedback without evidence accepted';
    exception when sqlstate 'PT403' then
        assert sqlerrm = 'NOT_ELIGIBLE', 'zero evidence';
    end;
    assert (public.get_user_state(owner_id)#>>'{pet,foodBalance}')::int = 178, 'final stored balance';
    quests := public.get_daily_quests(owner_id);
    -- 전날 수집도 지금 지연 전송했으므로 지급일 기준 첫 수집 합계에는 5개가 추가된다.
    assert quests @> '{"normal":5,"shadow":5,"firstFood":35,"normalFood":3,"shadowFood":10,"feedbackFood":130}',
        'daily progress and credited food by reason';
    assert jsonb_array_length(quests->'completedSites') = 6, 'six distinct sites on current collection day';
end;
$$;

rollback;
