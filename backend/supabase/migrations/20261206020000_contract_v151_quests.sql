-- ============================================================
-- 계약 v1.5.1-r3 §12·§14 · 요구사항 FQ-1, FQ-2, FQ-2-1
-- 우왕이의 현장 의뢰
--
--   1. getFieldQuests({}) → {asOfDate, responseCounts}
--      공통 SQL 집계(slot_response_counts) 34×4행을 그대로 돌려준다.
--      needsFeedback=true 행을 Quest 로 고르는 일은 Java 어댑터(⑤ 의뢰 선택 로직)가 한다.
--   2. claimQuestPrompt({userId, collectionDate, sensorNo, slotStartHour}) → {show, responseN}
--      (userId, KST 안내일, sensorNo, slotStartHour) 키를 기기와 관계없이 한 번만 확보한다.
--      의뢰가 유효(오늘·현재 시간대·responseN < 10)할 때만 확보하고 show=true.
--      이미 확보했거나 의뢰가 끝났거나 시간이 맞지 않으면 show=false (오류 아님).
--
-- 잠금 순서는 submit_feedback 과 같다: 사용자 행 → 센서·시간대(lock_slot).
-- 그래서 같은 센서·시간대의 제출과 안내는 차례로 처리되고 서로 막히지 않는다.
-- ============================================================

-- ============================================================
-- 1. 의뢰 자동 안내 기록 (§14). 수정·삭제 불가
-- ============================================================
create table public.quest_prompts (
    user_id          uuid        not null references public.users(user_id) on delete cascade,
    prompt_date      date        not null,   -- KST 안내일
    sensor_no        integer     not null references public.sensors(sensor_no),
    slot_start_hour  integer     not null check (slot_start_hour in (9, 12, 15, 18)),
    response_n       integer     not null,   -- 안내 당시 응답 수
    claimed_at       timestamptz not null default now(),
    primary key (user_id, prompt_date, sensor_no, slot_start_hour)
);

create trigger quest_prompts_append_only
    before update or delete on public.quest_prompts
    for each row execute function private.forbid_change();

alter table public.quest_prompts enable row level security;
revoke all on public.quest_prompts from anon, authenticated;

-- ============================================================
-- 2. getFieldQuests({}) → {asOfDate, responseCounts: SlotResponseCount[]}
--    asOfDate = 서버 기준 오늘(KST). 행은 센서 번호·시간대 순 136개
-- ============================================================
create function public.get_field_quests()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select jsonb_build_object(
        'asOfDate', private.kst_date(now()),
        'responseCounts', (
            select jsonb_agg(jsonb_build_object(
                       'sensorNo',      r.sensor_no,
                       'slotStartHour', r.slot_start_hour,
                       'responseN',     r.response_n,
                       'needsFeedback', r.needs_feedback
                   ) order by r.sensor_no, r.slot_start_hour)
            from private.slot_response_counts(private.kst_date(now())) r
        )
    );
$$;

-- ============================================================
-- 3. claimQuestPrompt → {show, responseN}
--    실패: INVALID_INPUT(형식·센서·시간대 값), USER_NOT_FOUND
-- ============================================================
create function public.claim_quest_prompt(p_user_id uuid, p_collection_date date,
                                          p_sensor_no integer, p_slot_start_hour integer)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_now     timestamptz := now();
    v_today   date := private.kst_date(v_now);
    v_n       integer;
    v_inserted integer;
begin
    if p_user_id is null or p_collection_date is null then
        perform private.app_error('INVALID_INPUT', 400, 'userId, collectionDate가 필요합니다');
    end if;
    if p_sensor_no is null or not exists (select 1 from public.sensors where sensor_no = p_sensor_no) then
        perform private.app_error('INVALID_INPUT', 400, '등록된 sensorNo(1~34)가 필요합니다');
    end if;
    if p_slot_start_hour is null or p_slot_start_hour not in (9, 12, 15, 18) then
        perform private.app_error('INVALID_INPUT', 400, 'slotStartHour는 9, 12, 15, 18 중 하나입니다');
    end if;

    -- 잠금 순서: 사용자 행 → 센서·시간대 (submit_feedback 과 같은 순서)
    perform 1 from public.users where user_id = p_user_id for update;
    if not found then
        perform private.app_error('USER_NOT_FOUND', 404, '알 수 없는 사용자입니다');
    end if;
    perform private.lock_slot(p_sensor_no, p_slot_start_hour);

    -- 공통 집계의 최신 응답 수 (잠금 뒤에 읽어 동시 제출과 어긋나지 않게)
    v_n := private.slot_response_count(v_today, p_sensor_no, p_slot_start_hour);

    -- 오늘·현재 시간대가 아니거나 의뢰가 끝났으면 키를 확보하지 않는다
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

-- ============================================================
-- 4. 권한과 설명
-- ============================================================
revoke all on function public.get_field_quests()                                   from public;
revoke all on function public.claim_quest_prompt(uuid, date, integer, integer)     from public;

grant execute on function public.get_field_quests()                                to anon, authenticated;
grant execute on function public.claim_quest_prompt(uuid, date, integer, integer)  to anon, authenticated;

comment on function public.get_field_quests() is
    'getFieldQuests (§12). 오늘(KST) 기준 공통 집계 34×4행. Quest 선택은 Java 어댑터. 실패 없음';
comment on function public.claim_quest_prompt(uuid, date, integer, integer) is
    'claimQuestPrompt (§12). 사용자·KST 안내일·센서·시간대별 첫 유효 요청만 show=true. 실패: INVALID_INPUT, USER_NOT_FOUND';
