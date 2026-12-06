-- Expand the draw pool without touching existing inventory, equipped IDs or replay records.
create function private.costume_catalog() returns text[]
language sql immutable set search_path = pg_catalog as $$
    select array['SPROUT', 'DETECTIVE', 'CHEF', 'STEALTH', 'GHOST', 'WADERS', 'DIVER', 'BAT', 'SUPER', 'STAR', 'CAPTAIN', 'GOWN_BLUE', 'RIBBON', 'CAPE', 'NINJA', 'HAKAMA', 'HANBOK_M', 'HANBOK_F', 'CROWN', 'RESEARCHER', 'DOCTOR']::text[]
$$;

alter table public.owned_costumes
    drop constraint owned_costumes_costume_check,
    add constraint owned_costumes_costume_check check (costume = any(private.costume_catalog()));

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
    from unnest(private.costume_catalog()) c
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

create or replace function public.equip_costume(p_user_id uuid, p_request_id uuid, p_costume text default null)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_input  jsonb := jsonb_build_object('kind', 'EQUIP', 'costume', p_costume);
    v_replay jsonb;
begin
    v_replay := private.begin_pet_request(p_user_id, p_request_id, v_input);
    if v_replay is not null then
        return v_replay;
    end if;

    if p_costume is not null then
        if not (p_costume = any(private.costume_catalog())) then
            perform private.app_error('INVALID_INPUT', 400, '알 수 없는 장식 코드입니다');
        end if;
        if not exists (select 1 from public.owned_costumes where user_id = p_user_id and costume = p_costume) then
            perform private.app_error('NOT_OWNED', 403, '보유하지 않은 장식입니다');
        end if;
    end if;

    update public.pets set equipped_costume = p_costume, updated_at = now() where user_id = p_user_id;

    return private.finish_pet_request(p_user_id, p_request_id, v_input, jsonb_build_object(
        'pet',      private.pet_state(p_user_id),
        'replayed', false
    ));
end;
$$;
