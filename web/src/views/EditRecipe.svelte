<script lang="ts">
  import { ApiError, api, errorText, imageUrl } from '../lib/api.ts'
  import Confirm from '../lib/Confirm.svelte'
  import CropDialog from '../lib/CropDialog.svelte'
  import { inputText, isWebUrl, parseDecimal, sourceName, splitSteps } from '../lib/format.ts'
  import Icon from '../lib/Icon.svelte'
  import { loadBitmap } from '../lib/image.ts'
  import Modal from '../lib/Modal.svelte'
  import { router } from '../lib/router.svelte.ts'
  import { store } from '../lib/store.svelte.ts'
  import type { IdResponse, ImageResponse, RecipeInput } from '../lib/types.ts'

  let { id }: { id: string | null } = $props()

  let loaded = $state(false)
  let base: RecipeInput | null = null
  let baseUpdatedAt: number | null = null

  let title = $state('')
  let description = $state('')
  let servings = $state('4')
  let servingsLabel = $state('Portionen')
  let prepTime = $state('')
  let cookTime = $state('')
  let totalTime = $state('')
  let ingredientsText = $state('')
  let stepsText = $state('')
  let notes = $state('')
  let sourceUrl = $state('')
  let categoryIds = $state<number[]>([])
  let kcal = $state('')
  let protein = $state('')
  let carbs = $state('')
  let fat = $state('')
  let imageFile = $state<string | null>(null)
  let imageUrlRemote = $state<string | null>(null)

  let dirty = $state(false)
  let saving = $state(false)
  let uploading = $state(false)
  let confirmDiscard = $state(false)
  let conflict = $state(false)
  let newCategory = $state<string | null>(null)
  let cropSource = $state<ImageBitmap | null>(null)
  let fileInput = $state<HTMLInputElement>()

  const knownSources = $derived.by(() => {
    const counts = new Map<string, number>()
    for (const r of store.recipes ?? []) {
      if (!r.sourceUrl || isWebUrl(r.sourceUrl)) continue
      const name = sourceName(r.sourceUrl)
      if (name) counts.set(name, (counts.get(name) ?? 0) + 1)
    }
    return [...counts.entries()].sort((a, b) => b[1] - a[1]).map(([n]) => n)
  })

  function fill(d: RecipeInput) {
    base = d
    title = d.title
    description = d.description
    servings = String(d.servings || 4)
    servingsLabel = d.servingsLabel || 'Portionen'
    prepTime = d.prepTime
    cookTime = d.cookTime
    totalTime = d.totalTime
    ingredientsText = d.ingredients.join('\n')
    stepsText = d.steps.join('\n\n')
    notes = d.notes
    sourceUrl = d.sourceUrl ?? ''
    categoryIds = [...d.categoryIds]
    kcal = inputText(d.nutrition?.kcal)
    protein = inputText(d.nutrition?.protein)
    carbs = inputText(d.nutrition?.carbs)
    fat = inputText(d.nutrition?.fat)
    imageFile = d.imageFile ?? null
    imageUrlRemote = d.imageFile ? null : (d.imageUrl ?? null)
  }

  async function load() {
    if (id === null) {
      const draft = store.pendingDraft
      store.pendingDraft = null
      fill(
        draft ?? {
          title: '',
          description: '',
          servings: 4,
          servingsLabel: 'Portionen',
          prepTime: '',
          cookTime: '',
          totalTime: '',
          ingredients: [],
          steps: [],
          notes: '',
          categoryIds: [],
        },
      )
      dirty = draft !== null
      loaded = true
      return
    }
    if (store.recipes === null) await store.loadRecipes()
    const r = store.recipe(id)
    if (!r) {
      store.show('Rezept nicht gefunden')
      router.go('/', true)
      return
    }
    baseUpdatedAt = r.updatedAt
    fill({ ...r, imageUrl: null })
    loaded = true
  }

  void load()

  function cancel() {
    if (dirty && !saving) confirmDiscard = true
    else router.back(id ? `/recipe/${id}` : '/')
  }

  async function chooseImage(e: Event) {
    const file = (e.target as HTMLInputElement).files?.[0]
    ;(e.target as HTMLInputElement).value = ''
    if (!file) return
    try {
      cropSource = await loadBitmap(file)
    } catch {
      store.show('Dieses Bild kann der Browser nicht öffnen')
    }
  }

  async function uploadImage(blob: Blob) {
    cropSource?.close()
    cropSource = null
    uploading = true
    try {
      const res = await api.upload<ImageResponse>('/api/images', [{ name: 'bild.jpg', blob }])
      imageFile = res.file
      imageUrlRemote = null
      dirty = true
    } catch (e) {
      store.show(errorText(e))
    } finally {
      uploading = false
    }
  }

  function toggleCategory(cid: number) {
    categoryIds = categoryIds.includes(cid) ? categoryIds.filter((c) => c !== cid) : [...categoryIds, cid]
    dirty = true
  }

  async function addCategory() {
    const name = (newCategory ?? '').trim()
    newCategory = null
    if (!name) return
    try {
      const res = await api.post<IdResponse>('/api/categories', { name })
      await store.loadCategories()
      categoryIds = [...categoryIds, Number(res.id)]
      dirty = true
    } catch (e) {
      store.show(errorText(e))
    }
  }

  async function save(force = false) {
    if (!title.trim()) {
      store.show('Bitte einen Titel eingeben')
      return
    }
    const k = parseDecimal(kcal)
    const input: RecipeInput = {
      title,
      description,
      servings: parseInt(servings) || base?.servings || 4,
      servingsLabel,
      prepTime,
      cookTime,
      totalTime,
      ingredients: ingredientsText.split('\n'),
      steps: splitSteps(stepsText),
      notes,
      sourceUrl: sourceUrl.trim() || null,
      imageFile,
      imageUrl: imageFile ? null : imageUrlRemote,
      categoryIds,
      nutrition: k === null ? null : { kcal: k, protein: parseDecimal(protein) ?? 0, carbs: parseDecimal(carbs) ?? 0, fat: parseDecimal(fat) ?? 0 },
      baseUpdatedAt: force ? null : baseUpdatedAt,
      createdAt: id === null ? (base?.createdAt ?? null) : null,
    }
    saving = true
    try {
      const res = id === null ? await api.post<IdResponse>('/api/recipes', input) : await api.put<IdResponse>(`/api/recipes/${id}`, input)
      await store.loadRecipes()
      dirty = false
      router.go(`/recipe/${res.id}`, true)
    } catch (e) {
      if (e instanceof ApiError && e.status === 409) conflict = true
      else store.show('Speichern fehlgeschlagen: ' + errorText(e))
    } finally {
      saving = false
    }
  }

  const mark = () => (dirty = true)
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Abbrechen" onclick={cancel}><Icon name="close" /></button>
  <h1>{id === null ? 'Neues Rezept' : 'Bearbeiten'}</h1>
  {#if saving}
    <div class="spinner small-spinner"></div>
  {:else}
    <button class="btn text" disabled={!loaded || uploading} onclick={() => save()}><Icon name="check" /> Speichern</button>
  {/if}
</header>

{#if !loaded}
  <div class="spinner"></div>
{:else}
  <main class="page form" oninput={mark}>
    <div class="image">
      {#if imageFile || imageUrlRemote}
        <img src={imageFile ? imageUrl(imageFile) : imageUrlRemote} alt="" />
      {:else}
        <span class="muted">Kein Bild</span>
      {/if}
      {#if uploading}<div class="overlay"><div class="spinner"></div></div>{/if}
    </div>
    <div class="row">
      <button class="btn tonal" onclick={() => fileInput?.click()}><Icon name="image" size={20} /> Foto wählen</button>
      {#if imageFile || imageUrlRemote}
        <button
          class="btn text danger"
          onclick={() => {
            imageFile = null
            imageUrlRemote = null
            dirty = true
          }}><Icon name="delete" size={20} /> Entfernen</button
        >
      {/if}
    </div>
    <input bind:this={fileInput} class="hidden-input" type="file" accept="image/*" onchange={chooseImage} />

    <label class="field">
      <span>Titel</span>
      <input type="text" bind:value={title} enterkeyhint="next" />
    </label>

    <div>
      <div class="label">Kategorien</div>
      <div class="chips wrap">
        {#each store.categories as c (c.id)}
          <button class={['chip', { selected: categoryIds.includes(c.id) }]} onclick={() => toggleCategory(c.id)}>
            {#if categoryIds.includes(c.id)}<Icon name="check" size={16} />{/if}
            {c.name}
          </button>
        {/each}
        <button class="chip" onclick={() => (newCategory = '')}><Icon name="add" size={16} /> Neu</button>
        <a class="chip" href="#/settings/categories"><Icon name="label" size={16} /> Verwalten</a>
      </div>
    </div>

    <div class="row">
      <label class="field narrow">
        <span>Menge für</span>
        <input type="text" inputmode="numeric" bind:value={servings} />
      </label>
      <label class="field grow">
        <span>Einheit</span>
        <input type="text" bind:value={servingsLabel} placeholder="Portionen" />
      </label>
    </div>

    <label class="field">
      <span>Zutaten</span>
      <textarea rows="8" bind:value={ingredientsText}></textarea>
      <small>Eine Zutat pro Zeile, Menge zuerst: „200 g Mehl“. Überschrift mit Doppelpunkt: „Für den Teig:“</small>
    </label>

    <label class="field">
      <span>Zubereitung</span>
      <textarea rows="10" bind:value={stepsText}></textarea>
      <small>Schritte durch eine Leerzeile trennen</small>
    </label>

    <div class="row three">
      <label class="field"><span>Vorbereitung</span><input type="text" bind:value={prepTime} /></label>
      <label class="field"><span>Kochen</span><input type="text" bind:value={cookTime} /></label>
      <label class="field"><span>Gesamt</span><input type="text" bind:value={totalTime} /></label>
    </div>

    <div>
      <div class="label">Nährwerte pro Portion (optional)</div>
      <small class="muted">z. B. aus dem Kochbuch. Alternativ in der Rezeptansicht die Zutaten Lebensmitteln zuordnen.</small>
      <div class="nutrition">
        <label class="field"><span>kcal</span><input type="text" inputmode="decimal" bind:value={kcal} /></label>
        <label class="field"><span>Eiweiß (g)</span><input type="text" inputmode="decimal" bind:value={protein} /></label>
        <label class="field"><span>Kohlenh. (g)</span><input type="text" inputmode="decimal" bind:value={carbs} /></label>
        <label class="field"><span>Fett (g)</span><input type="text" inputmode="decimal" bind:value={fat} /></label>
      </div>
    </div>

    <label class="field">
      <span>Beschreibung</span>
      <textarea rows="2" bind:value={description}></textarea>
    </label>

    <label class="field">
      <span>Notizen</span>
      <textarea rows="2" bind:value={notes}></textarea>
    </label>

    <label class="field">
      <span>Quelle</span>
      <input type="text" bind:value={sourceUrl} list="known-sources" placeholder="Link oder z. B. „Omas Backbuch, S. 12“" />
      <small>Wird zum Filtern nach Quelle genutzt (Seitenzahl wird dabei ignoriert)</small>
      <datalist id="known-sources">
        {#each knownSources as s (s)}<option value={s}></option>{/each}
      </datalist>
    </label>

    <button class="btn filled block" disabled={saving || uploading} onclick={() => save()}>Speichern</button>
  </main>
{/if}

{#if cropSource}
  <CropDialog
    source={cropSource}
    maxSide={1600}
    onclose={() => {
      cropSource?.close()
      cropSource = null
    }}
    ondone={uploadImage}
  />
{/if}

{#if confirmDiscard}
  <Confirm
    title="Änderungen verwerfen?"
    text="Was du eingegeben hast, geht verloren."
    confirm="Verwerfen"
    onclose={() => (confirmDiscard = false)}
    onconfirm={() => {
      dirty = false
      router.back(id ? `/recipe/${id}` : '/')
    }}
  />
{/if}

{#if conflict}
  <Modal title="Inzwischen geändert" onclose={() => (conflict = false)}>
    <p>
      Jemand anderes hat dieses Rezept gespeichert, während du es bearbeitet hast. Wenn du trotzdem speicherst, werden diese Änderungen
      überschrieben.
    </p>
    {#snippet actions()}
      <button
        class="btn text"
        onclick={() => {
          conflict = false
          dirty = false
          void load()
        }}>Neu laden</button
      >
      <button
        class="btn text danger"
        onclick={() => {
          conflict = false
          void save(true)
        }}>Überschreiben</button
      >
    {/snippet}
  </Modal>
{/if}

{#if newCategory !== null}
  <Modal title="Neue Kategorie" onclose={() => (newCategory = null)}>
    <!-- svelte-ignore a11y_autofocus -->
    <input type="text" bind:value={newCategory} autofocus onkeydown={(e) => e.key === 'Enter' && addCategory()} />
    {#snippet actions()}
      <button class="btn text" onclick={() => (newCategory = null)}>Abbrechen</button>
      <button class="btn text" onclick={addCategory}>Anlegen</button>
    {/snippet}
  </Modal>
{/if}

<svelte:window
  onbeforeunload={(e) => {
    if (dirty) e.preventDefault()
  }}
/>

<style>
  .form {
    display: flex;
    flex-direction: column;
    gap: 16px;
    padding-top: 8px;
    max-width: 720px;
  }
  .image {
    position: relative;
    aspect-ratio: 16 / 9;
    border-radius: var(--radius);
    background: var(--surface-variant);
    display: flex;
    align-items: center;
    justify-content: center;
    overflow: hidden;
  }
  .image img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .overlay {
    position: absolute;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    background: rgb(0 0 0 / 0.3);
  }
  .label {
    font-weight: 600;
    font-size: 0.95rem;
  }
  .narrow {
    width: 110px;
  }
  .row.three > * {
    flex: 1;
    min-width: 0;
  }
  .nutrition {
    display: grid;
    grid-template-columns: repeat(2, 1fr);
    gap: 8px;
    margin-top: 8px;
  }
  @media (min-width: 600px) {
    .nutrition {
      grid-template-columns: repeat(4, 1fr);
    }
  }
  .small-spinner {
    width: 22px;
    height: 22px;
    margin: 0 16px;
  }
</style>
