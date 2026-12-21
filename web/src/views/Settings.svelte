<script lang="ts">
  import { api, errorText } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import Icon from '../lib/Icon.svelte'
  import Modal from '../lib/Modal.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { AiProviderInfo, AiSettings, BackupImportResult, MqttSendResult, MqttSettings, SetupState, User } from '../lib/types.ts'

  let { onlogout }: { onlogout: () => void } = $props()

  let providers = $state<AiProviderInfo[]>([])
  let ai = $state<AiSettings | null>(null)
  let apiKey = $state('')
  let savingAi = $state(false)
  let users = $state<User[]>([])
  let version = $state('')
  let backupBusy = $state('')
  let passwordOpen = $state(false)
  let oldPassword = $state('')
  let newPassword = $state('')
  let newUser = $state<{ name: string; password: string; admin: boolean } | null>(null)
  let resetFor = $state<{ user: User; password: string } | null>(null)
  let deleting = $state<User | null>(null)
  let zipInput = $state<HTMLInputElement>()
  let mqtt = $state<MqttSettings | null>(null)
  let mqttPassword = $state('')
  let mqttBusy = $state(false)

  const provider = $derived(providers.find((p) => p.id === ai?.provider) ?? providers[0])

  async function load() {
    try {
      const [p, a, u, s] = await Promise.all([
        api.get<AiProviderInfo[]>('/api/settings/ai/providers'),
        api.get<AiSettings>('/api/settings/ai'),
        api.get<User[]>('/api/users'),
        api.get<SetupState>('/api/setup'),
      ])
      providers = p
      ai = a
      apiKey = a.apiKey
      users = u
      version = s.version
    } catch (e) {
      store.show(errorText(e))
    }
  }
  void load()

  async function loadMqtt() {
    try {
      mqtt = await api.get<MqttSettings>('/api/settings/mqtt')
    } catch (e) {
      store.show(errorText(e))
    }
  }
  if (store.user?.admin) void loadMqtt()

  async function saveMqtt(removePassword = false, quiet = false) {
    if (!mqtt) return
    mqtt = await api.put<MqttSettings>('/api/settings/mqtt', { ...mqtt, password: removePassword ? '-' : mqttPassword })
    mqttPassword = ''
    if (!quiet) store.show(removePassword ? 'Passwort gelöscht' : 'Gespeichert')
  }

  async function runMqtt(action: () => Promise<void>) {
    mqttBusy = true
    try {
      await action()
    } catch (e) {
      store.show(errorText(e))
    } finally {
      mqttBusy = false
    }
  }

  /** Erst speichern, damit die eingegebene Adresse gilt, dann senden. */
  const sendMqtt = () =>
    runMqtt(async () => {
      await saveMqtt(false, true)
      const r = await api.post<MqttSendResult>('/api/settings/mqtt/send')
      mqtt = await api.get<MqttSettings>('/api/settings/mqtt')
      store.show(r.message)
    })

  function sentText(m: MqttSettings): string {
    const when = new Date(m.lastSent).toLocaleString('de-DE', { dateStyle: 'short', timeStyle: 'short' })
    return `${m.lastOk ? 'Zuletzt gesendet' : 'Fehler'} am ${when}: ${m.lastMessage}`
  }

  function chooseProvider(id: string) {
    if (!ai || ai.provider === id) return
    const old = provider
    const next = providers.find((p) => p.id === id)
    if (!ai.model.trim() || ai.model === old?.defaultModel) ai.model = next?.defaultModel ?? ''
    ai.provider = id
  }

  async function saveAi(remove = false) {
    if (!ai) return
    savingAi = true
    try {
      ai = await api.put<AiSettings>('/api/settings/ai', { ...ai, apiKey: remove ? '-' : apiKey })
      apiKey = ai.apiKey
      store.show(remove ? 'Schlüssel gelöscht' : 'Gespeichert')
    } catch (e) {
      store.show(errorText(e))
    } finally {
      savingAi = false
    }
  }

  async function changePassword() {
    try {
      await api.put('/api/me/password', { oldPassword, newPassword })
      passwordOpen = false
      oldPassword = newPassword = ''
      store.show('Passwort geändert')
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function addUser() {
    if (!newUser) return
    try {
      await api.post('/api/users', newUser)
      newUser = null
      users = await api.get<User[]>('/api/users')
      store.show('Benutzer angelegt')
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function resetPassword() {
    if (!resetFor) return
    try {
      await api.put(`/api/users/${resetFor.user.id}/password`, { newPassword: resetFor.password })
      store.show(`Passwort für ${resetFor.user.name} gesetzt`)
      resetFor = null
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function removeUser(u: User) {
    try {
      await api.del(`/api/users/${u.id}`)
      users = await api.get<User[]>('/api/users')
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function importZip(e: Event) {
    const file = (e.target as HTMLInputElement).files?.[0]
    ;(e.target as HTMLInputElement).value = ''
    if (!file) return
    backupBusy = 'Sicherung wird eingelesen …'
    try {
      const r = await api.upload<BackupImportResult>('/api/backup', [{ name: file.name, blob: file }])
      await store.loadAll()
      store.show(
        `${r.added} neu, ${r.updated} aktualisiert, ${r.skipped} übersprungen` + (r.logEntries ? `, ${r.logEntries} Tagebuch-Einträge` : ''),
      )
    } catch (err) {
      store.show('Import fehlgeschlagen: ' + errorText(err))
    } finally {
      backupBusy = ''
    }
  }

  async function logout() {
    await api.post('/api/logout').catch(() => {})
    onlogout()
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>Einstellungen</h1>
</header>

<main class="page stack">
  <div class="card row">
    <Icon name="person" />
    <div class="grow">
      <div class="title">{store.user?.name}</div>
      <div class="muted small">{store.user?.admin ? 'Verwaltung' : 'Benutzer'}</div>
    </div>
    <button class="btn text" onclick={() => (passwordOpen = true)}>Passwort ändern</button>
  </div>

  <a class="btn tonal" href="#/settings/categories"><Icon name="label" size={20} /> Kategorien verwalten</a>

  <h3 class="section-title">Sicherung</h3>
  <p class="muted small">
    Exportiert alle Rezepte mit Fotos als ZIP-Datei (Rezepte im schema.org-Format) – dasselbe Format wie die Android-App. Beim Einlesen
    kommen Tagebuch und eigene Lebensmittel zu dir.
  </p>
  <div class="row">
    <a class="btn outlined grow" href="/api/backup" download><Icon name="upload" size={20} /> Exportieren</a>
    <button class="btn outlined grow" disabled={!!backupBusy} onclick={() => zipInput?.click()}><Icon name="download" size={20} /> ZIP einlesen</button>
  </div>
  <input bind:this={zipInput} class="hidden-input" type="file" accept=".zip,application/zip" onchange={importZip} />
  {#if backupBusy}<div class="progress"></div><p class="muted small center">{backupBusy}</p>{/if}

  <h3 class="section-title">Import</h3>
  <p class="muted small">Viele Rezepte auf einmal übernehmen. Schon vorhandene Rezepte werden übersprungen.</p>
  <a class="btn outlined" href="#/import/batch"><Icon name="playlistAdd" size={20} /> Mehrere Links / PDFs einlesen</a>
  <a class="btn outlined" href="#/import/collect"><Icon name="globe" size={20} /> Safari-Lesezeichen & Sammeln</a>

  <h3 class="section-title">KI-Erkennung (optional)</h3>
  <p class="muted small">
    Mit einem eigenen API-Schlüssel werden fotografierte Rezepte deutlich genauer ausgelesen, auch Handschrift. Kostet je nach Modell etwa
    0,1–3 Cent pro Scan. Das Modell muss Bilder verstehen können. Der Schlüssel gilt nur für dich und liegt auf dem Heimserver.
  </p>
  {#if ai && provider}
    <div role="radiogroup" aria-label="Anbieter">
      {#each providers as p (p.id)}
        <label class="row radio">
          <input type="radio" name="provider" checked={ai.provider === p.id} onchange={() => chooseProvider(p.id)} />
          {p.label}
        </label>
      {/each}
    </div>
    {#if ai.provider === 'openai'}
      <label class="field">
        <span>API-Adresse (Base-URL)</span>
        <input type="url" bind:value={ai.baseUrl} placeholder={provider.defaultBaseUrl} />
        <small>Endet meist auf /v1, leer = {provider.defaultBaseUrl}</small>
      </label>
    {/if}
    <label class="field">
      <span>API-Schlüssel</span>
      <input type="password" bind:value={apiKey} autocomplete="off" onfocus={() => apiKey.startsWith('…') && (apiKey = '')} />
      <small>Erhältlich bei {provider.keyHint}{ai.hasKey ? ' · Ein Schlüssel ist gespeichert' : ''}</small>
    </label>
    <label class="field">
      <span>Modell</span>
      <input type="text" bind:value={ai.model} placeholder={provider.defaultModel} />
      <small>
        {ai.provider === 'openrouter'
          ? `Modell-ID von openrouter.ai/models, z. B. ${provider.defaultModel}`
          : ai.provider === 'openai'
            ? 'Modellname des Anbieters, z. B. gpt-5-mini'
            : `Standard: ${provider.defaultModel}`}
      </small>
    </label>
    <div class="row">
      {#if ai.hasKey}<button class="btn text danger" onclick={() => saveAi(true)}>Schlüssel löschen</button>{/if}
      <span class="grow"></span>
      <button class="btn filled" disabled={savingAi} onclick={() => saveAi()}>Speichern</button>
    </div>
  {/if}

  {#if store.user?.admin && mqtt}
    <h3 class="section-title">Home Assistant (MQTT)</h3>
    <p class="muted small">
      Schickt jeden Abend um 23:30 Uhr kcal, Eiweiß, Kohlenhydrate und Fett des Tages für jede Person an deinen MQTT-Broker (z. B. das
      Mosquitto-Add-on von Home Assistant). Die Sensoren erscheinen in Home Assistant automatisch als Gerät „Kochbuch &lt;Name&gt;“.
    </p>
    <label class="row"><input type="checkbox" bind:checked={mqtt.enabled} /> Täglich um 23:30 Uhr senden</label>
    <label class="field">
      <span>Broker-Adresse</span>
      <input type="text" bind:value={mqtt.server} placeholder="192.168.178.20:1883" autocomplete="off" autocapitalize="off" spellcheck="false" />
      <small>IP oder Name von Home Assistant, Port 1883 wenn nichts angegeben. Für TLS: mqtts://…</small>
    </label>
    <label class="field">
      <span>Benutzername (optional)</span>
      <input type="text" bind:value={mqtt.username} autocomplete="off" autocapitalize="off" spellcheck="false" />
    </label>
    <label class="field">
      <span>Passwort (optional)</span>
      <input type="password" bind:value={mqttPassword} autocomplete="new-password" placeholder={mqtt.hasPassword ? 'Gespeichert – leer lassen zum Behalten' : ''} />
      <small>In Home Assistant: Einstellungen → Personen → Benutzer anlegen, oder ein Login im Mosquitto-Add-on</small>
    </label>
    {#if mqtt.lastSent}
      <p class={['small', mqtt.lastOk ? 'muted' : 'danger-text']}>{sentText(mqtt)}</p>
    {/if}
    <div class="row">
      {#if mqtt.hasPassword}<button class="btn text danger" disabled={mqttBusy} onclick={() => runMqtt(() => saveMqtt(true))}>Passwort löschen</button>{/if}
      <span class="grow"></span>
      <button class="btn outlined" disabled={mqttBusy || !mqtt.server.trim()} onclick={sendMqtt}><Icon name="upload" size={20} /> Jetzt senden</button>
      <button class="btn filled" disabled={mqttBusy} onclick={() => runMqtt(() => saveMqtt())}>Speichern</button>
    </div>
  {/if}

  {#if store.user?.admin}
    <h3 class="section-title">Benutzer</h3>
    <ul class="list">
      {#each users as u (u.id)}
        <li class="list-item">
          <Icon name="person" />
          <div class="grow">
            <div class="title">{u.name}</div>
            {#if u.admin}<div class="sub">Verwaltung</div>{/if}
          </div>
          {#if u.id !== store.user.id}
            <button class="btn text" onclick={() => (resetFor = { user: u, password: '' })}>Passwort</button>
            <button class="icon-btn" aria-label="{u.name} löschen" onclick={() => (deleting = u)}><Icon name="delete" /></button>
          {/if}
        </li>
      {/each}
    </ul>
    <button class="btn outlined" onclick={() => (newUser = { name: '', password: '', admin: false })}><Icon name="add" size={20} /> Benutzer anlegen</button>
  {/if}

  <button class="btn text danger" onclick={logout}><Icon name="logout" size={20} /> Abmelden</button>
  <p class="muted small center">Kochbuch {version}</p>
</main>

{#if passwordOpen}
  <Modal title="Passwort ändern" onclose={() => (passwordOpen = false)}>
    <div class="stack">
      <label class="field"><span>Bisheriges Passwort</span><input type="password" bind:value={oldPassword} autocomplete="current-password" /></label>
      <label class="field">
        <span>Neues Passwort</span>
        <input type="password" bind:value={newPassword} autocomplete="new-password" />
        <small>Mindestens 8 Zeichen</small>
      </label>
    </div>
    {#snippet actions()}
      <button class="btn text" onclick={() => (passwordOpen = false)}>Abbrechen</button>
      <button class="btn text" disabled={newPassword.length < 8} onclick={changePassword}>Ändern</button>
    {/snippet}
  </Modal>
{/if}

{#if newUser}
  <Modal title="Benutzer anlegen" onclose={() => (newUser = null)}>
    <div class="stack">
      <label class="field"><span>Name</span><input type="text" bind:value={newUser.name} autocomplete="off" /></label>
      <label class="field">
        <span>Passwort</span>
        <input type="password" bind:value={newUser.password} autocomplete="new-password" />
        <small>Mindestens 8 Zeichen</small>
      </label>
      <label class="row"><input type="checkbox" bind:checked={newUser.admin} /> Darf Benutzer verwalten</label>
    </div>
    {#snippet actions()}
      <button class="btn text" onclick={() => (newUser = null)}>Abbrechen</button>
      <button class="btn text" disabled={!newUser?.name.trim() || (newUser?.password.length ?? 0) < 8} onclick={addUser}>Anlegen</button>
    {/snippet}
  </Modal>
{/if}

{#if resetFor}
  <Modal title="Neues Passwort für {resetFor.user.name}" onclose={() => (resetFor = null)}>
    <label class="field">
      <span>Neues Passwort</span>
      <input type="password" bind:value={resetFor.password} autocomplete="new-password" />
      <small>Mindestens 8 Zeichen. Bestehende Anmeldungen werden beendet.</small>
    </label>
    {#snippet actions()}
      <button class="btn text" onclick={() => (resetFor = null)}>Abbrechen</button>
      <button class="btn text" disabled={(resetFor?.password.length ?? 0) < 8} onclick={resetPassword}>Setzen</button>
    {/snippet}
  </Modal>
{/if}

{#if deleting}
  {const u = $derived(deleting)}
  <Confirm
    title="„{u.name}“ löschen?"
    text="Tagebuch, Ziele und Favoriten dieser Person werden gelöscht. Rezepte bleiben erhalten."
    onclose={() => (deleting = null)}
    onconfirm={() => removeUser(u)}
  />
{/if}

<style>
  .title {
    font-weight: 500;
  }
  .radio {
    padding: 6px 0;
  }
  .danger-text {
    color: var(--error);
  }
  input[type='radio'] {
    width: 20px;
    height: 20px;
    accent-color: var(--primary);
  }
</style>
