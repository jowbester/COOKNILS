<script lang="ts">
  // Menge eines Lebensmittels in Gramm, mit Vorschau der Nährwerte.
  import { foodName, formatNumber, inputText, nutritionLine, parseDecimal, per100, per100Of } from './format.ts'
  import Icon from './Icon.svelte'
  import Modal from './Modal.svelte'
  import NutritionView from './Nutrition.svelte'
  import type { Food } from './types.ts'

  let {
    food,
    initialGrams = null,
    title,
    confirmLabel,
    hint,
    favorite,
    ontogglefavorite,
    onclose,
    onconfirm,
  }: {
    food: Food
    initialGrams?: number | null
    title: string
    confirmLabel: string
    hint?: string
    favorite?: boolean
    ontogglefavorite?: () => void
    onclose: () => void
    onconfirm: (grams: number) => void
  } = $props()

  // svelte-ignore state_referenced_locally
  let grams = $state(inputText(initialGrams ?? food.servingGrams ?? 100))
  const g = $derived(parseDecimal(grams))
  const portion = $derived(food.servingGrams ?? null)
</script>

<Modal {title} {onclose}>
  {#snippet header()}
    {#if ontogglefavorite}
      <button
        class={['icon-btn', { active: favorite }]}

        aria-label={favorite ? 'Aus Favoriten entfernen' : 'Als Favorit merken'}
        onclick={ontogglefavorite}
      >
        <Icon name={favorite ? 'star' : 'starOutline'} />
      </button>
    {/if}
  {/snippet}
  <div class="name">{foodName(food)}</div>
  <div class="muted small">pro 100 g: {nutritionLine(per100Of(food))}</div>
  {#if hint}<p class="small">{hint}</p>{/if}
  <label class="field amount">
    <span>Menge (g)</span>
    <input
      type="text"
      inputmode="decimal"
      bind:value={grams}
      onkeydown={(e) => e.key === 'Enter' && g && g > 0 && onconfirm(g)}
    />
  </label>
  <div class="chips wrap">
    {#if portion}
      {#each [0.5, 1, 2] as f (f)}
        <button class={['chip', { selected: g === portion * f }]} onclick={() => (grams = inputText(portion * f))}>
          {formatNumber(f, 1)} Portion ({formatNumber(portion * f)} g)
        </button>
      {/each}
    {/if}
    {#each [50, 100, 200] as v (v)}
      <button class={['chip', { selected: g === v }]} onclick={() => (grams = String(v))}>{v} g</button>
    {/each}
  </div>
  {#if g}
    <div class="preview"><NutritionView n={per100(per100Of(food), g)} /></div>
  {/if}
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button class="btn text" disabled={!g || g <= 0} onclick={() => g && onconfirm(g)}>{confirmLabel}</button>
  {/snippet}
</Modal>

<style>
  .name {
    font-weight: 600;
  }
  .amount {
    margin-top: 12px;
  }
  .preview {
    margin-top: 12px;
  }
</style>
