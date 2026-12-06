-- ============================================================
-- 계약 v1.5.1-r3 §12 · 요구사항 FB-5, AG-3, AG-4
-- 환경 개선 게시판 getFeedbackBoard({sensorNo, slotStartHour, collectionDate?})
--
-- 한 번의 호출(같은 DB 스냅샷)에서 두 가지를 함께 돌려준다.
--   1. days     : 그 센서·시간대의 글을 수집일별로 묶은 목록 (수집일 내림차순, 묶음 안은 submittedAt 내림차순)
--                 collectionDate 를 주면 그 날짜 글만. 다른 학생의 글도 포함한다.
--   2. analysis : 같은 센서의 최근 KST 14일 분석 입력 {samples, feedbacks, responseCounts}
--                 (날짜 필터를 적용하지 않는다). Java 어댑터가 ⑤ aggregateSites 로 summary 를 만든다.
--
-- 반환: {asOfDate, siteName, days: BoardDay[], analysis}
--   BoardDay  {collectionDate, posts: BoardPost[]}
--   BoardPost {feedbackId, submittedAt, evidenceCount, feltTemp, feltHumidity, issues, memo}
-- 실패: INVALID_INPUT (센서·시간대 값)
-- ============================================================

create function public.get_feedback_board(p_sensor_no integer, p_slot_start_hour integer,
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
    if p_slot_start_hour is null or p_slot_start_hour not in (9, 12, 15, 18) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 9, 12, 15, 18 중 하나입니다');
    end if;

    -- KST [조회일-13일 00:00, 조회일+1일 00:00)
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
                           'memo',          f.memo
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

revoke all on function public.get_feedback_board(integer, integer, date) from public;
grant execute on function public.get_feedback_board(integer, integer, date) to anon, authenticated;

comment on function public.get_feedback_board(integer, integer, date) is
    'getFeedbackBoard (§12). 센서·시간대 글 목록(날짜 필터 선택) + 같은 스냅샷의 14일 분석 입력. summary 는 Java 어댑터가 계산. 실패: INVALID_INPUT';
