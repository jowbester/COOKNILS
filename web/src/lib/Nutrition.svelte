<script lang="ts">
  // Vier Werte nebeneinander: kcal, Eiweiß, Kohlenhydrate, Fett.
  import { formatNumber, gramText } from './format.ts'
  import type { Nutrition } from './types.ts'

  let { n }: { n: Nutrition } = $props()
</script>

<div class="values">
  <div><strong>{formatNumber(n.kcal)}</strong><span>kcal</span></div>
  <div><strong>{gramText(n.protein)}</strong><span>Eiweiß</span></div>
  <div><strong>{gramText(n.carbs)}</strong><span>Kohlenh.</span></div>
  <div><strong>{gramText(n.fat)}</strong><span>Fett</span></div>
</div>

<style>
  .values {
    display: flex;
    justify-content: space-between;
    gap: 8px;
  }
  .values div {
    display: flex;
    flex-direction: column;
    align-items: center;
  }
  strong {
    font-size: 1.1rem;
    font-weight: 600;
  }
  span {
    font-size: 0.75rem;
    color: var(--on-surface-variant);
  }
</style>
