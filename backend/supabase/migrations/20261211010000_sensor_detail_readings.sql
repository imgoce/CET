-- Extend the existing sensor query with the latest recorded air-quality values.
create or replace function public.get_site_environment(p_sensor_no integer)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_sensor    public.sensors;
    v_temp      numeric;
    v_temp_at   timestamptz;
    v_hum       numeric;
    v_hum_at    timestamptz;
    v_eco2      integer;
    v_eco2_at   timestamptz;
begin
    select * into v_sensor from public.sensors where sensor_no = p_sensor_no;
    if not found then
        perform private.app_error('INVALID_INPUT', 400, '등록되지 않은 센서 번호입니다 (1~34)');
    end if;

    if not v_sensor.temp_humidity_unavailable then
        select temperature_c, measured_at into v_temp, v_temp_at
        from public.measurements
        where sensor_no = p_sensor_no and temperature_c is not null
        order by measured_at desc limit 1;

        select humidity_rh, measured_at into v_hum, v_hum_at
        from public.measurements
        where sensor_no = p_sensor_no and humidity_rh is not null
        order by measured_at desc limit 1;
    end if;

    select eco2_ppm, measured_at into v_eco2, v_eco2_at
    from public.measurements
    where sensor_no = p_sensor_no and eco2_ppm is not null
    order by measured_at desc limit 1;

    return jsonb_build_object(
        'sensorNo',           p_sensor_no,
        'siteName',           v_sensor.site_name,
        'temperatureC',       v_temp,
        'tempMeasuredAt',     v_temp_at,
        'humidityRh',         v_hum,
        'humidityMeasuredAt', v_hum_at,
        'eco2Ppm',            v_eco2,
        'eco2MeasuredAt',     v_eco2_at,
        'co2Ppm', (select co2_ppm from public.measurements
            where sensor_no = p_sensor_no and co2_ppm is not null
            order by measured_at desc limit 1),
        'aqi', (select aqi from public.measurements
            where sensor_no = p_sensor_no and aqi is not null
            order by measured_at desc limit 1),
        'tvocPpb', (select tvoc_ppb from public.measurements
            where sensor_no = p_sensor_no and tvoc_ppb is not null
            order by measured_at desc limit 1),
        'lastObservedAt', (select measured_at from public.measurements
            where sensor_no = p_sensor_no
            order by measured_at desc limit 1)
    );
end;
$$;
