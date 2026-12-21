<script lang="ts">
  import { api, errorText, imageUrl } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import {
    dayLabel,
    formatIngredient,
    formatNumber,
    isWebUrl,
    kcalText,
    parseIngredient,
    perLabel,
    quantityText,
    scaleNutrition,
    sourceName,
    stepNumbers,
    webUrl,
  } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import Menu from '../lib/Menu.svelte'
  import Modal from '../lib/Modal.svelte'
  import NutritionView from '../lib/Nutrition.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { bringUrl, recipeText, shareText } from '../lib/share.ts'
  import StepRow from '../lib/StepRow.svelte'
  import Stepper from '../lib/Stepper.svelte'
  import { store } from '../lib/store.svelte.ts'
  import TrackRecipeDialog from '../lib/TrackRecipeDialog.svelte'
  import { trackedText } from '../lib/split.svelte.ts'
  import type { Portion, RecipeNutrition } from '../lib/types.ts'

  let { id }: { id: string } = $props()

  const r = $derived(store.recipe(id))
  let chosenServings = $state<number | null>(null)
  const servings = $derived(chosenServings ?? r?.servings ?? 1)
  const factor = $derived(r ? servings / Math.max(1, r.servings) : 1)
  const ingredients = $derived((r?.ingredients ?? []).filter((l) => l.trim()).map(parseIngredient))
  const lines = $derived(ingredients.filter((i) => !i.isHeader).map((i) => formatIngredient(i, factor)))
  const numbers = $derived(stepNumbers(r?.steps ?? []))
  const categories = $derived(store.categories.filter((c) => r?.categoryIds.includes(c.id)))
  const planned = $derived(store.plannedIds.has(id))
  const times = $derived(
    r
      ? [
          r.prepTime && `Vorbereitung ${r.prepTime}`,
          r.cookTime && `Kochen/Backen ${r.cookTime}`,
          r.totalTime && `Gesamt ${r.totalTime}`,
        ].filter(Boolean)
      : [],
  )

  let nutrition = $state<RecipeNutrition | null>(null)
  let shopOpen = $state(false)
  let selected = $state<boolean[]>([])
  let trackOpen = $state(false)
  let deleteOpen = $state(false)

  async function loadNutrition() {
    nutrition = await api.get<RecipeNutrition>(`/api/recipes/${id}/nutrition`).catch(() => nutrition)
  }

  $effect(() => {
    void loadNutrition()
    return store.subscribe((t) => {
      if (t === 'recipes' || t === 'foods' || t === '*') void loadNutrition()
    })
  })

  async function toggleFavorite() {
    if (!r) return
    try {
      await api.put(`/api/recipes/${id}/favorite`, { value: !r.favorite })
      r.favorite = !r.favorite
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function togglePlan() {
    try {
      if (planned) {
        await api.del(`/api/plan/recipe/${id}`)
        store.show('Vom Wochenplan entfernt')
      } else {
        await api.post('/api/plan', { recipeId: id })
        store.show('Zum Wochenplan hinzugefügt')
      }
      await store.loadPlan()
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function setPreferStated(value: boolean) {
    try {
      await api.put(`/api/recipes/${id}/prefer-stated`, { value })
      await loadNutrition()
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function remove() {
    try {
      await api.del(`/api/recipes/${id}`)
      await store.loadRecipes()
      await store.loadPlan()
      store.show('Rezept gelöscht')
      router.go('/', true)
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function share() {
    if (!r) return
    const res = await shareText(r.title, recipeText(r, lines, servings, isWebUrl(r.sourceUrl)))
    if (res === 'copied') store.show('Rezept in die Zwischenablage kopiert')
  }

  function openShop() {
    selected = lines.map(() => true)
    shopOpen = true
  }

  async function shareList() {
    if (!r) return
    const chosen = lines.filter((_, i) => selected[i])
    shopOpen = false
    if (!chosen.length) return
    const res = await shareText(r.title, `${r.title}\n${chosen.map((l) => `• ${l}`).join('\n')}`)
    if (res === 'copied') store.show('Liste in die Zwischenablage kopiert')
  }

  async function track(percent: number, day: number, others: Portion[]) {
    if (!r || !nutrition?.perServing) return
    trackOpen = false
    try {
      await api.post('/api/log/recipe', { day, recipeId: id, percent, servings, others })
      const kcal = nutrition.perServing.kcal * servings * (percent / 100)
      store.show(trackedText(kcal, others, ` (${dayLabel(day)})`))
    } catch (e) {
      store.show(errorText(e))
    }
  }
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>{r?.title ?? ''}</h1>
  {#if r}
    <button class={['icon-btn', { active: r.favorite }]} aria-label={r.favorite ? 'Kein Favorit mehr' : 'Favorit'} onclick={toggleFavorite}>
      <Icon name={r.favorite ? 'star' : 'starOutline'} />
    </button>
    <Menu
      items={[
        { label: 'Bearbeiten', icon: 'edit', run: () => router.go(`/recipe/${id}/edit`) },
        { label: 'Als Text teilen', icon: 'share', run: share },
        { label: 'Löschen', icon: 'delete', danger: true, run: () => (deleteOpen = true) },
      ]}
    />
  {/if}
</header>

{#if store.recipes === null}
  <div class="spinner"></div>
{:else if !r}
  <div class="page empty">
    <p>Dieses Rezept gibt es nicht mehr.</p>
    <a class="btn tonal" href="#/">Zu den Rezepten</a>
  </div>
{:else}
  <main class="page detail">
    {#if r.imageFile}
      <img class="hero" src={imageUrl(r.imageFile)} alt="" />
    {/if}

    <h2 class="title">{r.title}</h2>
    {#if r.description}<p class="muted">{r.description}</p>{/if}
    {#if categories.length}
      <div class="chips wrap">
        {#each categories as c (c.id)}<span class="chip">{c.name}</span>{/each}
      </div>
    {/if}
    {#if times.length}
      <div class="row muted small"><Icon name="timer" size={18} /> {times.join('  ·  ')}</div>
    {/if}

    <div class="actions">
      <a class="btn filled block" href="#/recipe/{id}/cook?servings={servings}"><Icon name="cook" size={20} /> Kochmodus</a>
      <div class="row">
        <button class="btn outlined grow" onclick={openShop}><Icon name="cart" size={20} /> Einkaufen</button>
        <button class={['btn grow', { tonal: planned, outlined: !planned }]} onclick={togglePlan}>
          <Icon name={planned ? 'playlistCheck' : 'playlistAdd'} size={20} />
          {planned ? 'Geplant' : 'Planen'}
        </button>
      </div>
    </div>

    <div class="columns">
      <section>
        <h3 class="section-title">Zutaten</h3>
        <Stepper value={servings} label={r.servingsLabel} onchange={(v) => (chosenServings = v)} />
        <table class="ingredients">
          <tbody>
            {#each ingredients as ing, i (i)}
              {#if ing.isHeader}
                <tr><th colspan="2">{ing.raw.trim().replace(/:$/, '')}</th></tr>
              {:else}
                <tr>
                  <td class="qty">{quantityText(ing, factor)}</td>
                  <td>{ing.amount == null ? ing.raw.trim() : ing.name}</td>
                </tr>
              {/if}
            {/each}
          </tbody>
        </table>
      </section>

      {#if r.steps.length}
        <section>
          <h3 class="section-title">Zubereitung</h3>
          {#each r.steps as step, i (i)}
            <StepRow number={numbers[i]} text={step} />
          {/each}
        </section>
      {/if}
    </div>

    <section>
      <h3 class="section-title">Nährwerte</h3>
      {#if nutrition?.computedPerServing && nutrition.stated}
        <div class="chips">
          <button class={['chip', { selected: !nutrition.preferStated }]} onclick={() => setPreferStated(false)}>Aus Zutaten</button>
          <button class={['chip', { selected: nutrition.preferStated }]} onclick={() => setPreferStated(true)}>Laut Rezept</button>
        </div>
      {/if}
      {#if nutrition === null}
        <div class="spinner"></div>
      {:else if !nutrition.perServing}
        <p class="muted">
          Für dieses Rezept sind keine Nährwerte hinterlegt. Trage sie beim Bearbeiten ein (z. B. aus dem Kochbuch) oder ordne die Zutaten
          Lebensmitteln zu – dann rechnet die App selbst.
        </p>
      {:else}
        {const usesStated = $derived(!!nutrition.stated && (nutrition.preferStated || !nutrition.computedPerServing))}
        <div class="card stack">
          <div class="muted small">{perLabel(r.servingsLabel)}</div>
          <NutritionView n={nutrition.perServing} />
          <div class="small">Ganzes Rezept ({servings} {r.servingsLabel}): {kcalText(nutrition.perServing.kcal * servings)}</div>
          <div class="muted small">
            {#if usesStated}
              Angabe aus dem Rezept
            {:else}
              Berechnet aus {nutrition.mapped} von {nutrition.ingredientCount} Zutaten{nutrition.mapped < nutrition.ingredientCount
                ? ' – fehlende Zutaten zählen nicht mit'
                : ''}
            {/if}
          </div>
        </div>
      {/if}
      <div class="row nutrition-buttons">
        <button class="btn tonal grow" disabled={!nutrition?.perServing} onclick={() => (trackOpen = true)}>
          <Icon name="fire" size={20} /> Gegessen
        </button>
        <a class="btn outlined grow" href="#/recipe/{id}/nutrition"><Icon name="edit" size={20} /> Zutaten</a>
      </div>
    </section>

    {#if r.notes}
      <section>
        <h3 class="section-title">Notizen</h3>
        <p class="notes">{r.notes}</p>
      </section>
    {/if}

    {#if r.sourceUrl}
      <hr />
      {#if isWebUrl(r.sourceUrl)}
        <a class="btn text source" href={webUrl(r.sourceUrl)} target="_blank" rel="noopener noreferrer">
          <Icon name="open" size={18} />
          {sourceName(r.sourceUrl)}
        </a>
      {:else}
        <div class="row muted"><Icon name="book" size={18} /> Quelle: {r.sourceUrl}</div>
      {/if}
    {/if}
  </main>

  {#if shopOpen}
    <Modal title="Auf die Einkaufsliste" onclose={() => (shopOpen = false)}>
      {#if isWebUrl(r.sourceUrl)}
        <p class="small">
          Bring-Import übernimmt das Originalrezept von der Webseite (für {servings}
          {r.servingsLabel}). In Bring kannst du dann abwählen, was du schon hast.
        </p>
        <a
          class="btn filled block"
          href={bringUrl(webUrl(r.sourceUrl!), r.servings, servings)}
          target="_blank"
          rel="noopener noreferrer"
          onclick={() => (shopOpen = false)}>Mit Bring importieren</a
        >
        <hr />
      {/if}
      <p class="small">Was fehlt dir? Abhaken und als Liste teilen:</p>
      {#each lines as line, i (i)}
        <label class="row check">
          <input type="checkbox" bind:checked={selected[i]} />
          <span>{line}</span>
        </label>
      {/each}
      {#snippet actions()}
        <button class="btn text" onclick={() => (shopOpen = false)}>Abbrechen</button>
        <button class="btn text" onclick={shareList}>Liste teilen</button>
      {/snippet}
    </Modal>
  {/if}

  {#if trackOpen && nutrition?.perServing}
    <TrackRecipeDialog
      title={r.title}
      whole={scaleNutrition(nutrition.perServing, servings)}
      {servings}
      servingsLabel={r.servingsLabel}
      onclose={() => (trackOpen = false)}
      onconfirm={track}
    />
  {/if}

  {#if deleteOpen}
    <Confirm title="Rezept löschen?" text="„{r.title}“ wird endgültig gelöscht." onclose={() => (deleteOpen = false)} onconfirm={remove} />
  {/if}
{/if}

<style>
  .hero {
    display: block;
    width: calc(100% + 32px);
    margin: 0 -16px;
    aspect-ratio: 16 / 10;
    object-fit: cover;
    background: var(--surface-variant);
  }
  @media (min-width: 700px) {
    .hero {
      width: 100%;
      margin: 0;
      border-radius: var(--radius);
      max-height: 420px;
    }
  }
  .title {
    margin: 16px 0 6px;
    font-size: 1.5rem;
    font-weight: 500;
  }
  .actions {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin-top: 16px;
  }
  .columns {
    display: grid;
    gap: 0 32px;
  }
  @media (min-width: 760px) {
    .columns {
      grid-template-columns: minmax(260px, 2fr) 3fr;
    }
  }
  .ingredients {
    width: 100%;
    margin-top: 8px;
    border-collapse: collapse;
  }
  .ingredients td,
  .ingredients th {
    padding: 6px 0;
    vertical-align: top;
    text-align: left;
    line-height: 1.35;
  }
  .ingredients th {
    padding-top: 14px;
    font-weight: 600;
  }
  .ingredients .qty {
    width: 1%;
    padding-right: 14px;
    white-space: nowrap;
    text-align: right;
    font-weight: 500;
  }
  .nutrition-buttons {
    margin-top: 12px;
  }
  .notes {
    white-space: pre-line;
  }
  hr {
    margin: 20px 0 8px;
    border: none;
    border-top: 1px solid color-mix(in srgb, var(--outline) 40%, transparent);
  }
  .source {
    max-width: 100%;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .check {
    padding: 6px 0;
  }
</style>
