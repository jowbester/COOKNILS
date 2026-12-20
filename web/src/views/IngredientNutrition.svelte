<script lang="ts">
  // Zutaten eines Rezepts Lebensmitteln zuordnen, damit die Nährwerte berechnet werden.
  import AmountDialog from '../lib/AmountDialog.svelte'
  import { api, errorText } from '../lib/api.ts'
  import FoodSearch from '../lib/FoodSearch.svelte'
  import { foodName, formatNumber, kcalText, perLabel } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import NutritionView from '../lib/Nutrition.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { Food, IngredientInfo, RecipeNutrition } from '../lib/types.ts'

  let { id }: { id: string } = $props()

  const r = $derived(store.recipe(id))
  let data = $state<RecipeNutrition | null>(null)
  let picking = $state<IngredientInfo | null>(null)
  let amount = $state<{ ing: IngredientInfo; food: Food; grams: number | null } | null>(null)

  async function load() {
    try {
      data = await api.get<RecipeNutrition>(`/api/recipes/${id}/nutrition`)
    } catch (e) {
      store.show(errorText(e))
    }
  }

  $effect(() => {
    void load()
    return store.subscribe((t) => {
      if (t === 'recipes' || t === 'foods' || t === '*') void load()
    })
  })

  /** Vorschlag in Gramm für die Menge im Rezept. */
  function suggest(ing: IngredientInfo, food: Food): number | null {
    const per = ing.gramsPerUnit ?? food.servingGrams ?? null
    return per == null ? null : ing.units * per
  }

  function pick(food: Food) {
    const ing = picking
    picking = null
    if (ing) amount = { ing, food, grams: suggest(ing, food) }
  }

  async function link(grams: number) {
    if (!amount) return
    const { ing, food } = amount
    amount = null
    try {
      data = await api.put<RecipeNutrition>(`/api/recipes/${id}/ingredients/link`, { index: ing.index, food, grams })
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function unlink(ing: IngredientInfo) {
    try {
      data = await api.put<RecipeNutrition>(`/api/recipes/${id}/ingredients/unlink`, { index: ing.index })
    } catch (e) {
      store.show(errorText(e))
    }
  }

  function open(ing: IngredientInfo) {
    if (ing.link) amount = { ing, food: ing.link.food, grams: ing.grams ?? null }
    else picking = ing
  }
</script>

{#if picking}
  <header class="topbar">
    <button class="icon-btn" aria-label="Zurück" onclick={() => (picking = null)}><Icon name="back" /></button>
    <h1>{picking.raw}</h1>
  </header>
  <main class="page">
    <FoodSearch onpick={pick} />
  </main>
{:else}
  <header class="topbar">
    <button class="icon-btn" aria-label="Zurück" onclick={() => router.back(`/recipe/${id}`)}><Icon name="back" /></button>
    <h1>Zutaten zuordnen</h1>
  </header>

  <main class="page">
    {#if !r || !data}
      <div class="spinner"></div>
    {:else}
      <div class="card stack">
        <div class="muted small">
          {perLabel(r.servingsLabel).replace(/^p/, 'P')} (Rezept für {r.servings}
          {r.servingsLabel})
        </div>
        <NutritionView n={data.computedPerServing ?? { kcal: 0, protein: 0, carbs: 0, fat: 0 }} />
        <div class="muted small">{data.mapped} von {data.ingredientCount} Zutaten zugeordnet</div>
      </div>
      <p class="muted small">
        Tippe auf eine Zutat und wähle das passende Lebensmittel. Die Menge wird aus dem Rezept übernommen und kann angepasst werden.
        Kleinigkeiten wie Salz kannst du weglassen.
      </p>
      <ul class="list">
        {#each data.ingredients as ing (ing.index)}
          {#if ing.isHeader}
            <li class="header">{ing.raw.replace(/:$/, '')}</li>
          {:else}
            <li class="list-item ing">
              <button class="grow pick" onclick={() => open(ing)}>
                <div class="title">{ing.raw}</div>
                {#if ing.link}
                  <div class="sub linked">
                    → {foodName(ing.link.food)}, {formatNumber(ing.grams ?? 0)} g · {kcalText(ing.nutrition?.kcal ?? 0)}
                  </div>
                {:else}
                  <div class="sub">nicht zugeordnet</div>
                {/if}
              </button>
              <button
                class="icon-btn"
                aria-label={ing.link ? 'Anderes Lebensmittel' : 'Lebensmittel suchen'}
                onclick={() => (picking = ing)}><Icon name="search" /></button
              >
              {#if ing.link}
                <button class="icon-btn" aria-label="Zuordnung entfernen" onclick={() => unlink(ing)}><Icon name="close" /></button>
              {/if}
            </li>
          {/if}
        {/each}
      </ul>
    {/if}
  </main>
{/if}

{#if amount}
  <AmountDialog
    food={amount.food}
    initialGrams={amount.grams}
    title="Menge im Rezept"
    confirmLabel="Übernehmen"
    hint="Laut Rezept: {amount.ing.raw}"
    onclose={() => (amount = null)}
    onconfirm={link}
  />
{/if}

<style>
  .card {
    margin-top: 8px;
  }
  .header {
    margin: 16px 4px 4px;
    font-weight: 600;
    color: var(--primary);
  }
  .ing {
    padding: 0;
    gap: 0;
  }
  .pick {
    text-align: left;
    padding: 8px 4px;
    min-height: 56px;
  }
  .linked {
    color: var(--primary);
  }
</style>
