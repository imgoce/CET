-- ============================================================
-- 계약 v1.5.1-r3 §08·§11 · 요구사항 CS-2-1
-- 코스튬 뽑기 비용: 24 + drawCount → 50 + drawCount (50, 51, 52 …)
--
-- 바뀌는 곳은 두 함수뿐이다. 나머지 규칙(Lv 16, 미보유 균등 추첨, 재전송 시 재추첨 없음,
-- 성공할 때만 차감)은 그대로다. create or replace 이므로 기존 권한은 유지된다.
-- ============================================================

-- 1. PetState.nextDrawCost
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
        'nextDrawCost',    50 + p.draw_count,
        'ownedCostumes',   coalesce((
            select jsonb_agg(c.costume order by c.acquired_at, c.costume)
            from public.owned_costumes c where c.user_id = p.user_id
        ), '[]'::jsonb),
        'equippedCostume', p.equipped_costume
    )
    from public.pets p
    where p.user_id = p_user_id;
$$;

-- 2. drawCostume({userId, requestId}) → { pet, drawnCostume, spentFood, replayed }
--    Lv 16 이상 · 미보유 장식 있음 · 잔액 ≥ 50 + drawCount. 미보유 중 균등 추첨.
--    재전송은 다시 추첨하지 않는다.
--    실패(검사 순서): LEVEL_LOCKED → ALL_OWNED → INSUFFICIENT_FOOD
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
    v_cost    bigint;
    v_drawn   text;
begin
    v_replay := private.begin_pet_request(p_user_id, p_request_id, v_input);
    if v_replay is not null then
        return v_replay;
    end if;

    select * into v_pet from public.pets where user_id = p_user_id;
    v_cost := 50 + v_pet.draw_count;

    if v_pet.level < 16 then
        perform private.app_error('LEVEL_LOCKED', 403, '성체(Lv 16)부터 뽑기를 할 수 있습니다');
    end if;

    select c into v_drawn
    from unnest(array['SPROUT', 'RIBBON', 'STAR', 'CROWN']) c
    where not exists (select 1 from public.owned_costumes o where o.user_id = p_user_id and o.costume = c)
    order by random()
    limit 1;

    if v_drawn is null then
        perform private.app_error('ALL_OWNED', 409, '모든 장식을 이미 가지고 있습니다');
    end if;
    if v_pet.food_balance < v_cost then
        perform private.app_error('INSUFFICIENT_FOOD', 400, '뽑기 비용만큼 먹이가 없습니다');
    end if;

    insert into public.owned_costumes (user_id, costume) values (p_user_id, v_drawn);
    update public.pets
    set food_balance = food_balance - v_cost, draw_count = draw_count + 1, updated_at = now()
    where user_id = p_user_id;

    return private.finish_pet_request(p_user_id, p_request_id, v_input, jsonb_build_object(
        'pet',          private.pet_state(p_user_id),
        'drawnCostume', v_drawn,
        'spentFood',    v_cost,
        'replayed',     false
    ));
end;
$$;
