<script lang="ts">
  // Nutri-Score und NOVA-Gruppe als kleine Abzeichen (Farben wie auf den Packungen).
  import { NOVA_LABELS } from './format.ts'

  let {
    nutriScore = null,
    nova = null,
    large = false,
  }: { nutriScore?: string | null; nova?: number | null; large?: boolean } = $props()

  const grade = $derived(nutriScore && /^[a-e]$/.test(nutriScore) ? nutriScore : null)
  const group = $derived(nova && nova >= 1 && nova <= 4 ? nova : null)
</script>

{#if grade || group}
  <span class={['scores', { large }]}>
    {#if grade}
      <span class="score ns-{grade}" title="Nutri-Score {grade.toUpperCase()}">
        {#if large}<span class="label">Nutri-Score</span>{/if}
        <b>{grade.toUpperCase()}</b>
      </span>
    {/if}
    {#if group}
      <span class="score nova-{group}" title="NOVA {group}: {NOVA_LABELS[group]}">
        <span class="label">NOVA</span>
        <b>{group}</b>
      </span>
    {/if}
  </span>
{/if}

<style>
  .scores {
    display: inline-flex;
    gap: 4px;
    vertical-align: middle;
    flex-shrink: 0;
  }
  .score {
    display: inline-flex;
    align-items: center;
    gap: 3px;
    border-radius: 6px;
    padding: 0 5px;
    font-size: 0.68rem;
    line-height: 16px;
    font-weight: 600;
    white-space: nowrap;
  }
  .large .score {
    font-size: 0.85rem;
    line-height: 26px;
    padding: 0 9px;
    border-radius: 8px;
    gap: 6px;
  }
  .large .score b {
    font-size: 1.05rem;
  }
  .label {
    font-weight: 500;
    opacity: 0.9;
  }
  .ns-a {
    background: #038141;
    color: #fff;
  }
  .ns-b {
    background: #85bb2f;
    color: #10220a;
  }
  .ns-c {
    background: #fecb02;
    color: #2a2100;
  }
  .ns-d {
    background: #ee8100;
    color: #fff;
  }
  .ns-e {
    background: #e63e11;
    color: #fff;
  }
  .nova-1 {
    background: #00aa00;
    color: #fff;
  }
  .nova-2 {
    background: #ffcc00;
    color: #2a2100;
  }
  .nova-3 {
    background: #ff6600;
    color: #fff;
  }
  .nova-4 {
    background: #d40000;
    color: #fff;
  }
</style>
