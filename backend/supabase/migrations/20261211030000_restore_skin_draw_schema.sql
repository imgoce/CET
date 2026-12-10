-- Restore the skin schema on deployments that skipped the r6.2 skin changes.
-- Existing inventory and recorded draw results are retained.
begin;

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
    add column if not exists stars smallint not null default 0 check (stars between 0 and 3),
    drop constraint if exists owned_costumes_costume_check,
    add constraint owned_costumes_costume_check check (costume = any(private.costume_catalog()));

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

commit;
