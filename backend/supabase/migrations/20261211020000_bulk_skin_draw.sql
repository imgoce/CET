begin;

create function private.draw_costume_request(
    p_user_id uuid, p_request_id uuid, p_count integer, p_cost bigint
)
returns jsonb
language plpgsql
set search_path = public
as $$
declare
    v_input jsonb := jsonb_build_object('kind', case when p_count = 1 then 'DRAW' else 'DRAW_BUNDLE' end);
    v_replay jsonb;
    v_pet public.pets;
    v_remaining integer;
    v_rarities text[];
    v_total integer;
    v_pick double precision;
    v_rarity text;
    v_drawn text;
    v_stars integer;
    v_draws jsonb := '[]'::jsonb;
    v_result jsonb;
begin
    v_replay := private.begin_pet_request(p_user_id, p_request_id, v_input);
    if v_replay is not null then
        return v_replay;
    end if;

    select * into v_pet from public.pets where user_id = p_user_id;
    if v_pet.level < 16 then
        perform private.app_error('LEVEL_LOCKED', 403, '성체(Lv 16)부터 뽑기를 할 수 있습니다');
    end if;

    select sum(3 - coalesce(o.stars, -1)) into v_remaining
    from unnest(private.costume_catalog()) c(code)
    left join public.owned_costumes o on o.user_id = p_user_id and o.costume = c.code;
    if v_remaining = 0 then
        perform private.app_error('ALL_OWNED', 409, '모든 스킨이 이미 3성입니다');
    elsif v_remaining < p_count then
        perform private.app_error('DRAW_BUNDLE_UNAVAILABLE', 409, '남은 뽑기 횟수가 11회보다 적습니다');
    end if;
    if v_pet.food_balance < p_cost then
        perform private.app_error('INSUFFICIENT_FOOD', 400, '뽑기 비용만큼 먹이가 없습니다');
    end if;

    for i in 1..p_count loop
        select array_agg(distinct private.costume_rarity(c.code)) into v_rarities
        from unnest(private.costume_catalog()) c(code)
        left join public.owned_costumes o on o.user_id = p_user_id and o.costume = c.code
        where coalesce(o.stars, -1) < 3;

        v_total := case when 'SSR' = any(v_rarities) then 5 else 0 end
                 + case when 'SR'  = any(v_rarities) then 25 else 0 end
                 + case when 'R'   = any(v_rarities) then 70 else 0 end;
        v_pick := random() * v_total;
        if 'SSR' = any(v_rarities) and v_pick < 5 then
            v_rarity := 'SSR';
        elsif 'SR' = any(v_rarities)
              and v_pick < (case when 'SSR' = any(v_rarities) then 5 else 0 end) + 25 then
            v_rarity := 'SR';
        else
            v_rarity := 'R';
        end if;

        select c.code into strict v_drawn
        from unnest(private.costume_catalog()) c(code)
        left join public.owned_costumes o on o.user_id = p_user_id and o.costume = c.code
        where coalesce(o.stars, -1) < 3 and private.costume_rarity(c.code) = v_rarity
        order by random()
        limit 1;

        insert into public.owned_costumes as o (user_id, costume, stars) values (p_user_id, v_drawn, 0)
        on conflict (user_id, costume) do update set stars = least(3, o.stars + 1)
        returning stars into v_stars;

        v_draws := v_draws || jsonb_build_array(
            jsonb_build_object('drawnCostume', v_drawn, 'rarity', v_rarity, 'starsAfter', v_stars));
    end loop;

    update public.pets
    set food_balance = food_balance - p_cost, draw_count = draw_count + p_count
    where user_id = p_user_id;

    v_result := jsonb_build_object('pet', private.pet_state(p_user_id), 'spentFood', p_cost, 'replayed', false)
        || case when p_count = 1 then v_draws -> 0 else jsonb_build_object('draws', v_draws) end;
    return private.finish_pet_request(p_user_id, p_request_id, v_input, v_result);
end;
$$;

revoke all on function private.draw_costume_request(uuid, uuid, integer, bigint) from public;

create or replace function public.draw_costume(p_user_id uuid, p_request_id uuid)
returns jsonb
language sql
security definer
set search_path = public
as $$
    select private.draw_costume_request(p_user_id, p_request_id, 1, 30);
$$;

create function public.draw_costume_bundle(p_user_id uuid, p_request_id uuid)
returns jsonb
language sql
security definer
set search_path = public
as $$
    select private.draw_costume_request(p_user_id, p_request_id, 11, 300);
$$;

revoke all on function public.draw_costume_bundle(uuid, uuid) from public;
grant execute on function public.draw_costume_bundle(uuid, uuid) to anon, authenticated;

commit;
