<script lang="ts">
  // Lebensmittel suchen: eigene/gespeicherte und Grundnahrungsmittel (BLS), Open Food Facts, Barcode, eigenes anlegen.
  import type { Snippet } from 'svelte'
  import { ApiError, api, errorText } from './api.ts'
  import BarcodeScanner from './BarcodeScanner.svelte'
  import FoodEditor from './FoodEditor.svelte'
  import { foodName, formatNumber } from './format.ts'
  import Icon from './Icon.svelte'
  import Scores from './Scores.svelte'
  import Modal from './Modal.svelte'
  import { store } from './store.svelte.ts'
  import type { Food } from './types.ts'

  let { onpick, extra }: { onpick: (food: Food) => void; extra?: Snippet } = $props()

  let query = $state('')
  let local = $state<Food[]>([])
  let favorites = $state<Food[]>([])
  let recent = $state<Food[]>([])
  let custom = $state<Food[]>([])
  let online = $state<Food[] | null>(null)
  let onlineQuery = ''
  let onlineBusy = $state(false)
  let onlineError = $state('')
  let busy = $state('')
  let scanning = $state(false)
  let notFound = $state<string | null>(null)
  let editor = $state<{ name: string; barcode: string } | null>(null)

  async function loadLists() {
    const [f, r, c] = await Promise.all([
      api.get<Food[]>('/api/foods?list=favorites'),
      api.get<Food[]>('/api/foods?list=recent'),
      api.get<Food[]>('/api/foods?list=custom'),
    ]).catch(() => [favorites, recent, custom])
    favorites = f
    recent = r.filter((x) => !f.some((y) => y.id === x.id))
    custom = c.filter((x) => !f.some((y) => y.id === x.id) && !r.some((y) => y.id === x.id))
  }

  async function searchLocal(q: string) {
    try {
      const res = await api.get<Food[]>(`/api/foods?q=${encodeURIComponent(q)}`)
      if (q === query.trim()) local = res
    } catch {
      // Liste bleibt
    }
  }

  async function searchOnline() {
    const q = query.trim()
    if (q.length < 2) return
    onlineQuery = q
    onlineBusy = true
    onlineError = ''
    try {
      const res = await api.get<Food[]>(`/api/off/search?q=${encodeURIComponent(q)}`)
      if (onlineQuery === q) online = res
    } catch (e) {
      onlineError = errorText(e) || 'Keine Verbindung zu Open Food Facts'
    } finally {
      onlineBusy = false
    }
  }

  $effect(() => {
    void loadLists()
    return store.subscribe((t) => {
      if (t === 'foods' || t === '*') {
        void loadLists()
        if (query.trim()) void searchLocal(query.trim())
      }
    })
  })

  $effect(() => {
    const q = query.trim()
    online = null
    onlineError = ''
    if (!q) {
      local = []
      return
    }
    const timer = setTimeout(() => searchLocal(q), 200)
    return () => clearTimeout(timer)
  })

  function replace(list: Food[], food: Food, old: Food): Food[] {
    return list.map((f) => (f === old || (f.id !== 0 && f.id === food.id) ? food : f))
  }

  async function toggleFavorite(food: Food, e: Event) {
    e.stopPropagation()
    try {
      const saved = await api.put<Food>('/api/foods/favorite', { food, favorite: !food.favorite })
      local = replace(local, saved, food)
      if (online) online = replace(online, saved, food)
      store.show(saved.favorite ? 'Als Favorit gespeichert' : 'Aus Favoriten entfernt')
      void loadLists()
    } catch (err) {
      store.show(errorText(err))
    }
  }

  function sourceLabel(food: Food): string {
    if (food.source === 'off') return ' · OFF'
    if (food.source === 'bls') return ' · BLS'
    return ''
  }

  async function lookup(code: string) {
    scanning = false
    busy = 'Barcode wird gesucht …'
    try {
      onpick(await api.get<Food>(`/api/foods/barcode/${code}`))
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) notFound = code
      else store.show('Suche fehlgeschlagen: ' + errorText(e))
    } finally {
      busy = ''
    }
  }
</script>

{#snippet row(food: Food)}
  <li>
    <div class="list-item food">
      <button class="grow pick" onclick={() => onpick(food)}>
        <div class="title">{foodName(food)} <Scores nutriScore={food.nutriScore} nova={food.nova} /></div>
        <div class="sub">
          {formatNumber(food.kcal100)} kcal / 100 g{food.servingGrams ? ` · Portion ${formatNumber(food.servingGrams)} g` : ''}{sourceLabel(food)}
        </div>
      </button>
      <button
        class={['icon-btn', { active: food.favorite }]}

        aria-label={food.favorite ? 'Aus Favoriten entfernen' : 'Als Favorit merken'}
        onclick={(e) => toggleFavorite(food, e)}
      >
        <Icon name={food.favorite ? 'star' : 'starOutline'} size={22} />
      </button>
    </div>
  </li>
{/snippet}

<form
  class="search"
  onsubmit={(e) => {
    e.preventDefault()
    void searchOnline()
    ;(document.activeElement as HTMLElement | null)?.blur()
  }}
>
  <span class="icon-wrap"><Icon name="search" /></span>
  <input type="search" placeholder="Lebensmittel suchen" bind:value={query} enterkeyhint="search" />
  {#if query}
    <button type="button" class="icon-btn clear" aria-label="Leeren" onclick={() => (query = '')}><Icon name="close" size={20} /></button>
  {/if}
</form>

<div class="chips">
  <button class="chip" onclick={() => (scanning = true)}><Icon name="barcode" size={18} /> Barcode scannen</button>
  <button class="chip" onclick={() => (editor = { name: query.trim(), barcode: '' })}><Icon name="add" size={18} /> Eigenes anlegen</button>
  {@render extra?.()}
</div>

{#if busy}
  <div class="row muted small"><div class="spinner tiny"></div> {busy}</div>
{/if}

{#if !query.trim()}
  {#if favorites.length}
    <h3 class="section-title">Favoriten</h3>
    <ul class="list">{#each favorites as f (f.id)}{@render row(f)}{/each}</ul>
  {/if}
  {#if recent.length}
    <h3 class="section-title">Zuletzt verwendet</h3>
    <ul class="list">{#each recent as f (f.id)}{@render row(f)}{/each}</ul>
  {/if}
  {#if custom.length}
    <h3 class="section-title">Eigene Lebensmittel</h3>
    <ul class="list">{#each custom as f (f.id)}{@render row(f)}{/each}</ul>
  {/if}
  {#if !favorites.length && !recent.length && !custom.length}
    <p class="muted hint">
      Suche ein Lebensmittel (z. B. „Haferflocken“) – gesucht wird in den gespeicherten Lebensmitteln, in rund 7 000 Grundnahrungsmitteln
      (BLS) und in der freien Datenbank Open Food Facts. Oder scanne den Barcode einer Packung. Mit dem Stern merkst du dir ein Lebensmittel als Favorit – es steht dann hier
      oben.
    </p>
  {/if}
{:else}
  {#if local.length}
    <h3 class="section-title">Gespeichert & Grundnahrungsmittel</h3>
    <ul class="list">{#each local as f (f.id || `bls-${f.code}`)}{@render row(f)}{/each}</ul>
    {#if local.some((f) => f.source === 'bls')}
      <p class="muted small attribution">BLS = Bundeslebensmittelschlüssel 4.0, Max Rubner-Institut (CC BY 4.0)</p>
    {/if}
  {/if}
  <div class="row off-head">
    <h3 class="section-title grow">Open Food Facts</h3>
    {#if online === null && !onlineBusy}
      <button class="btn text" onclick={searchOnline} disabled={query.trim().length < 2}>Suchen</button>
    {/if}
  </div>
  {#if onlineBusy}
    <div class="progress"></div>
  {:else if onlineError}
    <div class="error-card">{onlineError}</div>
    <button class="btn text" onclick={searchOnline}>Nochmal versuchen</button>
  {:else if online === null}
    <p class="muted small">Enter drücken oder „Suchen“ tippen, um in Open Food Facts zu suchen.</p>
  {:else if online.length === 0}
    <p class="muted small">Nichts gefunden. Du kannst das Lebensmittel selbst anlegen.</p>
  {:else}
    <ul class="list">{#each online as f, i (f.barcode ?? `${f.name}-${i}`)}{@render row(f)}{/each}</ul>
  {/if}
{/if}

{#if scanning}
  <BarcodeScanner onclose={() => (scanning = false)} oncode={lookup} />
{/if}

{#if notFound}
  <Modal title="Produkt nicht gefunden" onclose={() => (notFound = null)}>
    <p>Barcode {notFound} ist weder gespeichert noch bei Open Food Facts bekannt. Selbst anlegen – von Hand oder mit KI aus Fotos der Verpackung?</p>
    {#snippet actions()}
      <button class="btn text" onclick={() => (notFound = null)}>Abbrechen</button>
      <button
        class="btn text"
        onclick={() => {
          editor = { name: '', barcode: notFound ?? '' }
          notFound = null
        }}>Anlegen</button
      >
    {/snippet}
  </Modal>
{/if}

{#if editor}
  <FoodEditor
    initialName={editor.name}
    initialBarcode={editor.barcode}
    onclose={() => (editor = null)}
    onsaved={(food) => {
      editor = null
      void loadLists()
      onpick(food)
    }}
  />
{/if}

<style>
  .food {
    padding: 0;
    gap: 4px;
  }
  .pick {
    text-align: left;
    padding: 8px 4px;
    min-height: 56px;
  }
  .hint {
    margin-top: 24px;
  }
  .attribution {
    margin: 4px 0 12px;
  }
  .off-head .section-title {
    margin-bottom: 8px;
  }
  .off-head {
    margin-top: 0;
  }
  .tiny {
    width: 18px;
    height: 18px;
    border-width: 2px;
    margin: 0;
  }
</style>
