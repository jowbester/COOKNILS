<script lang="ts">
  import { api, errorText } from '../lib/api.ts'
  import DuplicateDialog from '../lib/DuplicateDialog.svelte'
  import { extractLink } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { openDraft } from '../lib/importing.ts'
  import { router } from '../lib/router.svelte.ts'
  import type { ImportResult } from '../lib/types.ts'

  let url = $state(router.query.get('url') ?? '')
  let busy = $state(false)
  let error = $state('')
  let duplicate = $state<ImportResult | null>(null)

  async function run() {
    const link = extractLink(url)
    if (!link) {
      error = 'Das sieht nicht nach einem Link aus'
      return
    }
    url = link
    busy = true
    error = ''
    try {
      const res = await api.post<ImportResult>('/api/import/url', { url: link })
      if (res.existingId) duplicate = res
      else openDraft(res.draft)
    } catch (e) {
      error = errorText(e)
    } finally {
      busy = false
    }
  }

  async function paste() {
    try {
      const text = await navigator.clipboard.readText()
      if (!text.trim()) {
        error = 'Die Zwischenablage ist leer'
        return
      }
      url = extractLink(text) ?? text.trim()
      error = ''
    } catch {
      error = 'Einfügen nicht erlaubt – bitte lange ins Feld tippen und „Einsetzen“ wählen'
    }
  }

  // Über das Lesezeichen gekommen: sofort loslegen
  // svelte-ignore state_referenced_locally
  if (url) void run()
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>Von Webseite importieren</h1>
</header>

<main class="page stack">
  <form
    class="stack"
    onsubmit={(e) => {
      e.preventDefault()
      void run()
    }}
  >
    <label class="field">
      <span>Link zum Rezept</span>
      <input type="url" bind:value={url} placeholder="https://www.chefkoch.de/rezepte/…" enterkeyhint="go" autocomplete="off" />
    </label>
    <div class="row">
      <button type="button" class="btn outlined grow" onclick={paste}><Icon name="text" size={20} /> Einfügen</button>
      <button type="submit" class="btn filled grow" disabled={busy || !url.trim()}>Importieren</button>
    </div>
  </form>
  {#if busy}
    <div class="progress"></div>
    <p class="muted center">Rezept wird geladen …</p>
  {/if}
  {#if error}<div class="error-card">{error}</div>{/if}
  <p class="muted small">
    Tipp: Mit dem Safari-Lesezeichen „Ins Kochbuch“ importierst du das gerade geöffnete Rezept mit einem Tipp.
    <a href="#/import/collect">Lesezeichen einrichten</a>
  </p>
</main>

{#if duplicate}
  <DuplicateDialog result={duplicate} onclose={() => (duplicate = null)} />
{/if}
