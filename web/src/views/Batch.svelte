<script lang="ts">
  // Mehrere Links und PDFs auf einmal einlesen – läuft auf dem Server im Hintergrund.
  import { api, errorText } from '../lib/api.ts'
  import { extractLinks } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { hasAiKey } from '../lib/importing.ts'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { BatchState } from '../lib/types.ts'

  let linksText = $state(router.query.get('links') ?? '')
  let pdfs = $state<File[]>([])
  let useAi = $state(false)
  let ai = $state(false)
  let batch = $state<BatchState | null>(null)
  let starting = $state(false)
  let error = $state('')
  let pdfInput = $state<HTMLInputElement>()

  const links = $derived(extractLinks(linksText))
  const count = $derived(links.length + pdfs.length)
  const done = $derived(batch?.items.filter((i) => i.status === 'DONE').length ?? 0)
  const failed = $derived(batch?.items.filter((i) => i.status === 'FAILED').length ?? 0)
  const skipped = $derived(batch?.items.filter((i) => i.status === 'SKIPPED').length ?? 0)

  void hasAiKey().then((v) => (ai = v))

  async function load() {
    batch = await api.get<BatchState>('/api/batch').catch(() => batch)
  }

  $effect(() => {
    void load()
    const off = store.subscribe((t) => {
      if (t === 'batch' || t === '*') void load()
    })
    // Falls Live-Meldungen ausfallen: während des Imports regelmäßig nachsehen
    const timer = setInterval(() => batch?.running && load(), 4000)
    return () => {
      off()
      clearInterval(timer)
    }
  })

  async function start() {
    starting = true
    error = ''
    try {
      batch = pdfs.length
        ? await api.upload<BatchState>(
            '/api/batch',
            pdfs.map((f) => ({ name: f.name, blob: f })),
            { links: links.join('\n'), useAi: String(useAi) },
          )
        : await api.post<BatchState>('/api/batch', { links, useAi })
      linksText = ''
      pdfs = []
    } catch (e) {
      error = errorText(e)
    } finally {
      starting = false
    }
  }

  async function cancel() {
    await api.post('/api/batch/cancel').catch((e) => store.show(errorText(e)))
    void load()
  }

  async function clear() {
    await api.del('/api/batch').catch(() => {})
    batch = { running: false, items: [] }
  }

  async function paste() {
    try {
      const text = await navigator.clipboard.readText()
      linksText = linksText ? `${linksText}\n${text}` : text
    } catch {
      error = 'Einfügen nicht erlaubt – bitte lange ins Feld tippen und „Einsetzen“ wählen'
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>Mehrere Rezepte einlesen</h1>
</header>

<main class="page stack">
  {#if batch && batch.items.length}
    <div class="card stack">
      <div class="row">
        <span class="grow">
          {done} von {batch.items.length} eingelesen{skipped ? `, ${skipped} schon vorhanden` : ''}{failed ? `, ${failed} fehlgeschlagen` : ''}
        </span>
        {#if batch.running}
          <button class="btn text" onclick={cancel}>Abbrechen</button>
        {:else}
          <button class="btn text" onclick={clear}>Neu</button>
        {/if}
      </div>
      {#if batch.running}<div class="progress"></div>{/if}
      <ul class="list">
        {#each batch.items as item, i (i)}
          <li class="list-item item">
            <span class="status {item.status.toLowerCase()}">
              {#if item.status === 'RUNNING'}
                <span class="spinner tiny"></span>
              {:else if item.status === 'DONE'}
                <Icon name="check" size={20} label="fertig" />
              {:else if item.status === 'FAILED'}
                <Icon name="close" size={20} label="Fehler" />
              {:else if item.status === 'SKIPPED'}
                <Icon name="undo" size={20} label="übersprungen" />
              {:else}
                <Icon name="timer" size={20} label="wartet" />
              {/if}
            </span>
            <div class="grow">
              {#if item.status === 'DONE' && item.recipeId}
                <a class="title" href="#/recipe/{item.recipeId}">{item.message || item.label}</a>
              {:else}
                <div class="title">{item.status === 'DONE' && item.message ? item.message : item.label}</div>
              {/if}
              {#if item.status === 'DONE'}
                <div class="sub">{item.label}</div>
              {:else if item.status === 'FAILED' || item.status === 'SKIPPED'}
                <div class={['sub', { err: item.status === 'FAILED' }]}>{item.message}</div>
              {/if}
            </div>
          </li>
        {/each}
      </ul>
    </div>
  {/if}

  {#if !batch?.running}
    <p class="muted small">
      Jeder Link und jede PDF wird ein eigenes Rezept und direkt gespeichert. Kategorien werden automatisch vorgeschlagen – prüfen kannst
      du alles danach.
    </p>
    <label class="field">
      <span>Links</span>
      <textarea rows="7" bind:value={linksText} placeholder="Beliebiger Text mit Links – z. B. eine kopierte Liste"></textarea>
      <small>{links.length === 0 ? 'Noch keine Links erkannt' : `${links.length} Links erkannt`}</small>
    </label>
    <div class="row wrap">
      <button class="btn outlined" onclick={paste}><Icon name="text" size={20} /> Einfügen</button>
      <button class="btn outlined" onclick={() => pdfInput?.click()}><Icon name="file" size={20} /> PDFs wählen</button>
      <a class="btn text" href="#/import/collect"><Icon name="globe" size={20} /> Im Browser sammeln</a>
    </div>
    <input
      bind:this={pdfInput}
      class="hidden-input"
      type="file"
      accept="application/pdf,.pdf"
      multiple
      onchange={(e) => {
        pdfs = [...pdfs, ...((e.target as HTMLInputElement).files ?? [])]
        ;(e.target as HTMLInputElement).value = ''
      }}
    />
    {#if pdfs.length}
      <ul class="list">
        {#each pdfs as f, i (f.name + i)}
          <li class="list-item">
            <Icon name="file" />
            <span class="grow">{f.name}</span>
            <button class="icon-btn" aria-label="Entfernen" onclick={() => pdfs.splice(i, 1)}><Icon name="close" /></button>
          </li>
        {/each}
      </ul>
      <div>
        <div class="small">Erkennung für PDFs</div>
        <div class="chips wrap">
          <button class={['chip', { selected: !useAi }]} onclick={() => (useAi = false)}>Auf dem Server (kostenlos)</button>
          <button class={['chip', { selected: useAi }]} disabled={!ai} onclick={() => (useAi = true)}>
            {ai ? 'Mit KI (genauer)' : 'Mit KI – erst API-Schlüssel eintragen'}
          </button>
        </div>
      </div>
    {/if}
    {#if error}<div class="error-card">{error}</div>{/if}
    <button class="btn filled block" disabled={count === 0 || starting} onclick={start}>
      {count === 0 ? 'Einlesen' : `${count} Rezepte einlesen`}
    </button>
  {/if}
</main>

<style>
  .item {
    align-items: flex-start;
  }
  .status {
    padding-top: 2px;
    color: var(--on-surface-variant);
  }
  .status.done {
    color: var(--primary);
  }
  .status.failed {
    color: var(--error);
  }
  .item .title {
    display: block;
    color: inherit;
    overflow-wrap: anywhere;
  }
  .sub {
    overflow-wrap: anywhere;
  }
  .err {
    color: var(--error);
  }
  .tiny {
    display: block;
    width: 18px;
    height: 18px;
    border-width: 2px;
    margin: 0;
  }
  .chip:disabled {
    opacity: 0.5;
  }
</style>
