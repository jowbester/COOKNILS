<script lang="ts">
  // Rezept aus der Liste wählen (für Wochenplan und Tracking).
  import { imageUrl } from './api.ts'
  import Icon from './Icon.svelte'
  import Modal from './Modal.svelte'
  import { store } from './store.svelte.ts'
  import type { Recipe } from './types.ts'

  let {
    title = 'Rezept wählen',
    filter: only,
    onclose,
    onpick,
  }: { title?: string; filter?: (r: Recipe) => boolean; onclose: () => void; onpick: (r: Recipe) => void } = $props()

  let query = $state('')
  const list = $derived.by(() => {
    const q = query.trim().toLowerCase()
    return (store.recipes ?? []).filter((r) => (!only || only(r)) && (!q || r.title.toLowerCase().includes(q)))
  })
</script>

<Modal {title} {onclose}>
  <div class="search">
    <span class="icon-wrap"><Icon name="search" /></span>
    <input type="search" placeholder="Suchen" bind:value={query} />
  </div>
  <ul class="list">
    {#each list as r (r.id)}
      <li>
        <button class="list-item" onclick={() => onpick(r)}>
          <span class="thumb">
            {#if r.imageFile}<img src={imageUrl(r.imageFile)} alt="" loading="lazy" />{:else}<Icon name="cook" size={20} />{/if}
          </span>
          <span class="grow">{r.title}</span>
        </button>
      </li>
    {:else}
      <li class="muted small empty-row">Keine Rezepte gefunden</li>
    {/each}
  </ul>
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
  {/snippet}
</Modal>

<style>
  .search {
    margin-bottom: 8px;
  }
  .thumb {
    width: 44px;
    height: 44px;
    flex-shrink: 0;
    border-radius: 8px;
    overflow: hidden;
    display: flex;
    align-items: center;
    justify-content: center;
    background: var(--surface-variant);
    color: var(--on-surface-variant);
  }
  .thumb img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .empty-row {
    padding: 16px 4px;
  }
</style>
