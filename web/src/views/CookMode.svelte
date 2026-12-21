<script lang="ts">
  // Kochmodus: große Schrift, Zutaten abhaken, aktuellen Schritt markieren, Bildschirm bleibt an.
  import { api, errorText } from '../lib/api.ts'
  import { dayLabel, formatNumber, parseIngredient, quantityText, scaleNutrition, stepNumbers } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { router } from '../lib/router.svelte.ts'
  import StepRow from '../lib/StepRow.svelte'
  import Stepper from '../lib/Stepper.svelte'
  import { store } from '../lib/store.svelte.ts'
  import TrackRecipeDialog from '../lib/TrackRecipeDialog.svelte'
  import { trackedText } from '../lib/split.svelte.ts'
  import type { Nutrition, Portion, RecipeNutrition } from '../lib/types.ts'

  let { id }: { id: string } = $props()

  const r = $derived(store.recipe(id))
  let chosen = $state<number | null>(Number(router.query.get('servings')) || null)
  const servings = $derived(chosen ?? r?.servings ?? 1)
  const factor = $derived(r ? servings / Math.max(1, r.servings) : 1)
  const ingredients = $derived((r?.ingredients ?? []).filter((l) => l.trim()).map(parseIngredient))
  const numbers = $derived(stepNumbers(r?.steps ?? []))
  let checked = $state<Set<number>>(new Set())
  let active = $state(0)
  let perServing = $state<Nutrition | null>(null)

  // Bildschirm anlassen (Safari ab iOS 16.4); nach dem Zurückkehren neu anfordern
  $effect(() => {
    let lock: WakeLockSentinel | null = null
    let stopped = false
    const request = async () => {
      try {
        if (document.visibilityState === 'visible' && 'wakeLock' in navigator) lock = await navigator.wakeLock.request('screen')
        if (stopped) void lock?.release()
      } catch {
        // nicht unterstützt oder abgelehnt
      }
    }
    void request()
    document.addEventListener('visibilitychange', request)
    return () => {
      stopped = true
      document.removeEventListener('visibilitychange', request)
      void lock?.release()
    }
  })

  function toggle(i: number) {
    const next = new Set(checked)
    if (next.has(i)) next.delete(i)
    else next.add(i)
    checked = next
  }

  async function openTrack() {
    try {
      const n = await api.get<RecipeNutrition>(`/api/recipes/${id}/nutrition`)
      if (!n.perServing) store.show('Keine Nährwerte – im Rezept unter „Nährwerte“ hinterlegen')
      else perServing = n.perServing
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function track(percent: number, day: number, others: Portion[]) {
    const n = perServing
    perServing = null
    if (!n) return
    try {
      await api.post('/api/log/recipe', { day, recipeId: id, percent, servings, others })
      store.show(trackedText(n.kcal * servings * (percent / 100), others, ` (${dayLabel(day)})`))
    } catch (e) {
      store.show(errorText(e))
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Kochmodus beenden" onclick={() => router.back(`/recipe/${id}`)}><Icon name="back" /></button>
  <h1>{r?.title ?? ''}</h1>
  {#if r}
    <button class="icon-btn" aria-label="Gegessen – tracken" onclick={openTrack}><Icon name="fire" /></button>
    <div class="stepper-wrap"><Stepper value={servings} label={r.servingsLabel} onchange={(v) => (chosen = v)} /></div>
  {/if}
</header>

{#if r}
  <main class="cook">
    <section class="ingredients">
      <h2>Zutaten</h2>
      {#each ingredients as ing, i (i)}
        {#if ing.isHeader}
          <div class="header">{ing.raw.trim().replace(/:$/, '')}</div>
        {:else}
          <button class={['ing', { checked: checked.has(i) }]} onclick={() => toggle(i)}>
            <span class="box"><input type="checkbox" checked={checked.has(i)} tabindex="-1" /></span>
            <span class="qty">{quantityText(ing, factor)}</span>
            <span class="name">{ing.amount == null ? ing.raw.trim() : ing.name}</span>
          </button>
        {/if}
      {/each}
    </section>
    <section class="steps">
      <h2>Zubereitung</h2>
      {#each r.steps as step, i (i)}
        <StepRow number={numbers[i]} text={step} large active={active === i} onclick={() => (active = i)} />
      {/each}
    </section>
  </main>

  {#if perServing}
    <TrackRecipeDialog
      title={r.title}
      whole={scaleNutrition(perServing, servings)}
      {servings}
      servingsLabel={r.servingsLabel}
      onclose={() => (perServing = null)}
      onconfirm={track}
    />
  {/if}
{:else if store.recipes !== null}
  <div class="page empty"><p>Dieses Rezept gibt es nicht mehr.</p></div>
{/if}

<style>
  .cook {
    max-width: 1200px;
    margin: 0 auto;
    padding: 8px 12px calc(48px + var(--bottom));
    font-size: 1.2rem;
    line-height: 1.45;
  }
  h2 {
    margin: 8px 4px;
    font-size: 1.35rem;
    font-weight: 500;
  }
  .steps {
    margin-top: 16px;
  }
  @media (orientation: landscape) and (min-width: 700px) {
    .cook {
      display: grid;
      grid-template-columns: 2fr 3fr;
      gap: 0 16px;
      height: calc(100dvh - 60px - var(--top));
      padding-bottom: 0;
    }
    .ingredients,
    .steps {
      margin: 0;
      overflow-y: auto;
      padding-bottom: calc(32px + var(--bottom));
    }
    .ingredients {
      border-right: 1px solid color-mix(in srgb, var(--outline) 40%, transparent);
      padding-right: 12px;
    }
  }
  .header {
    margin: 14px 4px 4px;
    font-weight: 600;
    color: var(--primary);
  }
  .ing {
    display: flex;
    align-items: flex-start;
    gap: 12px;
    width: 100%;
    padding: 8px 4px;
    text-align: left;
    border-radius: 10px;
  }
  .ing .box {
    padding-top: 3px;
    pointer-events: none;
  }
  .qty {
    flex: 0 0 96px;
    text-align: right;
    font-weight: 600;
  }
  .name {
    flex: 1;
  }
  .ing.checked {
    color: var(--on-surface-variant);
  }
  .ing.checked .name,
  .ing.checked .qty {
    text-decoration: line-through;
  }
  .stepper-wrap {
    margin-right: 4px;
  }
  @media (max-width: 480px) {
    .stepper-wrap :global(.value) {
      min-width: 0;
      font-size: 0.85rem;
    }
  }
</style>
