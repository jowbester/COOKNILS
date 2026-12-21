<script lang="ts">
  // Menge eines Lebensmittels in Gramm, mit Vorschau der Nährwerte.
  import { foodName, formatNumber, inputText, nutritionLine, parseDecimal, per100, per100Of } from './format.ts'
  import Icon from './Icon.svelte'
  import Modal from './Modal.svelte'
  import Scores from './Scores.svelte'
  import NutritionView from './Nutrition.svelte'
  import { Split } from './split.svelte.ts'
  import SplitSection from './SplitSection.svelte'
  import type { Food, Portion } from './types.ts'

  let {
    food,
    initialGrams = null,
    title,
    confirmLabel,
    hint,
    favorite,
    ontogglefavorite,
    share = false,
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
    /** Mittracken für andere Personen anbieten */
    share?: boolean
    onclose: () => void
    /** eigene Menge (0 = nur für andere) und Mengen für andere Personen */
    onconfirm: (grams: number, others: Portion[]) => void
  } = $props()

  // svelte-ignore state_referenced_locally
  const split = share ? new Split() : null
  // svelte-ignore state_referenced_locally
  let grams = $state(inputText(initialGrams ?? food.servingGrams ?? 100))
  const g = $derived(parseDecimal(grams))
  const splitting = $derived(split?.active ?? false)
  const shown = $derived(splitting ? (split!.own > 0 ? split!.own : null) : g)
  const canConfirm = $derived(splitting ? split!.valid : !!g && g > 0)

  function setGrams(v: string) {
    grams = v
    if (split?.active) split.spread(parseDecimal(v))
  }

  function confirm() {
    if (!canConfirm) return
    if (split?.active) onconfirm(split.own, split.others)
    else if (g) onconfirm(g, [])
  }
  const portion = $derived(food.servingGrams ?? null)
  const extraLine = $derived.by(() => {
    const x = food.extra100
    if (!x) return ''
    const parts: [string, number | null | undefined][] = [
      ['gesättigte Fettsäuren', x.saturatedFat],
      ['Zucker', x.sugar],
      ['Ballaststoffe', x.fiber],
      ['Salz', x.salt],
    ]
    return parts
      .filter((p): p is [string, number] => p[1] != null)
      .map(([l, v]) => `${l} ${formatNumber(v, v < 10 ? 1 : 0)} g`)
      .join(' · ')
  })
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
  <div class="name">{foodName(food)} <Scores nutriScore={food.nutriScore} nova={food.nova} /></div>
  <div class="muted small">pro 100 g: {nutritionLine(per100Of(food))}</div>
  {#if extraLine}<div class="muted small">{extraLine}</div>{/if}
  {#if hint}<p class="small">{hint}</p>{/if}
  <label class="field amount">
    <span>{splitting ? 'Gesamtmenge (g)' : 'Menge (g)'}</span>
    <input
      type="text"
      inputmode="decimal"
      bind:value={() => grams, setGrams}
      onkeydown={(e) => e.key === 'Enter' && confirm()}
    />
  </label>
  <div class="chips wrap">
    {#if portion}
      {#each [0.5, 1, 2] as f (f)}
        <button class={['chip', { selected: g === portion * f }]} onclick={() => setGrams(inputText(portion * f))}>
          {formatNumber(f, 1)} Portion ({formatNumber(portion * f)} g)
        </button>
      {/each}
    {/if}
    {#each [50, 100, 200] as v (v)}
      <button class={['chip', { selected: g === v }]} onclick={() => setGrams(String(v))}>{v} g</button>
    {/each}
  </div>
  {#if split}
    <SplitSection {split} total={g} unit="g" kcalOf={(a) => per100(per100Of(food), a).kcal} />
  {/if}
  {#if shown}
    <div class="preview">
      {#if splitting}<div class="small muted">Deine Menge: {formatNumber(shown)} g</div>{/if}
      <NutritionView n={per100(per100Of(food), shown)} />
    </div>
  {/if}
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button class="btn text" disabled={!canConfirm} onclick={confirm}>{confirmLabel}</button>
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
