<script lang="ts">
  // Eigene Lebensmittel und Favoriten verwalten.
  import { api, errorText } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import FoodEditor from '../lib/FoodEditor.svelte'
  import { foodName, formatNumber } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import Scores from '../lib/Scores.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { Food } from '../lib/types.ts'

  let foods = $state<Food[] | null>(null)
  let editing = $state<Food | null | undefined>(undefined)
  let deleting = $state<Food | null>(null)

  async function load() {
    foods = await api.get<Food[]>('/api/foods?list=own').catch((e) => {
      store.show(errorText(e))
      return foods
    })
  }

  $effect(() => {
    void load()
    return store.subscribe((t) => {
      if (t === 'foods' || t === '*') void load()
    })
  })

  async function toggleFavorite(f: Food) {
    try {
      await api.put('/api/foods/favorite', { food: f, favorite: !f.favorite })
      await load()
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function remove(f: Food) {
    try {
      await api.del(`/api/foods/${f.id}`)
      await load()
    } catch (e) {
      store.show(errorText(e))
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/tracking')}><Icon name="back" /></button>
  <h1>Meine Lebensmittel</h1>
</header>

<main class="page">
  {#if foods === null}
    <div class="spinner"></div>
  {:else if foods.length === 0}
    <div class="empty">
      <h3>Noch keine eigenen Lebensmittel</h3>
      <p>
        Lege Lebensmittel mit eigenen Nährwerten an, z. B. von einer Verpackung oder aus einem Kochbuch. Gesuchte oder gescannte Lebensmittel
        kannst du mit dem Stern als Favorit merken – sie erscheinen dann hier.
      </p>
    </div>
  {:else}
    <ul class="list">
      {#each foods as f (f.id)}
        <li class="list-item">
          <button class="grow pick" onclick={() => (editing = f)}>
            <div class="title">{foodName(f)} <Scores nutriScore={f.nutriScore} nova={f.nova} /></div>
            <div class="sub">
              {formatNumber(f.kcal100)} kcal / 100 g{f.servingGrams ? ` · Portion ${formatNumber(f.servingGrams)} g` : ''}{f.source === 'off'
                ? ' · Open Food Facts'
                : f.source === 'bls'
                  ? ' · BLS'
                  : ''}
            </div>
          </button>
          <button class={['icon-btn', { active: f.favorite }]} aria-label={f.favorite ? 'Aus Favoriten entfernen' : 'Als Favorit merken'} onclick={() => toggleFavorite(f)}>
            <Icon name={f.favorite ? 'star' : 'starOutline'} />
          </button>
          <button class="icon-btn" aria-label="Löschen" onclick={() => (deleting = f)}><Icon name="delete" /></button>
        </li>
      {/each}
    </ul>
  {/if}
</main>

<button class="fab" onclick={() => (editing = null)}><Icon name="add" /> Neu</button>

{#if editing !== undefined}
  <FoodEditor
    initial={editing}
    onclose={() => (editing = undefined)}
    onsaved={() => {
      editing = undefined
      void load()
    }}
  />
{/if}

{#if deleting}
  {const f = $derived(deleting)}
  <Confirm
    title="Löschen?"
    text="„{f.name}“ wird gelöscht. Einträge im Tagebuch bleiben erhalten, Zuordnungen zu Rezeptzutaten werden entfernt."
    onclose={() => (deleting = null)}
    onconfirm={() => remove(f)}
  />
{/if}

<style>
  .list-item {
    gap: 0;
    padding: 0;
  }
  .pick {
    text-align: left;
    padding: 8px 4px;
    min-height: 56px;
  }
  .fab {
    bottom: calc(24px + var(--bottom));
  }
</style>
