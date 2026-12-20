<script lang="ts">
  import { api, errorText } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import Icon from '../lib/Icon.svelte'
  import Modal from '../lib/Modal.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { Category } from '../lib/types.ts'

  let name = $state('')
  let renaming = $state<{ c: Category; name: string } | null>(null)
  let deleting = $state<Category | null>(null)

  void store.loadCategories()

  async function run(action: () => Promise<unknown>) {
    try {
      await action()
    } catch (e) {
      store.show(errorText(e))
    }
    await store.loadCategories()
  }

  function add() {
    const n = name.trim()
    if (!n) return
    name = ''
    void run(() => api.post('/api/categories', { name: n }))
  }

  function rename() {
    const r = renaming
    renaming = null
    if (r && r.name.trim()) void run(() => api.put(`/api/categories/${r.c.id}`, { name: r.name.trim() }))
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/settings')}><Icon name="back" /></button>
  <h1>Kategorien</h1>
</header>

<main class="page">
  <form
    class="row add"
    onsubmit={(e) => {
      e.preventDefault()
      add()
    }}
  >
    <input type="text" bind:value={name} placeholder="Neue Kategorie" />
    <button class="icon-btn" type="submit" aria-label="Hinzufügen" disabled={!name.trim()}><Icon name="add" /></button>
  </form>
  <ul class="list">
    {#each store.categories as c, i (c.id)}
      <li class="list-item">
        <span class="grow">{c.name}</span>
        <button class="icon-btn" aria-label="Nach oben" disabled={i === 0} onclick={() => run(() => api.put(`/api/categories/${c.id}/move`, { delta: -1 }))}>
          <Icon name="up" />
        </button>
        <button
          class="icon-btn"
          aria-label="Nach unten"
          disabled={i === store.categories.length - 1}
          onclick={() => run(() => api.put(`/api/categories/${c.id}/move`, { delta: 1 }))}
        >
          <Icon name="down" />
        </button>
        <button class="icon-btn" aria-label="Umbenennen" onclick={() => (renaming = { c, name: c.name })}><Icon name="edit" /></button>
        <button class="icon-btn" aria-label="Löschen" onclick={() => (deleting = c)}><Icon name="delete" /></button>
      </li>
    {/each}
  </ul>
</main>

{#if renaming}
  <Modal title="Kategorie umbenennen" onclose={() => (renaming = null)}>
    <input type="text" bind:value={renaming.name} onkeydown={(e) => e.key === 'Enter' && rename()} />
    {#snippet actions()}
      <button class="btn text" onclick={() => (renaming = null)}>Abbrechen</button>
      <button class="btn text" onclick={rename}>Speichern</button>
    {/snippet}
  </Modal>
{/if}

{#if deleting}
  {const c = $derived(deleting)}
  <Confirm
    title="„{c.name}“ löschen?"
    text="Die Rezepte bleiben erhalten, sie verlieren nur diese Kategorie."
    onclose={() => (deleting = null)}
    onconfirm={() => run(() => api.del(`/api/categories/${c.id}`))}
  />
{/if}

<style>
  .add {
    margin: 8px 0;
  }
  .icon-btn:disabled {
    opacity: 0.3;
  }
</style>
