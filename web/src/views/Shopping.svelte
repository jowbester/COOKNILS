<script lang="ts">
  // Gemeinsame Einkaufsliste aus dem Wochenplan; Haken und Portionen sehen beide.
  import { api, errorText } from '../lib/api.ts'
  import Icon from '../lib/Icon.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { shareText } from '../lib/share.ts'
  import Stepper from '../lib/Stepper.svelte'
  import { store } from '../lib/store.svelte.ts'
  import type { ShoppingState } from '../lib/types.ts'

  let list = $state<ShoppingState | null>(null)
  let showServings = $state(false)

  async function load() {
    try {
      list = await api.get<ShoppingState>('/api/shopping')
    } catch (e) {
      store.show(errorText(e))
    }
  }

  $effect(() => {
    void load()
    return store.subscribe((t) => {
      if (t === 'shopping' || t === 'plan' || t === 'recipes' || t === '*') void load()
    })
  })

  const toBuy = $derived(list?.items.filter((i) => !i.checked) ?? [])

  async function update(action: () => Promise<ShoppingState>) {
    try {
      list = await action()
    } catch (e) {
      store.show(errorText(e))
      void load()
    }
  }

  function toggle(key: string, checked: boolean) {
    // sofort anzeigen, Server bestätigt
    if (list) list.items = list.items.map((i) => (i.key === key ? { ...i, checked } : i))
    void update(() => api.put<ShoppingState>('/api/shopping/checked', { key, checked }))
  }

  async function share() {
    if (!list) return
    const title = 'Einkauf: ' + list.recipes.map((r) => r.title).join(', ')
    const res = await shareText(title, `${title}\n${toBuy.map((i) => `• ${i.text}`).join('\n')}`)
    if (res === 'copied') store.show('Liste in die Zwischenablage kopiert')
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/plan')}><Icon name="back" /></button>
  <h1>Einkaufsliste</h1>
</header>

<main class="page">
  {#if list === null}
    <div class="spinner"></div>
  {:else if list.recipes.length === 0}
    <div class="empty">
      <h3>Keine Rezepte im Plan</h3>
      <p>Füge im Wochenplan Rezepte hinzu – dann entsteht hier die Einkaufsliste.</p>
    </div>
  {:else}
    <button class="row toggle" onclick={() => (showServings = !showServings)}>
      <span class="grow">{list.recipes.length} {list.recipes.length === 1 ? 'Gericht' : 'Gerichte'} – Portionen anpassen</span>
      <Icon name={showServings ? 'up' : 'down'} />
    </button>
    {#if showServings}
      <ul class="list">
        {#each list.recipes as r (r.id)}
          <li class="list-item">
            <span class="grow">{r.title}</span>
            <Stepper
              value={r.servings}
              label={r.servingsLabel}
              onchange={(v) => update(() => api.put<ShoppingState>(`/api/shopping/servings/${r.id}`, { servings: v }))}
            />
          </li>
        {/each}
      </ul>
    {/if}
    <div class="row head">
      <span class="grow muted small">Abhaken, was du schon hast</span>
      {#if list.items.some((i) => i.checked)}
        <button class="btn text" onclick={() => update(() => api.del<ShoppingState>('/api/shopping/checked'))}>Zurücksetzen</button>
      {/if}
    </div>
    <ul class="list">
      {#each list.items as item (item.key)}
        <li>
          <label class={['list-item item', { checked: item.checked }]}>
            <input type="checkbox" checked={item.checked} onchange={(e) => toggle(item.key, (e.target as HTMLInputElement).checked)} />
            <span class="grow">
              <span class="title">{item.text}</span>
              {#if list.recipes.length > 1}<span class="sub">{item.recipes.join(', ')}</span>{/if}
            </span>
          </label>
        </li>
      {/each}
    </ul>
  {/if}
</main>

{#if list && list.items.length}
  <div class="bottom">
    <button class="btn filled block" disabled={toBuy.length === 0} onclick={share}>
      <Icon name="share" size={20} />
      {toBuy.length} Zutaten an Bring / teilen
    </button>
  </div>
{/if}

<style>
  .toggle {
    width: 100%;
    padding: 12px 4px;
    text-align: left;
    font-weight: 500;
  }
  .head {
    margin-top: 8px;
    border-top: 1px solid color-mix(in srgb, var(--outline) 35%, transparent);
    padding-top: 8px;
  }
  .item {
    cursor: pointer;
  }
  .item .title,
  .item .sub {
    display: block;
  }
  .item.checked .title {
    text-decoration: line-through;
    color: var(--on-surface-variant);
  }
  .bottom {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    padding: 12px 16px calc(12px + var(--bottom));
    background: var(--surface-container);
  }
  .bottom .btn {
    max-width: 868px;
    margin: 0 auto;
  }
</style>
