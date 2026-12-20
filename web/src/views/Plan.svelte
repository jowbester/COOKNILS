<script lang="ts">
  // Gemeinsamer Wochenplan.
  import { api, errorText, imageUrl } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import Icon from '../lib/Icon.svelte'
  import RecipePicker from '../lib/RecipePicker.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'

  let note = $state('')
  let picking = $state(false)
  let confirmClear = $state(false)

  void store.loadPlan()

  async function run(action: () => Promise<unknown>) {
    try {
      await action()
    } catch (e) {
      store.show(errorText(e))
    }
    await store.loadPlan()
  }

  function addNote() {
    const text = note.trim()
    if (!text) return
    note = ''
    void run(() => api.post('/api/plan', { note: text }))
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>Wochenplan</h1>
  {#if store.plan.length}
    <button class="icon-btn" aria-label="Alle entfernen" onclick={() => (confirmClear = true)}><Icon name="delete" /></button>
  {/if}
</header>

<main class="page stack">
  <div class="row">
    <button class="btn tonal grow" onclick={() => (picking = true)}><Icon name="add" size={20} /> Rezept</button>
    <a class="btn filled grow" href="#/shopping"><Icon name="cart" size={20} /> Einkaufsliste</a>
  </div>
  <form
    class="row"
    onsubmit={(e) => {
      e.preventDefault()
      addNote()
    }}
  >
    <input type="text" bind:value={note} placeholder="Oder freier Eintrag, z. B. „Reste“" enterkeyhint="done" />
    <button class="icon-btn" type="submit" aria-label="Eintrag hinzufügen" disabled={!note.trim()}><Icon name="add" /></button>
  </form>

  {#if store.plan.length === 0}
    <p class="muted">
      Noch nichts geplant. Füge hier oder im Rezept über das Listen-Symbol die Gerichte hinzu, die du als Nächstes kochen willst.
    </p>
  {/if}

  {#each store.plan as entry, i (entry.id)}
    {const recipe = $derived(store.recipe(entry.recipeId))}
    <div class="card entry">
      <a class="main" href={recipe ? `#/recipe/${recipe.id}` : undefined}>
        <span class="thumb">
          {#if recipe?.imageFile}
            <img src={imageUrl(recipe.imageFile)} alt="" />
          {:else}
            <Icon name={recipe ? 'cook' : 'text'} />
          {/if}
        </span>
        <span class="title">{recipe?.title ?? (entry.note || 'Gelöschtes Rezept')}</span>
      </a>
      <div class="move">
        <button class="icon-btn small" aria-label="Nach oben" disabled={i === 0} onclick={() => run(() => api.put(`/api/plan/${entry.id}/move`, { delta: -1 }))}>
          <Icon name="up" size={20} />
        </button>
        <button
          class="icon-btn small"
          aria-label="Nach unten"
          disabled={i === store.plan.length - 1}
          onclick={() => run(() => api.put(`/api/plan/${entry.id}/move`, { delta: 1 }))}
        >
          <Icon name="down" size={20} />
        </button>
      </div>
      <button class="icon-btn" aria-label="Gekocht – entfernen" onclick={() => run(() => api.del(`/api/plan/${entry.id}`))}>
        <Icon name="check" />
      </button>
    </div>
  {/each}
</main>

{#if picking}
  <RecipePicker
    onclose={() => (picking = false)}
    onpick={(r) => {
      picking = false
      void run(() => api.post('/api/plan', { recipeId: r.id }))
    }}
  />
{/if}

{#if confirmClear}
  <Confirm
    title="Plan leeren?"
    text="Alle Einträge werden aus dem Wochenplan entfernt. Die Rezepte bleiben erhalten."
    confirm="Leeren"
    onclose={() => (confirmClear = false)}
    onconfirm={() => run(() => api.del('/api/plan'))}
  />
{/if}

<style>
  .entry {
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 8px;
  }
  .main {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 12px;
    color: inherit;
    text-decoration: none;
  }
  .thumb {
    width: 56px;
    height: 56px;
    flex-shrink: 0;
    border-radius: 10px;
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
  .title {
    font-weight: 500;
    display: -webkit-box;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
  }
  .move {
    display: flex;
    flex-direction: column;
  }
  .icon-btn.small {
    width: 34px;
    height: 30px;
  }
  .icon-btn:disabled {
    opacity: 0.3;
  }
</style>
