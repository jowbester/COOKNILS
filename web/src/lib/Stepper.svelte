<script lang="ts">
  // Portionen +/-: "−  4 Portionen  +"
  import Icon from './Icon.svelte'

  let { value, label, onchange, min = 1, max = 99 }: { value: number; label: string; onchange: (v: number) => void; min?: number; max?: number } =
    $props()
</script>

<div class="stepper">
  <button class="icon-btn" aria-label="Weniger" disabled={value <= min} onclick={() => onchange(value - 1)}><Icon name="remove" /></button>
  <span class="value">{value} {label}</span>
  <button class="icon-btn" aria-label="Mehr" disabled={value >= max} onclick={() => onchange(value + 1)}><Icon name="add" /></button>
</div>

<style>
  .stepper {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    border-radius: 24px;
    background: var(--surface-container);
  }
  .value {
    min-width: 110px;
    text-align: center;
    font-weight: 500;
  }
  .icon-btn:disabled {
    opacity: 0.35;
  }
</style>
