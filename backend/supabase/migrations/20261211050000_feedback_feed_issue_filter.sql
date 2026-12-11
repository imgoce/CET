begin;

create function public.get_feedback_feed_v2(
    p_sensor_no integer,
    p_slot_start_hour integer,
    p_issue text,
    p_ascending boolean,
    p_after_date date,
    p_after_hour integer,
    p_after_submitted_at timestamptz,
    p_after_id uuid
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_posts jsonb;
    v_day_counts jsonb;
    v_page_size constant integer := 30;
begin
    if p_sensor_no is not null and not exists (
        select 1 from public.sensors where sensor_no = p_sensor_no
    ) then
        perform private.app_error('INVALID_INPUT', 400, '등록된 센서 번호가 필요합니다');
    end if;
    if p_slot_start_hour is not null and p_slot_start_hour not in (0, 3, 6, 9, 12, 15, 18, 21) then
        perform private.app_error('INVALID_INPUT', 400, '올바른 수집 시간대가 필요합니다');
    end if;
    if p_issue is not null and p_issue not in ('NONE', 'NO_SHADE', 'STRONG_WIND', 'ODOR', 'NO_SEAT', 'OTHER') then
        perform private.app_error('INVALID_INPUT', 400, '올바른 불편 유형이 필요합니다');
    end if;
    if p_ascending is null or num_nonnulls(p_after_date, p_after_hour, p_after_submitted_at, p_after_id)
       not in (0, 4) then
        perform private.app_error('INVALID_INPUT', 400, '올바른 정렬 및 다음 페이지 정보가 필요합니다');
    end if;

    with matching as not materialized (
        select f.*
        from public.feedbacks f
        where (p_sensor_no is null or f.sensor_no = p_sensor_no)
          and (p_slot_start_hour is null or f.slot_start_hour = p_slot_start_hour)
          and (p_issue is null or p_issue = any(f.issues))
    ), page as materialized (
        select f.feedback_id, f.sensor_no, s.site_name, f.collection_date, f.slot_start_hour,
               f.submitted_at, f.evidence_count, f.felt_temp, f.felt_humidity, f.issues, f.memo,
               to_jsonb(f) ->> 'photo_key' as photo_key
        from matching f
        join public.sensors s on s.sensor_no = f.sensor_no
        where p_after_id is null
           or (p_ascending and (f.collection_date, f.slot_start_hour, f.submitted_at, f.feedback_id)
                > (p_after_date, p_after_hour, p_after_submitted_at, p_after_id))
           or (not p_ascending and (f.collection_date, f.slot_start_hour, f.submitted_at, f.feedback_id)
                < (p_after_date, p_after_hour, p_after_submitted_at, p_after_id))
        order by
            case when p_ascending then row(f.collection_date, f.slot_start_hour, f.submitted_at, f.feedback_id) end asc,
            case when not p_ascending then row(f.collection_date, f.slot_start_hour, f.submitted_at, f.feedback_id) end desc
        limit v_page_size + 1
    ), day_counts as (
        -- The cursor limits the displayed posts. The count uses the full filtered collection day.
        select f.collection_date, count(*) as total
        from matching f
        join (select distinct collection_date from page) days using (collection_date)
        group by f.collection_date
    )
    select coalesce((select jsonb_agg(jsonb_build_object(
        'sensorNo', page.sensor_no,
        'siteName', page.site_name,
        'collectionDate', page.collection_date,
        'slotStartHour', page.slot_start_hour,
        'feedbackId', page.feedback_id,
        'submittedAt', page.submitted_at,
        'evidenceCount', page.evidence_count,
        'feltTemp', page.felt_temp,
        'feltHumidity', page.felt_humidity,
        'issues', to_jsonb(page.issues),
        'memo', page.memo,
        'photoKey', page.photo_key
    ) order by
        case when p_ascending then row(page.collection_date, page.slot_start_hour, page.submitted_at, page.feedback_id) end asc,
        case when not p_ascending then row(page.collection_date, page.slot_start_hour, page.submitted_at, page.feedback_id) end desc
    ) from page), '[]'::jsonb),
        coalesce((select jsonb_object_agg(collection_date::text, total) from day_counts), '{}'::jsonb)
    into v_posts, v_day_counts;

    return jsonb_build_object(
        'posts', v_posts - v_page_size,
        'hasMore', jsonb_array_length(v_posts) > v_page_size,
        'dayCounts', v_day_counts
    );
end;
$$;

revoke all on function public.get_feedback_feed_v2(integer, integer, text, boolean, date, integer, timestamptz, uuid) from public;
grant execute on function public.get_feedback_feed_v2(integer, integer, text, boolean, date, integer, timestamptz, uuid)
    to anon, authenticated;

commit;
