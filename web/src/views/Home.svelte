<script lang="ts" module>
  // Filter bleiben erhalten, wenn man ein Rezept öffnet und zurückkommt
  const FAVORITES = -1
  const filter = $state({ query: '', category: null as number | null, source: null as string | null })
</script>

<script lang="ts">
  import { api, errorText, imageUrl } from '../lib/api.ts'
  import { sourceName } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import Modal from '../lib/Modal.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { Recipe } from '../lib/types.ts'

  let menuOpen = $state(false)
  let sourceOpen = $state(false)

  const sources = $derived.by(() => {
    const counts = new Map<string, number>()
    for (const r of store.recipes ?? []) {
      const s = sourceName(r.sourceUrl)
      counts.set(s, (counts.get(s) ?? 0) + 1)
    }
    return [...counts.entries()].sort((a, b) => (a[0] === '' ? 1 : 0) - (b[0] === '' ? 1 : 0) || b[1] - a[1] || a[0].localeCompare(b[0]))
  })

  const filtered = $derived.by(() => {
    const q = filter.query.trim().toLowerCase()
    return (store.recipes ?? []).filter((r) => {
      const category =
        filter.category === null ? true : filter.category === FAVORITES ? r.favorite : r.categoryIds.includes(filter.category)
      const query = !q || r.title.toLowerCase().includes(q) || r.ingredients.some((i) => i.toLowerCase().includes(q))
      const source = filter.source === null || sourceName(r.sourceUrl) === filter.source
      return category && query && source
    })
  })

  async function togglePlan(r: Recipe, e: MouseEvent) {
    e.stopPropagation()
    e.preventDefault()
    try {
      if (store.plannedIds.has(r.id)) await api.del(`/api/plan/recipe/${r.id}`)
      else await api.post('/api/plan', { recipeId: r.id })
      await store.loadPlan()
    } catch (err) {
      store.show(errorText(err))
    }
  }

  function go(path: string) {
    menuOpen = false
    router.go(path)
  }
</script>

<header class="topbar">
  <h1>Kochbuch</h1>
  <a class="icon-btn" href="#/plan" aria-label="Wochenplan">
    <Icon name="plan" />
    {#if store.plan.length}<span class="badge">{store.plan.length}</span>{/if}
  </a>
  <a class="icon-btn" href="#/settings" aria-label="Einstellungen"><Icon name="settings" /></a>
</header>

<main class="page">
  <div class="search">
    <span class="icon-wrap"><Icon name="search" /></span>
    <input type="search" placeholder="Rezept oder Zutat suchen" bind:value={filter.query} enterkeyhint="search" />
    {#if filter.query}
      <button class="icon-btn clear" aria-label="Leeren" onclick={() => (filter.query = '')}><Icon name="close" size={20} /></button>
    {/if}
  </div>

  <div class="chips">
    <button
      class={['chip', { selected: filter.category === null && filter.source === null }]}

      onclick={() => {
        filter.category = null
        filter.source = null
      }}>Alle</button
    >
    {#if sources.length > 1}
      <button class={['chip', { selected: filter.source !== null }]} onclick={() => (sourceOpen = true)}>
        <Icon name="globe" size={18} />
        {filter.source === null ? 'Quelle' : filter.source === '' ? 'Ohne Quelle' : filter.source}
        <Icon name="dropDown" size={18} />
      </button>
    {/if}
    <button
      class={['chip', { selected: filter.category === FAVORITES }]}

      onclick={() => (filter.category = filter.category === FAVORITES ? null : FAVORITES)}
    >
      <Icon name="star" size={18} /> Favoriten
    </button>
    {#each store.categories as c (c.id)}
      <button class={['chip', { selected: filter.category === c.id }]} onclick={() => (filter.category = filter.category === c.id ? null : c.id)}>
        {c.name}
      </button>
    {/each}
  </div>

  {#if store.recipes === null}
    <div class="spinner"></div>
  {:else if store.recipes.length === 0}
    <div class="empty">
      <h3>Noch keine Rezepte</h3>
      <p>Tippe unten rechts auf „Rezept“, um ein Foto zu scannen, einen Link zu importieren oder ein Rezept einzutippen.</p>
    </div>
  {:else if filtered.length === 0}
    <div class="empty">
      <h3>Nichts gefunden</h3>
      <p>Andere Kategorie oder Suchbegriff probieren.</p>
    </div>
  {:else}
    <div class="grid">
      {#each filtered as r (r.id)}
        {const planned = $derived(store.plannedIds.has(r.id))}
        <a class="recipe" href="#/recipe/{r.id}">
          <div class="thumb">
            {#if r.imageFile}
              <img src={imageUrl(r.imageFile)} alt="" loading="lazy" />
            {:else}
              <Icon name="cook" size={40} />
            {/if}
            {#if r.favorite}<span class="fav"><Icon name="star" size={18} label="Favorit" /></span>{/if}
            <button
              class={['plan', { planned }]}

              aria-label={planned ? 'Vom Wochenplan entfernen' : 'Zum Wochenplan'}
              onclick={(e) => togglePlan(r, e)}
            >
              <Icon name={planned ? 'playlistCheck' : 'playlistAdd'} size={20} />
            </button>
          </div>
          <div class="name">{r.title}</div>
          {#if r.totalTime}<div class="meta"><Icon name="timer" size={14} /> {r.totalTime}</div>{/if}
        </a>
      {/each}
    </div>
  {/if}
</main>

<button class="fab" onclick={() => (menuOpen = true)}><Icon name="add" /> Rezept</button>

{#if menuOpen}
  <Modal title="Neues Rezept" onclose={() => (menuOpen = false)}>
    <ul class="list">
      <li><button class="list-item" onclick={() => go('/import/photo')}><Icon name="camera" /> Foto scannen</button></li>
      <li><button class="list-item" onclick={() => go('/import/url')}><Icon name="link" /> Von Webseite (Link)</button></li>
      <li><button class="list-item" onclick={() => go('/import/photo?pdf=1')}><Icon name="file" /> PDF einlesen</button></li>
      <li><button class="list-item" onclick={() => go('/import/batch')}><Icon name="playlistAdd" /> Mehrere Links / PDFs auf einmal</button></li>
      <li><button class="list-item" onclick={() => go('/import/text')}><Icon name="text" /> Text einfügen</button></li>
      <li><button class="list-item" onclick={() => go('/new')}><Icon name="edit" /> Selbst eintippen</button></li>
    </ul>
  </Modal>
{/if}

{#if sourceOpen}
  <Modal title="Quelle" onclose={() => (sourceOpen = false)}>
    <ul class="list">
      <li>
        <button class="list-item" onclick={() => ((filter.source = null), (sourceOpen = false))}>
          <span class="grow">Alle Quellen</span>
          {#if filter.source === null}<Icon name="check" />{/if}
        </button>
      </li>
      {#each sources as [name, count] (name)}
        <li>
          <button class="list-item" onclick={() => ((filter.source = name), (sourceOpen = false))}>
            <span class="grow">{name || 'Ohne Quelle'} <span class="muted">({count})</span></span>
            {#if filter.source === name}<Icon name="check" />{/if}
          </button>
        </li>
      {/each}
    </ul>
  </Modal>
{/if}

<style>
  .grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
    gap: 12px;
    margin-top: 4px;
  }
  .recipe {
    display: block;
    border-radius: var(--radius);
    background: var(--surface-container);
    overflow: hidden;
    color: inherit;
    text-decoration: none;
  }
  .thumb {
    position: relative;
    aspect-ratio: 4 / 3;
    display: flex;
    align-items: center;
    justify-content: center;
    background: var(--surface-variant);
    color: color-mix(in srgb, var(--on-surface-variant) 50%, transparent);
  }
  .thumb img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .fav {
    position: absolute;
    top: 6px;
    right: 6px;
    padding: 3px;
    border-radius: 8px;
    background: color-mix(in srgb, var(--surface) 85%, transparent);
    color: var(--primary);
  }
  .plan {
    position: absolute;
    right: 4px;
    bottom: 4px;
    width: 38px;
    height: 38px;
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: 10px;
    background: color-mix(in srgb, var(--surface) 85%, transparent);
    color: var(--on-surface);
  }
  .plan.planned {
    background: var(--primary);
    color: var(--on-primary);
  }
  .name {
    padding: 10px 12px 2px;
    font-weight: 500;
    line-height: 1.25;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }
  .meta {
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 0 12px;
    font-size: 0.8rem;
    color: var(--on-surface-variant);
  }
  .recipe > :last-child {
    margin-bottom: 10px;
  }
</style>
