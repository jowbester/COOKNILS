<script lang="ts">
  // Persönliche Ziele: kcal pro Tag und Verteilung der Makros.
  import { api, errorText } from '../lib/api.ts'
  import { formatNumber, goalGrams } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { NutritionGoal } from '../lib/types.ts'

  let loaded = $state(false)
  let kcal = $state('')
  let protein = $state('')
  let carbs = $state('')
  let fat = $state('')
  let saving = $state(false)

  void api.get<NutritionGoal>('/api/goal').then(
    (g) => {
      kcal = String(g.kcal)
      protein = String(g.proteinPct)
      carbs = String(g.carbsPct)
      fat = String(g.fatPct)
      loaded = true
    },
    (e) => store.show(errorText(e)),
  )

  const goal = $derived<NutritionGoal>({
    kcal: parseInt(kcal) || 0,
    proteinPct: parseInt(protein) || 0,
    carbsPct: parseInt(carbs) || 0,
    fatPct: parseInt(fat) || 0,
  })
  const sum = $derived(goal.proteinPct + goal.carbsPct + goal.fatPct)
  const valid = $derived(goal.kcal >= 500 && goal.kcal <= 10000 && sum === 100)
  const grams = $derived(goalGrams(goal))

  const presets: [string, number, number, number][] = [
    ['Ausgewogen', 30, 40, 30],
    ['Viel Eiweiß', 40, 35, 25],
    ['Wenig Kohlenhydrate', 30, 20, 50],
    ['DGE-Empfehlung', 15, 55, 30],
  ]

  async function save() {
    saving = true
    try {
      await api.put('/api/goal', goal)
      store.show('Ziele gespeichert')
      router.back('/tracking')
    } catch (e) {
      store.show(errorText(e))
    } finally {
      saving = false
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/tracking')}><Icon name="back" /></button>
  <h1>Ziele</h1>
  <button class="btn text" disabled={!valid || saving} onclick={save}><Icon name="check" /> Speichern</button>
</header>

{#if !loaded}
  <div class="spinner"></div>
{:else}
  <main class="page stack">
    <label class="field">
      <span>Maximale Kalorien pro Tag (kcal)</span>
      <input type="text" inputmode="numeric" bind:value={kcal} />
      {#if goal.kcal < 500 || goal.kcal > 10000}<small class="err">Bitte zwischen 500 und 10000 kcal</small>{/if}
    </label>
    <div class="label">Makros (Anteil an den Kalorien)</div>
    {#each [['Eiweiß', grams.protein], ['Kohlenhydrate', grams.carbs], ['Fett', grams.fat]] as [label, g], i (label)}
      <div class="row macro">
        <span class="grow">{label}</span>
        {#if i === 0}
          <input type="text" inputmode="numeric" bind:value={protein} aria-label="{label} in Prozent" />
        {:else if i === 1}
          <input type="text" inputmode="numeric" bind:value={carbs} aria-label="{label} in Prozent" />
        {:else}
          <input type="text" inputmode="numeric" bind:value={fat} aria-label="{label} in Prozent" />
        {/if}
        <span class="pct">%</span>
        <span class="grams muted">≈ {formatNumber(Number(g))} g</span>
      </div>
    {/each}
    <div class={{ err: sum !== 100 }}>Summe: {sum} %{sum !== 100 ? ' – muss 100 % ergeben' : ''}</div>
    <div class="label">Vorlagen</div>
    <div class="chips wrap">
      {#each presets as [label, p, c, f] (label)}
        <button
          class={['chip', { selected: goal.proteinPct === p && goal.carbsPct === c && goal.fatPct === f }]}

          onclick={() => {
            protein = String(p)
            carbs = String(c)
            fat = String(f)
          }}>{label}</button
        >
      {/each}
    </div>
    <p class="muted small">Umrechnung: 1 g Eiweiß bzw. Kohlenhydrate = 4 kcal, 1 g Fett = 9 kcal.</p>
  </main>
{/if}

<style>
  .label {
    font-weight: 600;
  }
  .macro input {
    width: 76px;
    text-align: right;
  }
  .grams {
    width: 70px;
    text-align: right;
  }
  .err {
    color: var(--error);
  }
</style>
