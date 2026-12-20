<script lang="ts">
  // Ein Zubereitungsschritt mit Nummer; Zwischenüberschriften ohne Nummer.
  import { isStepHeader } from './format.ts'

  let {
    number,
    text,
    active = false,
    large = false,
    onclick,
  }: { number: number; text: string; active?: boolean; large?: boolean; onclick?: () => void } = $props()
</script>

{#if isStepHeader(text)}
  <div class={['header', { large }]}>{text.slice(0, -1)}</div>
{:else if onclick}
  <button class={['step', { active, large }]} {onclick}>
    <span class="num">{number}</span><span class="text">{text}</span>
  </button>
{:else}
  <div class={['step', { large }]}>
    <span class="num">{number}</span><span class="text">{text}</span>
  </div>
{/if}

<style>
  .header {
    margin: 12px 0 4px;
    font-weight: 600;
    color: var(--primary);
  }
  .step {
    display: flex;
    gap: 12px;
    width: 100%;
    padding: 10px;
    border-radius: 12px;
    text-align: left;
    line-height: 1.5;
  }
  .step.active {
    background: var(--primary-container);
    color: var(--on-primary-container);
  }
  .num {
    flex-shrink: 0;
    width: 28px;
    height: 28px;
    border-radius: 50%;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 0.85rem;
    font-weight: 600;
    background: var(--secondary-container);
    color: var(--on-secondary-container);
  }
  .active .num {
    background: var(--primary);
    color: var(--on-primary);
  }
  .text {
    flex: 1;
    white-space: pre-line;
  }
  .large {
    font-size: 1.2rem;
  }
  .large .num {
    width: 34px;
    height: 34px;
    font-size: 1rem;
  }
</style>
