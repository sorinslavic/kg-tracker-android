-- Istoricul complet pentru vederea „tot” a widgetului: un rând pe zi, de la start.
-- Doar citire. Codul de acces e verificat de widget_dump (null = cod greșit),
-- deci hash-ul nu apare aici. Nu schimbă tabele, RLS sau funcțiile existente.
create or replace function public.widget_istoric(p_cod text)
returns jsonb
language plpgsql
stable
security definer
set search_path to 'public'
as $function$
declare
  v_start text := '2026-05-21';  -- startul oficial, 135,6 kg
  v_stop  text := ((now() at time zone 'Europe/Bucharest')::date)::text;
begin
  if p_cod is null or public.widget_dump(p_cod) is null then
    return null;
  end if;

  return jsonb_build_object(
    'tinta_kg', 85,
    'generat_la', now(),
    'zile', coalesce((
      with
      g as (
        select data,
               (array_agg(greutate_kg order by created_at desc, id desc)
                  filter (where greutate_kg is not null))[1] as kg,
               (array_agg(ora_culcare order by created_at desc, id desc)
                  filter (where ora_culcare is not null))[1] as culcare,
               (array_agg(ora_trezire order by created_at desc, id desc)
                  filter (where ora_trezire is not null))[1] as trezire,
               (array_agg(ore_somn order by created_at desc, id desc)
                  filter (where ore_somn is not null))[1] as somn
          from public.greutate_tracking
         where data between v_start and v_stop
         group by data),
      f as (
        select data, sum(calorii_kcal) as kcal, round(sum(proteine_g)) as prot
          from public.food_tracker
         where data between v_start and v_stop
         group by data),
      a as (
        select data, jsonb_agg(distinct tip_activitate) as act
          from public.activitate_tracking
         where data between v_start and v_stop
         group by data)
      select jsonb_agg(jsonb_strip_nulls(jsonb_build_object(
               'data', data, 'kg', g.kg, 'culcare', g.culcare, 'trezire', g.trezire,
               'somn', g.somn, 'kcal', f.kcal, 'prot', f.prot, 'act', a.act))
             order by data)
        from g full join f using (data) full join a using (data)
    ), '[]'::jsonb)
  );
end;
$function$;

revoke all on function public.widget_istoric(text) from public;
grant execute on function public.widget_istoric(text) to anon, authenticated;
