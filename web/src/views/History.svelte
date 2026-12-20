<script lang="ts">
  // Kalender & Verlauf: Monat mit kcal pro Tag, Durchschnitt und Balkendiagramm.
  import { api, errorText } from '../lib/api.ts'
  import { dateToEpochDay, epochDayToDate, formatNumber, kcalText } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import NutritionView from '../lib/Nutrition.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { DayTotal, NutritionGoal } from '../lib/types.ts'

  const start = epochDayToDate(store.trackingDay)
  let year = $state(start.getFullYear())
  let month = $state(start.getMonth())
  let totals = $state<DayTotal[]>([])
  let goal = $state<NutritionGoal>({ kcal: 2000, proteinPct: 30, carbsPct: 40, fatPct: 30 })
  let tapped = $state<number | null>(null)

  const first = $derived(dateToEpochDay(new Date(year, month, 1)))
  const days = $derived(new Date(year, month + 1, 0).getDate())
  const offset = $derived((new Date(year, month, 1).getDay() + 6) % 7) // Montag = 0
  const byDay = $derived(new Map(totals.map((t) => [t.day, t])))
  const today = dateToEpochDay(new Date())
  const monthName = $derived(new Intl.DateTimeFormat('de-DE', { month: 'long', year: 'numeric' }).format(new Date(year, month, 1)))
  const monthOnly = $derived(new Intl.DateTimeFormat('de-DE', { month: 'long' }).format(new Date(year, month, 1)))

  async function load() {
    const from = first
    try {
      const list = await api.get<DayTotal[]>(`/api/log/totals?from=${from}&to=${from + days - 1}`)
      if (from === first) totals = list.filter((t) => t.kcal > 0 || t.protein > 0)
    } catch (e) {
      store.show(errorText(e))
    }
  }

  $effect(() => {
    void first
    tapped = null
    void load()
  })

  $effect(() => {
    void api.get<NutritionGoal>('/api/goal').then((g) => (goal = g), () => {})
    return store.subscribe((t) => {
      if (t === 'log' || t === '*') void load()
    })
  })

  function shift(delta: number) {
    const d = new Date(year, month + delta, 1)
    year = d.getFullYear()
    month = d.getMonth()
  }

  function openDay(day: number) {
    store.trackingDay = day
    router.go('/tracking')
  }

  const stats = $derived.by(() => {
    const n = totals.length
    if (!n) return null
    const sum = (f: (t: DayTotal) => number) => totals.reduce((a, t) => a + f(t), 0) / n
    return {
      n,
      inGoal: totals.filter((t) => t.kcal <= goal.kcal).length,
      avg: { kcal: sum((t) => t.kcal), protein: sum((t) => t.protein), carbs: sum((t) => t.carbs), fat: sum((t) => t.fat) },
    }
  })

  // Diagramm
  let width = $state(620)
  const W = $derived(Math.max(200, width))
  const H = 160
  const max = $derived(Math.max(goal.kcal, ...totals.map((t) => t.kcal)) * 1.1)
  const slot = $derived(W / days)
  const info = $derived.by(() => {
    if (tapped === null) return `Ziel: ${goal.kcal} kcal (gestrichelt)`
    const t = byDay.get(first + tapped)
    return `${tapped + 1}. ${monthOnly}: ${t ? kcalText(t.kcal) : 'nichts eingetragen'}`
  })
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/tracking')}><Icon name="back" /></button>
  <h1>Kalender & Verlauf</h1>
</header>

<main class="page">
  <div class="row">
    <button class="icon-btn" aria-label="Vorheriger Monat" onclick={() => shift(-1)}><Icon name="left" /></button>
    <strong class="grow center">{monthName}</strong>
    <button class="icon-btn" aria-label="Nächster Monat" onclick={() => shift(1)}><Icon name="right" /></button>
  </div>

  <div class="calendar">
    {#each ['Mo', 'Di', 'Mi', 'Do', 'Fr', 'Sa', 'So'] as d (d)}<div class="wd">{d}</div>{/each}
    {#each Array(offset) as _, i (i)}<div></div>{/each}
    {#each Array(days) as _, i (i)}
      {const day = $derived(first + i)}
      {const t = $derived(byDay.get(day))}
      <button
        class={['cell', { ok: t && t.kcal <= goal.kcal, over: t && t.kcal > goal.kcal, today: day === today, selected: day === store.trackingDay }]}




        onclick={() => openDay(day)}
      >
        <span>{i + 1}</span>
        {#if t}<small>{formatNumber(t.kcal)}</small>{/if}
      </button>
    {/each}
  </div>
  <div class="row legend small muted">
    <span class="swatch ok"></span> im Ziel <span class="swatch over"></span> über Ziel
  </div>

  <h3 class="section-title">Verlauf</h3>
  {#if !stats}
    <p class="muted">In diesem Monat wurde noch nichts eingetragen.</p>
  {:else}
    <p>{stats.n} Tage eingetragen · {stats.inGoal} davon im Ziel</p>
    <div class="small muted">Durchschnitt pro eingetragenem Tag</div>
    <div class="card"><NutritionView n={stats.avg} /></div>

    <div class="small muted chart-title">Kalorien pro Tag</div>
    <div class="small muted">{info}</div>
    <div bind:clientWidth={width}>
    <svg class="chart" viewBox="0 0 {W} {H}" width={W} height={H} role="img" aria-label="Kalorien pro Tag im {monthName}">
      <line x1="0" x2={W} y1={H - 0.5} y2={H - 0.5} class="base" />
      {#each Array(days) as _, i (i)}
        {const t = $derived(byDay.get(first + i))}
        {#if t}
          {const h = $derived(Math.max(2, (t.kcal / max) * H))}
          {const bw = $derived(Math.max(1, slot - 2))}
          <path
            class={['bar', { over: t.kcal > goal.kcal, dim: tapped !== null && tapped !== i }]}


            d="M{i * slot + 1},{H} v{-(h - Math.min(4, bw / 2))} q0,{-Math.min(4, bw / 2)} {Math.min(4, bw / 2)},{-Math.min(4, bw / 2)} h{bw -
              2 * Math.min(4, bw / 2)} q{Math.min(4, bw / 2)},0 {Math.min(4, bw / 2)},{Math.min(4, bw / 2)} v{h - Math.min(4, bw / 2)} z"
          />
        {/if}
      {/each}
      <line x1="0" x2={W} y1={H - (goal.kcal / max) * H} y2={H - (goal.kcal / max) * H} class="goal" />
      {#each Array(days) as _, i (i)}
        <rect
          x={i * slot}
          y="0"
          width={slot}
          height={H}
          class="hit"
          role="button"
          tabindex="-1"
          aria-label="{i + 1}. {monthOnly}"
          onclick={() => (tapped = tapped === i ? null : i)}
          onkeydown={() => {}}
          onpointerenter={(e) => e.pointerType === 'mouse' && (tapped = i)}
        />
      {/each}
    </svg>
    </div>
    <div class="row axis small muted"><span class="grow">1.</span><span>{days}.</span></div>
  {/if}
</main>

<style>
  .calendar {
    display: grid;
    grid-template-columns: repeat(7, 1fr);
    gap: 4px;
    margin-top: 8px;
  }
  .wd {
    text-align: center;
    font-size: 0.8rem;
    color: var(--on-surface-variant);
    padding: 4px 0;
  }
  .cell {
    aspect-ratio: 0.85;
    border-radius: 10px;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    font-size: 0.95rem;
  }
  .cell small {
    font-size: 0.7rem;
  }
  .cell.ok,
  .swatch.ok {
    background: var(--tertiary-container);
  }
  .cell.over,
  .swatch.over {
    background: color-mix(in srgb, var(--error) 22%, var(--surface));
  }
  .cell.today {
    font-weight: 700;
    box-shadow: inset 0 0 0 1px var(--outline);
  }
  .cell.selected {
    box-shadow: inset 0 0 0 2px var(--primary);
  }
  .legend {
    justify-content: center;
    margin-top: 8px;
  }
  .swatch {
    display: inline-block;
    width: 14px;
    height: 14px;
    border-radius: 4px;
    margin-left: 8px;
  }
  .chart-title {
    margin-top: 20px;
    font-weight: 600;
  }
  .chart {
    display: block;
    margin-top: 6px;
    overflow: visible;
  }
  .bar {
    fill: var(--primary);
  }
  .bar.over {
    fill: var(--error);
  }
  .bar.dim {
    opacity: 0.4;
  }
  .base {
    stroke: var(--surface-variant);
    stroke-width: 1;
    vector-effect: non-scaling-stroke;
  }
  .goal {
    stroke: var(--on-surface-variant);
    stroke-width: 1.5;
    stroke-dasharray: 8 5;
    vector-effect: non-scaling-stroke;
  }
  .hit {
    fill: transparent;
    cursor: pointer;
    outline: none;
  }
  .axis {
    margin-top: 2px;
  }
</style>
