<script lang="ts">
  // Etwas ins Tagebuch eintragen: Lebensmittel, Barcode, Rezept oder nur kcal.
  import AmountDialog from '../lib/AmountDialog.svelte'
  import { api, errorText } from '../lib/api.ts'
  import FoodSearch from '../lib/FoodSearch.svelte'
  import { dayLabel, foodName, formatNumber, parseDecimal, per100, per100Of, scaleNutrition } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import Modal from '../lib/Modal.svelte'
  import RecipePicker from '../lib/RecipePicker.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import TrackRecipeDialog from '../lib/TrackRecipeDialog.svelte'
  import { trackedText } from '../lib/split.svelte.ts'
  import type { Food, Portion, Recipe } from '../lib/types.ts'

  const day = store.trackingDay
  let food = $state<Food | null>(null)
  let pickRecipe = $state(false)
  let recipe = $state<Recipe | null>(null)
  let quick = $state<{ name: string; kcal: string; protein: string; carbs: string; fat: string } | null>(null)

  function done(message: string) {
    store.show(message)
    router.back('/tracking')
  }

  async function logFood(grams: number, others: Portion[]) {
    const f = food
    food = null
    if (!f) return
    try {
      await api.post('/api/log/food', { day, food: f, grams, others })
      done(`${foodName(f)}: ${trackedText(per100(per100Of(f), grams).kcal, others)}`)
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function toggleFavorite() {
    if (!food) return
    try {
      food = await api.put<Food>('/api/foods/favorite', { food, favorite: !food.favorite })
      store.show(food.favorite ? 'Als Favorit gespeichert' : 'Aus Favoriten entfernt')
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function logRecipe(percent: number, d: number, others: Portion[]) {
    const r = recipe
    recipe = null
    if (!r?.effectiveNutrition) return
    try {
      await api.post('/api/log/recipe', { day: d, recipeId: r.id, percent, others })
      done(trackedText(r.effectiveNutrition.kcal * r.servings * (percent / 100), others, ` (${dayLabel(d)})`))
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function logQuick() {
    const q = quick
    const kcal = parseDecimal(q?.kcal)
    if (!q || kcal === null) return
    quick = null
    try {
      await api.post('/api/log/quick', {
        day,
        name: q.name,
        nutrition: { kcal, protein: parseDecimal(q.protein) ?? 0, carbs: parseDecimal(q.carbs) ?? 0, fat: parseDecimal(q.fat) ?? 0 },
      })
      done(`${formatNumber(kcal)} kcal eingetragen`)
    } catch (e) {
      store.show(errorText(e))
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/tracking')}><Icon name="back" /></button>
  <h1>Hinzufügen – {dayLabel(day)}</h1>
</header>

<main class="page">
  <FoodSearch onpick={(f) => (food = f)}>
    {#snippet extra()}
      <button class="chip" onclick={() => (pickRecipe = true)}><Icon name="book" size={18} /> Rezept</button>
      <button class="chip" onclick={() => (quick = { name: '', kcal: '', protein: '', carbs: '', fat: '' })}>
        <Icon name="bolt" size={18} /> Nur kcal
      </button>
    {/snippet}
  </FoodSearch>
</main>

{#if food}
  <AmountDialog
    {food}
    title="Wie viel?"
    confirmLabel="Eintragen"
    favorite={food.favorite}
    ontogglefavorite={toggleFavorite}
    share
    onclose={() => (food = null)}
    onconfirm={logFood}
  />
{/if}

{#if pickRecipe}
  <RecipePicker
    onclose={() => (pickRecipe = false)}
    onpick={(r) => {
      pickRecipe = false
      if (r.effectiveNutrition) recipe = r
      else store.show('Keine Nährwerte – im Rezept unter „Nährwerte“ hinterlegen')
    }}
  />
{/if}

{#if recipe?.effectiveNutrition}
  <TrackRecipeDialog
    title={recipe.title}
    whole={scaleNutrition(recipe.effectiveNutrition, recipe.servings)}
    servings={recipe.servings}
    servingsLabel={recipe.servingsLabel}
    onclose={() => (recipe = null)}
    onconfirm={logRecipe}
  />
{/if}

{#if quick}
  <Modal title="Schnelleintrag" onclose={() => (quick = null)}>
    <div class="stack">
      <label class="field"><span>Bezeichnung</span><input type="text" bind:value={quick.name} placeholder="z. B. Kuchen beim Bäcker" /></label>
      <label class="field"><span>kcal</span><input type="text" inputmode="decimal" bind:value={quick.kcal} /></label>
      <div class="grid">
        <label class="field"><span>Eiweiß (g)</span><input type="text" inputmode="decimal" bind:value={quick.protein} /></label>
        <label class="field"><span>Kohlenh. (g)</span><input type="text" inputmode="decimal" bind:value={quick.carbs} /></label>
        <label class="field"><span>Fett (g)</span><input type="text" inputmode="decimal" bind:value={quick.fat} /></label>
      </div>
    </div>
    {#snippet actions()}
      <button class="btn text" onclick={() => (quick = null)}>Abbrechen</button>
      <button class="btn text" disabled={parseDecimal(quick?.kcal) === null} onclick={logQuick}>Eintragen</button>
    {/snippet}
  </Modal>
{/if}

<style>
  .grid {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 8px;
  }
</style>
