<script lang="ts">
  // Schalter „Für mehrere Personen“ und – wenn aktiv – eine Zeile je Person mit Menge und kcal.
  import { formatNumber, kcalText } from './format.ts'
  import type { Split } from './split.svelte.ts'

  let {
    split,
    total,
    unit,
    kcalOf,
  }: {
    split: Split
    total: number | null
    unit: string
    kcalOf: (amount: number) => number
  } = $props()
</script>

{#if split.available}
  <label class="row toggle">
    <input type="checkbox" checked={split.active} onchange={(e) => split.setActive((e.target as HTMLInputElement).checked, total)} />
    <span>
      Für mehrere Personen
      <small class="muted">Gesamtmenge aufteilen und bei den anderen mit eintragen</small>
    </span>
  </label>
  {#if split.active}
    <div class="people">
      {#each split.people as p (p.id)}
        {const on = $derived(split.isSelected(p.id))}
        <div class="row person">
          <input
            type="checkbox"
            checked={on}
            aria-label={`${p.name} mit eintragen`}
            onchange={() => split.toggle(p.id, total)}
          />
          <span class="who">{p.name}{p.isMe ? ' (du)' : ''}</span>
          <input type="text" inputmode="decimal" class="amount" disabled={!on} bind:value={split.amounts[p.id]} aria-label={`Menge für ${p.name}`} />
          <span class="unit">{unit}</span>
          <span class="kcal small">{on ? kcalText(kcalOf(split.amount(p.id))) : ''}</span>
        </div>
      {/each}
      {#if total != null && Math.abs(split.sum - total) > 0.05}
        <div class="small warn">Verteilt: {formatNumber(split.sum, 1)} von {formatNumber(total, 1)} {unit}</div>
      {/if}
    </div>
  {/if}
{/if}

<style>
  .toggle {
    margin-top: 12px;
    cursor: pointer;
  }
  .toggle small {
    display: block;
    font-size: 0.78rem;
  }
  .people {
    display: flex;
    flex-direction: column;
    gap: 6px;
    margin-top: 8px;
  }
  .who {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .amount {
    width: 90px;
    padding: 8px 10px;
    text-align: right;
  }
  .unit {
    width: 1.2em;
  }
  .kcal {
    width: 72px;
    text-align: right;
  }
  .warn {
    color: var(--error, #b3261e);
  }
</style>
