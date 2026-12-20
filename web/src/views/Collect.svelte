<script lang="ts">
  // Lesezeichen für Safari: Rezept-Links auf fremden Seiten (z. B. dem Chefkoch-Kochbuch) einsammeln.
  import { api, errorText } from '../lib/api.ts'
  import { sourceName } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { copyText } from '../lib/share.ts'
  import { store } from '../lib/store.svelte.ts'

  const KEY = 'kochbuch-collect'

  function read(): string[] {
    try {
      const v = JSON.parse(localStorage.getItem(KEY) ?? '[]')
      return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : []
    } catch {
      return []
    }
  }

  let basket = $state<string[]>(read())
  let starting = $state(false)

  function save() {
    localStorage.setItem(KEY, JSON.stringify(basket))
  }

  // Vom Lesezeichen gekommen: Links übernehmen und die Adresse aufräumen
  function absorb() {
    const added = (router.query.get('add') ?? '').split('\n').map((s) => s.trim()).filter((s) => /^https?:\/\//.test(s))
    if (!added.length) return
    const before = basket.length
    basket = [...new Set([...basket, ...added])]
    save()
    const fresh = basket.length - before
    store.show(fresh ? `${fresh} neue Rezepte gesammelt` : 'Alle Rezepte dieser Seite sind schon gesammelt')
    router.go('/import/collect', true)
  }
  absorb()

  const origin = location.origin + location.pathname.replace(/index\.html$/, '')
  const patterns = String.raw`[/chefkoch\.de\/rezepte\/\d{5,}\/[^\/?\x23]+\.html/i,/familienkost\.de\/rezept_[^\/?\x23]+\.html/i,/\/(rezept|rezepte|recipe|recipes)\/[^\/?\x23]{6,}\/?$/i]`
  const exclude = String.raw`/(kategorie|category|suche|search|\/tag\/|\/autor|\/user|\/profil|\/login|\x23)/i`
  const collectCode =
    `javascript:(function(){var p=${patterns},x=${exclude},s={};` +
    `function t(u){u=u.split('\\x23')[0];if(p.some(function(r){return r.test(u)})&&!x.test(u.split('?')[0]))s[u]=1}` +
    `t(location.href);document.querySelectorAll('a[href]').forEach(function(a){t(a.href)});` +
    `var l=Object.keys(s);if(!l.length){alert('Keine Rezepte auf dieser Seite gefunden');return}` +
    `location.href='${origin}\\x23/import/collect?add='+encodeURIComponent(l.join('\\n'))})()`
  const importCode = `javascript:location.href='${origin}\\x23/import/url?url='+encodeURIComponent(location.href)`

  async function copy(code: string) {
    await copyText(code)
    store.show('Code kopiert')
  }

  async function start() {
    starting = true
    try {
      await api.post('/api/batch', { links: basket, useAi: false })
      basket = []
      save()
      router.go('/import/batch', true)
    } catch (e) {
      store.show(errorText(e))
    } finally {
      starting = false
    }
  }

  function label(url: string): string {
    try {
      const u = new URL(url)
      const last = u.pathname.split('/').filter(Boolean).pop() ?? ''
      return decodeURIComponent(last.replace(/\.html?$/, '')).replace(/[-_]+/g, ' ')
    } catch {
      return url
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back('/import/batch')}><Icon name="back" /></button>
  <h1>Im Browser sammeln</h1>
</header>

<main class="page stack">
  {#if basket.length}
    <div class="card stack">
      <div class="row">
        <strong class="grow">{basket.length} Rezepte gesammelt</strong>
        <button
          class="btn text danger"
          onclick={() => {
            basket = []
            save()
          }}>Leeren</button
        >
      </div>
      <ul class="list">
        {#each basket as url, i (url)}
          <li class="list-item">
            <div class="grow">
              <div class="title">{label(url)}</div>
              <div class="sub">{sourceName(url)}</div>
            </div>
            <button
              class="icon-btn"
              aria-label="Entfernen"
              onclick={() => {
                basket.splice(i, 1)
                save()
              }}><Icon name="close" /></button
            >
          </li>
        {/each}
      </ul>
      <p class="muted small">Bereits vorhandene Rezepte werden übersprungen. Der Import läuft auf dem Server im Hintergrund.</p>
      <button class="btn filled block" disabled={starting} onclick={start}>{basket.length} importieren</button>
    </div>
  {/if}

  <h3 class="section-title">So geht's</h3>
  <ol class="steps">
    <li>Lesezeichen „Rezepte sammeln“ einmalig in Safari anlegen (siehe unten).</li>
    <li>In Safari z. B. bei Chefkoch anmelden und dein Kochbuch oder eine Übersicht öffnen.</li>
    <li>Lesezeichen antippen – alle Rezept-Links der Seite landen hier.</li>
    <li>Für weitere Seiten zurückgehen, weiterblättern und wieder antippen. Zum Schluss hier „importieren“.</li>
  </ol>

  <h3 class="section-title">Lesezeichen anlegen (iPhone)</h3>
  <ol class="steps">
    <li>Unten auf „Code kopieren“ tippen.</li>
    <li>In Safari irgendeine Seite als Lesezeichen sichern (Teilen → „Lesezeichen hinzufügen“), Name z. B. „Rezepte sammeln“.</li>
    <li>Lesezeichen bearbeiten und die Adresse durch den kopierten Code ersetzen.</li>
  </ol>
  <p class="muted small">Am Computer kannst du die Knöpfe einfach in die Lesezeichenleiste ziehen.</p>

  <div class="card stack">
    <div class="row">
      <!-- Linktext = Name des Lesezeichens beim Ziehen in die Leiste -->
      <!-- svelte-ignore a11y_invalid_attribute -->
      <a class="btn outlined grow" href={collectCode} title="In die Lesezeichenleiste ziehen" onclick={(e) => e.preventDefault()}>Rezepte sammeln</a>
      <button class="btn tonal" onclick={() => copy(collectCode)}>Code kopieren</button>
    </div>
    <p class="muted small">Sammelt alle Rezept-Links der geöffneten Seite für den Sammel-Import.</p>
  </div>
  <div class="card stack">
    <div class="row">
      <!-- Linktext = Name des Lesezeichens beim Ziehen in die Leiste -->
      <!-- svelte-ignore a11y_invalid_attribute -->
      <a class="btn outlined grow" href={importCode} title="In die Lesezeichenleiste ziehen" onclick={(e) => e.preventDefault()}>Ins Kochbuch</a>
      <button class="btn tonal" onclick={() => copy(importCode)}>Code kopieren</button>
    </div>
    <p class="muted small">Importiert das gerade geöffnete Rezept direkt und öffnet es zum Prüfen.</p>
  </div>
</main>

<style>
  .steps {
    margin: 0;
    padding-left: 22px;
    line-height: 1.5;
  }
  .steps li + li {
    margin-top: 6px;
  }
  .title {
    overflow-wrap: anywhere;
  }
</style>
