<script lang="ts">
  // Mehr zu einem eingetragenen Lebensmittel: Nutri-Score, NOVA, Fettsäuren, Zucker, Salz,
  // Zutaten, Allergene und Zusatzstoffe (bei Produkten von Open Food Facts).
  import { api, errorText } from './api.ts'
  import { formatNumber, hasExtra, LEVEL_LABELS, NOVA_LABELS, scaleExtra, unsaturatedFat } from './format.ts'
  import Scores from './Scores.svelte'
  import type { FoodDetails, LogEntry, NutritionExtra } from './types.ts'

  let { entry, factor = 1 }: { entry: LogEntry; factor?: number } = $props()

  let details = $state<FoodDetails | null>(null)
  let loading = $state(false)
  let error = $state('')

  $effect(() => {
    const id = entry.foodId
    details = null
    error = ''
    if (!id) return
    loading = true
    let cancelled = false
    api.get<FoodDetails>(`/api/foods/${id}/details`).then(
      (d) => {
        if (!cancelled) details = d
      },
      (e) => {
        if (!cancelled) error = errorText(e)
      },
    ).finally(() => {
      if (!cancelled) loading = false
    })
    return () => {
      cancelled = true
    }
  })

  const food = $derived(details?.food ?? null)
  const grams = $derived(entry.amountUnit === 'g' ? entry.amount * factor : null)
  // Gegessene Menge: Stand beim Eintragen, sonst aus dem Lebensmittel berechnet
  const eaten = $derived<NutritionExtra | null>(
    hasExtra(entry.extra) ? scaleExtra(entry.extra, factor) : grams != null && food ? scaleExtra(food.extra100, grams / 100) : null,
  )
  const per100 = $derived(food?.extra100 ?? null)
  const nutriScore = $derived(food?.nutriScore ?? entry.nutriScore ?? null)
  const nova = $derived(food?.nova ?? entry.nova ?? null)
  const fat = $derived(entry.fat * factor)
  const levels = $derived(details?.nutrientLevels ?? {})
  const hasMore = $derived(
    !!details && (!!details.ingredients || details.allergens.length + details.traces.length + details.additives.length + details.labels.length > 0),
  )

  type Row = { label: string; sub?: boolean; eaten: number | null; per100: number | null; level?: string; estimated?: boolean }
  const rows = $derived.by<Row[]>(() => {
    if (!hasExtra(eaten) && !hasExtra(per100)) return []
    const u = unsaturatedFat(eaten, fat)
    const u100 = food ? unsaturatedFat(per100, food.fat100) : null
    const list: Row[] = [
      { label: 'Fett', eaten: fat, per100: food?.fat100 ?? null, level: levels['fat'] },
      { label: 'gesättigte Fettsäuren', sub: true, eaten: eaten?.saturatedFat ?? null, per100: per100?.saturatedFat ?? null, level: levels['saturated-fat'] },
      { label: 'ungesättigte Fettsäuren', sub: true, eaten: u?.value ?? null, per100: u100?.value ?? null, estimated: (u ?? u100)?.estimated },
      { label: 'einfach ungesättigt', sub: true, eaten: eaten?.monounsaturatedFat ?? null, per100: per100?.monounsaturatedFat ?? null },
      { label: 'mehrfach ungesättigt', sub: true, eaten: eaten?.polyunsaturatedFat ?? null, per100: per100?.polyunsaturatedFat ?? null },
      { label: 'Kohlenhydrate', eaten: entry.carbs * factor, per100: food?.carbs100 ?? null },
      { label: 'Zucker', sub: true, eaten: eaten?.sugar ?? null, per100: per100?.sugar ?? null, level: levels['sugars'] },
      { label: 'Ballaststoffe', eaten: eaten?.fiber ?? null, per100: per100?.fiber ?? null },
      { label: 'Salz', eaten: eaten?.salt ?? null, per100: per100?.salt ?? null, level: levels['salt'] },
    ]
    return list.filter((r, i) => i === 0 || i === 5 || r.eaten != null || r.per100 != null)
  })
  const showPer100 = $derived(rows.some((r) => r.per100 != null) && grams !== 100)

  function g(v: number | null) {
    return v == null ? '–' : `${formatNumber(v, v < 1 ? 2 : v < 10 ? 1 : 0)} g`
  }
</script>

{#if nutriScore || nova || rows.length || details?.imageUrl || loading || error || details?.message}
  <div class="info stack">
    {#if nutriScore || nova || details?.imageUrl}
      <div class="row top">
        <div class="grow stack scores">
          <Scores {nutriScore} {nova} large />
          {#if nova}<div class="small muted">NOVA {nova}: {NOVA_LABELS[nova]}{details?.novaEstimated ? ' (von der KI geschätzt)' : ''}</div>{/if}
          {#if details?.quantity}<div class="small muted">Packung: {details.quantity}</div>{/if}
        </div>
        {#if details?.imageUrl}
          <img class="photo" src={details.imageUrl} alt="" loading="lazy" referrerpolicy="no-referrer" onerror={(e) => ((e.currentTarget as HTMLElement).style.display = 'none')} />
        {/if}
      </div>
    {/if}

    {#if rows.length}
      <table>
        <thead>
          <tr>
            <th></th>
            <th>{grams != null ? `${formatNumber(grams)} g` : 'Gegessen'}</th>
            {#if showPer100}<th>100 g</th>{/if}
          </tr>
        </thead>
        <tbody>
          {#each rows as r (r.label)}
            <tr class={{ sub: r.sub }}>
              <td>
                {r.label}
                {#if r.level}<span class="level {r.level}" title="Anteil pro 100 g: {LEVEL_LABELS[r.level]}">{LEVEL_LABELS[r.level]}</span>{/if}
              </td>
              <td>{r.estimated && r.eaten != null ? '≈ ' : ''}{g(r.eaten)}</td>
              {#if showPer100}<td class="muted">{r.estimated && r.per100 != null ? '≈ ' : ''}{g(r.per100)}</td>{/if}
            </tr>
          {/each}
        </tbody>
      </table>
      {#if rows.some((r) => r.estimated)}
        <div class="small muted">≈ berechnet aus Fett minus gesättigte Fettsäuren</div>
      {/if}
    {/if}

    {#if loading}
      <div class="small muted">Lade weitere Angaben …</div>
    {:else if error}
      <div class="small muted">Weitere Angaben nicht verfügbar: {error}</div>
    {:else if details?.message}
      <div class="small muted">{details.message}</div>
    {/if}

    {#if details && hasMore}
      <details>
        <summary>Zutaten, Allergene & Zusatzstoffe</summary>
        <div class="stack more">
          {#if details.allergens.length}
            <div><strong>Allergene:</strong> {details.allergens.join(', ')}</div>
          {/if}
          {#if details.traces.length}
            <div><strong>Kann Spuren enthalten:</strong> {details.traces.join(', ')}</div>
          {/if}
          {#if details.ingredients}
            <div><strong>Zutaten:</strong> {details.ingredients}</div>
          {/if}
          {#if details.additives.length}
            <div><strong>Zusatzstoffe:</strong> {details.additives.join(', ')}</div>
          {/if}
          {#if details.labels.length}
            <div><strong>Siegel:</strong> {details.labels.join(', ')}</div>
          {/if}
        </div>
      </details>
    {/if}
    {#if details?.food.source === 'bls'}
      <div class="small muted">Nährwerte: Bundeslebensmittelschlüssel (BLS) 4.0, Max Rubner-Institut (CC BY 4.0)</div>
    {/if}
    {#if details?.url}
      <a class="small off" href={details.url} target="_blank" rel="noopener noreferrer">Bei Open Food Facts ansehen</a>
    {/if}
  </div>
{/if}

<style>
  .info {
    gap: 10px;
    border-top: 1px solid var(--surface-high);
    padding-top: 12px;
  }
  .top {
    align-items: flex-start;
    gap: 12px;
  }
  .scores {
    gap: 6px;
  }
  .photo {
    width: 72px;
    height: 72px;
    object-fit: contain;
    border-radius: 10px;
    background: #fff;
    flex-shrink: 0;
  }
  table {
    width: 100%;
    border-collapse: collapse;
    font-size: 0.9rem;
  }
  th {
    text-align: right;
    font-weight: 500;
    font-size: 0.75rem;
    color: var(--on-surface-variant);
    padding: 0 0 4px 8px;
  }
  td {
    padding: 3px 0;
    border-top: 1px solid var(--surface-high);
  }
  td + td {
    text-align: right;
    white-space: nowrap;
    padding-left: 8px;
    font-variant-numeric: tabular-nums;
  }
  tr.sub td:first-child {
    padding-left: 14px;
    color: var(--on-surface-variant);
  }
  .level {
    display: inline-block;
    margin-left: 6px;
    padding: 0 6px;
    border-radius: 8px;
    font-size: 0.68rem;
    line-height: 16px;
    font-weight: 600;
    vertical-align: 1px;
    border: 1px solid currentColor;
  }
  .level.low {
    color: #1e7b34;
  }
  .level.moderate {
    color: #a05a00;
  }
  .level.high {
    color: #c0281b;
  }
  @media (prefers-color-scheme: dark) {
    .level.low {
      color: #7fd28f;
    }
    .level.moderate {
      color: #f0b45c;
    }
    .level.high {
      color: #ff8a7a;
    }
  }
  details summary {
    cursor: pointer;
    font-weight: 600;
    padding: 6px 0;
  }
  .more {
    gap: 8px;
    font-size: 0.9rem;
    line-height: 1.4;
  }
  .off {
    color: var(--primary);
  }
</style>
