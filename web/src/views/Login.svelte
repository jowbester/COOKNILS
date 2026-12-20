<script lang="ts">
  import { api, errorText } from '../lib/api.ts'
  import type { LoginResponse, User } from '../lib/types.ts'

  let { setup, version, ondone }: { setup: boolean; version: string; ondone: (user: User) => void } = $props()

  let name = $state('')
  let password = $state('')
  let password2 = $state('')
  let busy = $state(false)
  let error = $state('')

  async function submit(e: SubmitEvent) {
    e.preventDefault()
    error = ''
    if (setup && password !== password2) {
      error = 'Die Passwörter stimmen nicht überein'
      return
    }
    busy = true
    try {
      const res = await api.post<LoginResponse>(setup ? '/api/setup' : '/api/login', { name, password, client: 'web' })
      ondone(res.user)
    } catch (err) {
      error = errorText(err)
    } finally {
      busy = false
    }
  }
</script>

<div class="login">
  <img src="/icon.svg" alt="" width="88" height="88" />
  <h1>Kochbuch</h1>
  {#if setup}
    <p class="muted center">
      Willkommen! Lege das erste Konto an. Es darf weitere Personen hinzufügen (Einstellungen → Personen).
    </p>
  {/if}
  <form onsubmit={submit} class="stack">
    <label class="field">
      <span>Name</span>
      <input type="text" bind:value={name} autocomplete="username" autocapitalize="words" required />
    </label>
    <label class="field">
      <span>Passwort</span>
      <input
        type="password"
        bind:value={password}
        autocomplete={setup ? 'new-password' : 'current-password'}
        minlength={setup ? 8 : undefined}
        required
      />
    </label>
    {#if setup}
      <label class="field">
        <span>Passwort wiederholen</span>
        <input type="password" bind:value={password2} autocomplete="new-password" required />
      </label>
    {/if}
    {#if error}<div class="error-card">{error}</div>{/if}
    <button class="btn filled block" disabled={busy}>{setup ? 'Konto anlegen' : 'Anmelden'}</button>
  </form>
  {#if version}<p class="muted small center version">Version {version}</p>{/if}
</div>

<style>
  .login {
    max-width: 380px;
    margin: 0 auto;
    padding: calc(48px + var(--top)) 24px 48px;
    display: flex;
    flex-direction: column;
    align-items: center;
  }
  img {
    border-radius: 22px;
  }
  h1 {
    margin: 12px 0 16px;
  }
  form {
    width: 100%;
  }
  .version {
    margin-top: 32px;
  }
</style>
