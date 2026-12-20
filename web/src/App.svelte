<script lang="ts">
  import { api, setUnauthorizedHandler } from './lib/api.ts'
  import Icon from './lib/Icon.svelte'
  import { router } from './lib/router.svelte.ts'
  import { store } from './lib/store.svelte.ts'
  import type { SetupState, User } from './lib/types.ts'
  import Login from './views/Login.svelte'
  import Home from './views/Home.svelte'
  import RecipeDetail from './views/RecipeDetail.svelte'
  import EditRecipe from './views/EditRecipe.svelte'
  import CookMode from './views/CookMode.svelte'
  import IngredientNutrition from './views/IngredientNutrition.svelte'
  import ImportUrl from './views/ImportUrl.svelte'
  import ImportPhoto from './views/ImportPhoto.svelte'
  import ImportText from './views/ImportText.svelte'
  import Batch from './views/Batch.svelte'
  import Collect from './views/Collect.svelte'
  import Plan from './views/Plan.svelte'
  import Shopping from './views/Shopping.svelte'
  import Tracking from './views/Tracking.svelte'
  import TrackAdd from './views/TrackAdd.svelte'
  import Goals from './views/Goals.svelte'
  import History from './views/History.svelte'
  import Foods from './views/Foods.svelte'
  import Settings from './views/Settings.svelte'
  import Categories from './views/Categories.svelte'

  let phase = $state<'loading' | 'login' | 'setup' | 'ready' | 'offline'>('loading')
  let version = $state('')

  async function start() {
    phase = 'loading'
    try {
      const setup = await api.get<SetupState>('/api/setup')
      version = setup.version
      if (setup.needsSetup) {
        phase = 'setup'
        return
      }
    } catch {
      phase = 'offline'
      return
    }
    try {
      store.user = await api.get<User>('/api/me')
      await enter()
    } catch {
      phase = 'login'
    }
  }

  async function enter() {
    phase = 'ready'
    store.connect()
    await store.loadAll()
  }

  setUnauthorizedHandler(() => {
    if (phase === 'ready') {
      store.reset()
      phase = 'login'
    }
  })

  start()

  // Wenn die App aus dem Hintergrund zurückkommt (iPhone), Daten auffrischen
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && phase === 'ready') {
      store.connect()
      void store.loadAll()
    }
  })

  const parts = $derived(router.parts)
  const tab = $derived(parts[0] === 'tracking' ? 'tracking' : 'recipes')
  const showTabs = $derived(parts.length === 0 || (parts[0] === 'tracking' && parts.length === 1))
</script>

{#if phase === 'loading'}
  <div class="spinner" style="margin-top: 40vh"></div>
{:else if phase === 'offline'}
  <div class="page empty">
    <h2>Server nicht erreichbar</h2>
    <p>Bist du im Heimnetz? Das Kochbuch läuft auf dem Heimserver und ist nur im WLAN zu Hause erreichbar.</p>
    <button class="btn filled" onclick={start}>Nochmal versuchen</button>
  </div>
{:else if phase === 'login' || phase === 'setup'}
  <Login
    setup={phase === 'setup'}
    {version}
    ondone={(user) => {
      store.user = user
      void enter()
    }}
  />
{:else}
  {#key router.path}
    {#if parts.length === 0}
      <Home />
    {:else if parts[0] === 'recipe' && parts[2] === 'edit'}
      <EditRecipe id={parts[1]} />
    {:else if parts[0] === 'recipe' && parts[2] === 'cook'}
      <CookMode id={parts[1]} />
    {:else if parts[0] === 'recipe' && parts[2] === 'nutrition'}
      <IngredientNutrition id={parts[1]} />
    {:else if parts[0] === 'recipe'}
      <RecipeDetail id={parts[1]} />
    {:else if parts[0] === 'new'}
      <EditRecipe id={null} />
    {:else if parts[0] === 'import' && parts[1] === 'url'}
      <ImportUrl />
    {:else if parts[0] === 'import' && parts[1] === 'photo'}
      <ImportPhoto />
    {:else if parts[0] === 'import' && parts[1] === 'text'}
      <ImportText />
    {:else if parts[0] === 'import' && parts[1] === 'batch'}
      <Batch />
    {:else if parts[0] === 'import' && parts[1] === 'collect'}
      <Collect />
    {:else if parts[0] === 'plan'}
      <Plan />
    {:else if parts[0] === 'shopping'}
      <Shopping />
    {:else if parts[0] === 'tracking' && parts[1] === 'add'}
      <TrackAdd />
    {:else if parts[0] === 'tracking' && parts[1] === 'goals'}
      <Goals />
    {:else if parts[0] === 'tracking' && parts[1] === 'history'}
      <History />
    {:else if parts[0] === 'tracking' && parts[1] === 'foods'}
      <Foods />
    {:else if parts[0] === 'tracking'}
      <Tracking />
    {:else if parts[0] === 'settings' && parts[1] === 'categories'}
      <Categories />
    {:else if parts[0] === 'settings'}
      <Settings
        onlogout={() => {
          store.reset()
          phase = 'login'
        }}
      />
    {:else}
      <div class="page empty">
        <p>Diese Seite gibt es nicht.</p>
        <a class="btn tonal" href="#/">Zu den Rezepten</a>
      </div>
    {/if}
  {/key}

  {#if showTabs}
    <nav class="tabs">
      <a href="#/" class={{ active: tab === 'recipes' }}>
        <span class="pill"><Icon name="book" /></span>
        Rezepte
      </a>
      <a href="#/tracking" class={{ active: tab === 'tracking' }}>
        <span class="pill"><Icon name="fire" /></span>
        Tracking
      </a>
    </nav>
  {/if}
{/if}

{#if store.toast}
  <div class="toast" role="status">
    <span>{store.toast.text}</span>
    {#if store.toast.action}
      <button
        class="btn text"
        onclick={() => {
          store.toast?.action?.run()
          store.toast = null
        }}>{store.toast.action.label}</button
      >
    {/if}
  </div>
{/if}

<style>
  .tabs {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    z-index: 30;
    display: flex;
    justify-content: center;
    gap: 8px;
    padding: 10px 8px calc(10px + var(--bottom));
    background: var(--surface-container);
  }
  .tabs a {
    flex: 0 1 180px;
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 4px;
    font-size: 0.8rem;
    font-weight: 500;
    color: var(--on-surface-variant);
    text-decoration: none;
  }
  .pill {
    display: flex;
    justify-content: center;
    width: 64px;
    padding: 4px 0;
    border-radius: 16px;
  }
  .tabs a.active {
    color: var(--on-surface);
  }
  .tabs a.active .pill {
    background: var(--secondary-container);
    color: var(--on-secondary-container);
  }
  .toast {
    position: fixed;
    left: 50%;
    transform: translateX(-50%);
    bottom: calc(96px + var(--bottom));
    z-index: 100;
    display: flex;
    align-items: center;
    gap: 8px;
    width: max-content;
    max-width: calc(100vw - 32px);
    padding: 10px 12px 10px 16px;
    border-radius: 8px;
    background: #322825;
    color: #fbeee9;
    box-shadow: 0 4px 16px rgb(0 0 0 / 0.3);
  }
  .toast .btn {
    color: #ffb4a3;
  }
</style>
