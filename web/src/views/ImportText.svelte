<script lang="ts">
  import { api, errorText } from '../lib/api.ts'
  import DuplicateDialog from '../lib/DuplicateDialog.svelte'
  import Icon from '../lib/Icon.svelte'
  import { hasAiKey, openDraft } from '../lib/importing.ts'
  import { router } from '../lib/router.svelte.ts'
  import type { ImportResult } from '../lib/types.ts'

  let text = $state('')
  let busy = $state('')
  let error = $state('')
  let ai = $state(false)
  let duplicate = $state<ImportResult | null>(null)

  void hasAiKey().then((v) => (ai = v))

  async function run(useAi: boolean) {
    if (!text.trim()) return
    busy = useAi ? 'KI liest das Rezept …' : 'Text wird ausgewertet …'
    error = ''
    try {
      const res = await api.post<ImportResult>('/api/import/text', { text, useAi })
      if (res.existingId) duplicate = res
      else openDraft(res.draft)
    } catch (e) {
      error = errorText(e)
    } finally {
      busy = ''
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>Text einfügen</h1>
</header>

<main class="page stack">
  <p class="muted small">
    Füge ein Rezept als Text ein – z. B. aus einer Nachricht oder E-Mail. Titel, Zutaten und Schritte werden erkannt und können danach
    noch angepasst werden.
  </p>
  <textarea rows="14" bind:value={text} placeholder="Rezept hier einfügen"></textarea>
  {#if busy}
    <div class="progress"></div>
    <p class="muted center">{busy}</p>
  {:else}
    <button class="btn tonal block" disabled={!text.trim()} onclick={() => run(false)}>Erkennen (kostenlos)</button>
    {#if ai}
      <button class="btn filled block" disabled={!text.trim()} onclick={() => run(true)}><Icon name="ai" size={20} /> Mit KI erkennen (genauer)</button>
    {:else}
      <a class="btn text block" href="#/settings">KI-Erkennung einrichten (API-Schlüssel) …</a>
    {/if}
  {/if}
  {#if error}<div class="error-card">{error}</div>{/if}
</main>

{#if duplicate}
  <DuplicateDialog result={duplicate} onclose={() => (duplicate = null)} />
{/if}
