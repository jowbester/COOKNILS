<script lang="ts">
  // "Wie viel hast du gegessen?" – Anteil des ganzen Rezepts eintragen.
  import { formatNumber, kcalText, scaleNutrition, todayEpochDay } from './format.ts'
  import Modal from './Modal.svelte'
  import NutritionView from './Nutrition.svelte'
  import { Split } from './split.svelte.ts'
  import SplitSection from './SplitSection.svelte'
  import type { Nutrition, Portion } from './types.ts'

  let {
    title,
    whole,
    servings,
    servingsLabel,
    onclose,
    onconfirm,
  }: {
    title: string
    whole: Nutrition
    servings: number
    servingsLabel: string
    onclose: () => void
    /** eigener Anteil (0 = nur für andere), Tag und Anteile anderer Personen, jeweils in % des ganzen Rezepts */
    onconfirm: (percent: number, day: number, others: Portion[]) => void
  } = $props()

  const split = new Split()

  const onePortion = $derived(100 / Math.max(1, servings))
  // svelte-ignore state_referenced_locally
  let percent = $state(Math.min(100, Math.round(100 / Math.max(1, servings))))
  let yesterday = $state(false)
  const shown = $derived(split.active ? (split.own > 0 ? split.own : null) : percent)

  function setPercent(v: number) {
    percent = v
    if (split.active) split.spread(v)
  }

  function confirm() {
    const day = todayEpochDay() - (yesterday ? 1 : 0)
    if (split.active) onconfirm(split.own, day, split.others)
    else onconfirm(percent, day, [])
  }

  const options = $derived.by(() => {
    const list: [string, number][] = []
    if (servings > 1) {
      list.push(['1 Portion', onePortion])
      if (servings > 2) list.push(['2 Portionen', onePortion * 2])
    }
    list.push(['25 %', 25], ['50 %', 50], ['Alles', 100])
    return list
  })
</script>

<Modal title={split.active ? 'Wie viel wurde gegessen?' : 'Wie viel hast du gegessen?'} {onclose}>
  <p class="name">{title}</p>
  <p class="muted small">Ganzes Rezept ({servings} {servingsLabel}): {kcalText(whole.kcal)}</p>
  <div class="big">{formatNumber(percent)} %</div>
  <div class="muted small center">≈ {formatNumber(percent / onePortion, 1)} {servingsLabel}</div>
  <input type="range" min="1" max="100" step="1" bind:value={() => percent, (v) => setPercent(Number(v))} />
  <div class="chips wrap">
    {#each options as [label, value] (label)}
      <button class={['chip', { selected: Math.abs(percent - value) < 0.5 }]} onclick={() => setPercent(Math.min(100, Math.max(1, value)))}>
        {label}
      </button>
    {/each}
  </div>
  <SplitSection {split} total={percent} unit="%" kcalOf={(p) => (whole.kcal * p) / 100} />
  {#if shown}
    {#if split.active}<div class="small muted mine">Dein Anteil: {formatNumber(shown, 1)} %</div>{/if}
    <NutritionView n={scaleNutrition(whole, shown / 100)} />
  {/if}
  <div class="chips">
    <button class={['chip', { selected: !yesterday }]} onclick={() => (yesterday = false)}>Heute</button>
    <button class={['chip', { selected: yesterday }]} onclick={() => (yesterday = true)}>Gestern</button>
  </div>
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button class="btn filled" disabled={split.active && !split.valid} onclick={confirm}>Tracken</button>
  {/snippet}
</Modal>

<style>
  .name {
    margin: 0;
    font-weight: 600;
  }
  .big {
    margin-top: 12px;
    font-size: 2rem;
    text-align: center;
  }
  .mine {
    margin-top: 8px;
  }
  input[type='range'] {
    width: 100%;
    margin: 12px 0 4px;
    accent-color: var(--primary);
  }
</style>
