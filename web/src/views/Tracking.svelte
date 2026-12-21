<script lang="ts">
  // Tagebuch eines Tages: Summe gegen die Ziele, Einträge bearbeiten.
  import { api, errorText } from '../lib/api.ts'
  import {
    dateToEpochDay,
    dayLabel,
    epochDayToDate,
    formatNumber,
    gramText,
    goalGrams,
    inputText,
    kcalText,
    parseDecimal,
    scaleNutrition,
    sumNutrition,
    todayEpochDay,
  } from '../lib/format.ts'
  import FoodInfo from '../lib/FoodInfo.svelte'
  import GoalBar from '../lib/GoalBar.svelte'
  import Icon from '../lib/Icon.svelte'
  import Modal from '../lib/Modal.svelte'
  import NutritionView from '../lib/Nutrition.svelte'
  import { router } from '../lib/router.svelte.ts'
  import Scores from '../lib/Scores.svelte'
  import { store } from '../lib/store.svelte.ts'
  import type { LogEntry, NutritionGoal } from '../lib/types.ts'

  let entries = $state<LogEntry[] | null>(null)
  let goal = $state<NutritionGoal>({ kcal: 2000, proteinPct: 30, carbsPct: 40, fatPct: 30 })
  let editing = $state<LogEntry | null>(null)
  let amount = $state('')

  const day = $derived(store.trackingDay)
  const total = $derived(sumNutrition(entries ?? []))
  const grams = $derived(goalGrams(goal))
  const remaining = $derived(goal.kcal - total.kcal)

  async function load() {
    const d = store.trackingDay
    try {
      const list = await api.get<LogEntry[]>(`/api/log?day=${d}`)
      if (d === store.trackingDay) entries = list
    } catch (e) {
      store.show(errorText(e))
    }
  }

  $effect(() => {
    void day
    void load()
  })

  $effect(() => {
    void api.get<NutritionGoal>('/api/goal').then((g) => (goal = g), () => {})
    return store.subscribe((t) => {
      if (t === 'log' || t === '*') void load()
    })
  })

  function setDay(d: number) {
    entries = null
    store.trackingDay = d
  }

  function amountText(e: LogEntry) {
    if (e.amountUnit === 'g') return `${formatNumber(e.amount)} g`
    if (e.amountUnit === '%') return `${formatNumber(e.amount)} % vom Rezept`
    return ''
  }

  function open(e: LogEntry) {
    editing = e
    amount = inputText(e.amount)
  }

  const editable = $derived(editing?.amountUnit === 'g' || editing?.amountUnit === '%')
  const amountValue = $derived(parseDecimal(amount))

  async function saveAmount() {
    const e = editing
    if (!e || !amountValue || amountValue <= 0) return
    editing = null
    try {
      await api.put(`/api/log/${e.id}/amount`, { amount: amountValue })
      await load()
    } catch (err) {
      store.show(errorText(err))
    }
  }

  async function moveTo(d: number) {
    const e = editing
    if (!e || d === e.day) return
    editing = null
    try {
      await api.put(`/api/log/${e.id}/day`, { day: d })
      await load()
      store.show(`„${e.name}“ verschoben (${dayLabel(d)})`)
    } catch (err) {
      store.show(errorText(err))
    }
  }

  async function remove() {
    const e = editing
    if (!e) return
    editing = null
    try {
      await api.del(`/api/log/${e.id}`)
      await load()
      store.show(`„${e.name}“ gelöscht`, {
        label: 'Rückgängig',
        run: () => void api.post('/api/log/restore', e).then(load, (err) => store.show(errorText(err))),
      })
    } catch (err) {
      store.show(errorText(err))
    }
  }

  function isoDate(d: number) {
    const date = epochDayToDate(d)
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
  }
</script>

<header class="topbar">
  <h1>Tracking</h1>
  <a class="icon-btn" href="#/tracking/history" aria-label="Kalender & Verlauf"><Icon name="calendar" /></a>
  <a class="icon-btn" href="#/tracking/foods" aria-label="Meine Lebensmittel"><Icon name="label" /></a>
  <a class="icon-btn" href="#/tracking/goals" aria-label="Ziele"><Icon name="flag" /></a>
</header>

<main class="page">
  <div class="row daynav">
    <button class="icon-btn" aria-label="Vorheriger Tag" onclick={() => setDay(day - 1)}><Icon name="left" /></button>
    <a class="grow center day" href="#/tracking/history">{dayLabel(day)}</a>
    <button class="icon-btn" aria-label="Nächster Tag" onclick={() => setDay(day + 1)}><Icon name="right" /></button>
  </div>
  {#if day !== todayEpochDay()}
    <div class="center"><button class="btn text" onclick={() => setDay(todayEpochDay())}>Zu heute</button></div>
  {/if}

  <div class="card stack summary">
    <div class="row total">
      <strong class="big">{formatNumber(total.kcal)}</strong>
      <span class="muted">/ {goal.kcal} kcal</span>
      <span class="grow"></span>
      <span class={['left', { over: remaining < 0 }]}>
        {remaining >= 0 ? `noch ${formatNumber(remaining)}` : `${formatNumber(-remaining)} drüber`}
      </span>
    </div>
    <GoalBar label="Kalorien" value={total.kcal} goal={goal.kcal} unit="kcal" />
    <GoalBar label="Eiweiß" value={total.protein} goal={grams.protein} unit="g" />
    <GoalBar label="Kohlenhydrate" value={total.carbs} goal={grams.carbs} unit="g" />
    <GoalBar label="Fett" value={total.fat} goal={grams.fat} unit="g" />
  </div>

  {#if entries === null}
    <div class="spinner"></div>
  {:else if entries.length === 0}
    <p class="muted center hint">
      Noch nichts eingetragen. Tippe auf „Hinzufügen“, um ein Lebensmittel zu suchen, einen Barcode zu scannen oder ein Rezept einzutragen.
    </p>
  {:else}
    <h3 class="section-title">Gegessen</h3>
    <ul class="list">
      {#each entries as e (e.id)}
        <li>
          <button class="list-item" onclick={() => open(e)}>
            <span class="grow">
              <span class="title">{e.name} <Scores nutriScore={e.nutriScore} nova={e.nova} /></span>
              <span class="sub">
                {[amountText(e), e.addedBy ? `von ${e.addedBy}` : '', `E ${gramText(e.protein)} · KH ${gramText(e.carbs)} · F ${gramText(e.fat)}`].filter(Boolean).join(' · ')}
              </span>
            </span>
            <strong class="kcal">{kcalText(e.kcal)}</strong>
          </button>
        </li>
      {/each}
    </ul>
  {/if}
</main>

<a class="fab" href="#/tracking/add"><Icon name="add" /> Hinzufügen</a>

{#if editing}
  {const e = $derived(editing)}
  <Modal title={e.name} onclose={() => (editing = null)}>
    <div class="stack">
      {#if e.addedBy}<div class="small muted">Eingetragen von {e.addedBy}</div>{/if}
      {#if editable}
        <label class="field">
          <span>{e.amountUnit === 'g' ? 'Menge (g)' : 'Anteil vom Rezept (%)'}</span>
          <input type="text" inputmode="decimal" bind:value={amount} onkeydown={(ev) => ev.key === 'Enter' && saveAmount()} />
        </label>
      {/if}
      <NutritionView n={editable && amountValue && e.amount > 0 ? scaleNutrition(e, amountValue / e.amount) : e} />
      <FoodInfo entry={e} factor={editable && amountValue && e.amount > 0 ? amountValue / e.amount : 1} />
      <label class="field">
        <span>Tag</span>
        <input
          type="date"
          value={isoDate(e.day)}
          onchange={(ev) => {
            const v = (ev.target as HTMLInputElement).value
            if (v) void moveTo(dateToEpochDay(new Date(v + 'T12:00:00')))
          }}
        />
      </label>
      <div class="row wrap">
        <button class="btn text danger" onclick={remove}><Icon name="delete" size={20} /> Löschen</button>
        {#if e.recipeId}
          <button
            class="btn text"
            onclick={() => {
              editing = null
              router.go(`/recipe/${e.recipeId}`)
            }}>Rezept öffnen</button
          >
        {/if}
      </div>
    </div>
    {#snippet actions()}
      {#if editable}
        <button class="btn text" onclick={() => (editing = null)}>Abbrechen</button>
        <button class="btn text" disabled={!amountValue || amountValue <= 0} onclick={saveAmount}>Speichern</button>
      {:else}
        <button class="btn text" onclick={() => (editing = null)}>Schließen</button>
      {/if}
    {/snippet}
  </Modal>
{/if}

<style>
  .daynav {
    margin: 4px 0;
  }
  .day {
    padding: 8px;
    font-weight: 600;
    font-size: 1.05rem;
    color: inherit;
    text-decoration: none;
  }
  .summary {
    margin-top: 8px;
  }
  .total {
    align-items: baseline;
  }
  .big {
    font-size: 2rem;
    font-weight: 600;
  }
  .left {
    font-weight: 600;
    color: var(--primary);
  }
  .left.over {
    color: var(--error);
  }
  .hint {
    margin-top: 32px;
  }
  .list-item .title,
  .list-item .sub {
    display: block;
  }
  .kcal {
    font-weight: 600;
    white-space: nowrap;
  }
  input[type='date'] {
    width: 100%;
    font: inherit;
    font-size: 16px;
    color: var(--on-surface);
    background: var(--surface);
    border: 1px solid var(--outline);
    border-radius: 12px;
    padding: 10px 14px;
    min-height: 46px;
  }
</style>
