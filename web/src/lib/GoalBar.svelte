<script lang="ts">
  // Fortschrittsbalken für kcal oder ein Makro: "Eiweiß  45 / 120 g".
  import { formatNumber } from './format.ts'

  let { label, value, goal, unit }: { label: string; value: number; goal: number; unit: string } = $props()
  const over = $derived(goal > 0 && value > goal * 1.0001)
  const pct = $derived(goal <= 0 ? 0 : Math.min(100, (value / goal) * 100))
</script>

<div class={['bar', { over }]}>
  <div class="row">
    <span class="label">{label}</span>
    <span class="value">{formatNumber(value)} / {formatNumber(goal)} {unit}</span>
  </div>
  <div class="track"><div class="fill" style:width="{pct}%"></div></div>
</div>

<style>
  .row {
    display: flex;
    align-items: baseline;
    margin-bottom: 4px;
  }
  .label {
    flex: 1;
    font-weight: 500;
    font-size: 0.9rem;
  }
  .value {
    font-size: 0.8rem;
    color: var(--on-surface-variant);
  }
  .over .value {
    color: var(--error);
  }
  .track {
    height: 8px;
    border-radius: 4px;
    background: var(--surface-variant);
    overflow: hidden;
  }
  .fill {
    height: 100%;
    border-radius: 4px;
    background: var(--primary);
  }
  .over .fill {
    background: var(--error);
  }
</style>
