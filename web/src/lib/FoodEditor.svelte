<script lang="ts">
  // Eigenes Lebensmittel anlegen oder ändern (Nährwerte pro 100 g).
  // Optional: Fotos der Verpackung (vorne, hinten) von der KI auslesen lassen.
  import { api, errorText } from './api.ts'
  import { inputText, NOVA_LABELS, parseDecimal } from './format.ts'
  import BarcodeScanner from './BarcodeScanner.svelte'
  import Icon from './Icon.svelte'
  import { prepareImage } from './image.ts'
  import { hasAiKey } from './importing.ts'
  import Modal from './Modal.svelte'
  import Scores from './Scores.svelte'
  import type { Food, FoodDetails, NutritionExtra } from './types.ts'

  let {
    initial = null,
    initialName = '',
    initialBarcode = '',
    onclose,
    onsaved,
  }: {
    initial?: Food | null
    initialName?: string
    initialBarcode?: string
    onclose: () => void
    onsaved: (food: Food) => void
  } = $props()

  // svelte-ignore state_referenced_locally
  const start = initial
  const custom = (start?.source ?? 'custom') === 'custom'
  // svelte-ignore state_referenced_locally
  let name = $state(start?.name ?? initialName)
  let brand = $state(start?.brand ?? '')
  let kcal = $state(inputText(start?.kcal100))
  let protein = $state(inputText(start?.protein100))
  let carbs = $state(inputText(start?.carbs100))
  let fat = $state(inputText(start?.fat100))
  let saturated = $state(inputText(start?.extra100?.saturatedFat))
  let sugar = $state(inputText(start?.extra100?.sugar))
  let fiber = $state(inputText(start?.extra100?.fiber))
  let salt = $state(inputText(start?.extra100?.salt))
  let portion = $state(inputText(start?.servingGrams))
  // svelte-ignore state_referenced_locally
  let code = $state(start?.barcode ?? initialBarcode)
  let ingredients = $state('')
  let allergens = $state('')
  let traces = $state('')
  let additives = $state('')
  let labels = $state('')
  let quantity = $state('')
  // svelte-ignore state_referenced_locally
  let nutriScore = $state<string | null>(start?.nutriScore ?? null)
  // svelte-ignore state_referenced_locally
  let nova = $state<number | null>(start?.nova ?? null)
  let novaEstimated = $state(false)
  let scanning = $state(false)
  // Werte ohne eigenes Eingabefeld (bleiben beim Speichern erhalten)
  let keep = $state({
    mono: start?.extra100?.monounsaturatedFat ?? null,
    poly: start?.extra100?.polyunsaturatedFat ?? null,
  })
  let showMore = $state(false)
  let saving = $state(false)
  let error = $state('')

  // KI
  let ai = $state(false)
  let photos = $state<{ blob: Blob; url: string }[]>([])
  let reading = $state(false)
  let cameraInput = $state<HTMLInputElement>()
  let galleryInput = $state<HTMLInputElement>()

  if (custom) void hasAiKey().then((v) => (ai = v))

  // Gespeicherte Zutaten usw. eines eigenen Lebensmittels laden
  if (start?.id && custom) {
    void api.get<FoodDetails>(`/api/foods/${start.id}/details`).then(
      (d) => {
        ingredients = d.ingredients ?? ''
        allergens = d.allergens.join(', ')
        traces = d.traces.join(', ')
        additives = d.additives.join(', ')
        labels = d.labels.join(', ')
        quantity = d.quantity ?? ''
        novaEstimated = !!d.novaEstimated
      },
      () => {},
    )
  }

  $effect(() => () => photos.forEach((p) => URL.revokeObjectURL(p.url)))

  const valid = $derived(name.trim() !== '' && parseDecimal(kcal) !== null)

  async function addPhotos(e: Event) {
    const input = e.currentTarget as HTMLInputElement
    const files = [...(input.files ?? [])]
    input.value = ''
    error = ''
    for (const f of files.slice(0, 4 - photos.length)) {
      try {
        const blob = await prepareImage(f, 2000)
        photos.push({ blob, url: URL.createObjectURL(blob) })
      } catch (err) {
        error = errorText(err)
      }
    }
  }

  function removePhoto(i: number) {
    URL.revokeObjectURL(photos[i].url)
    photos.splice(i, 1)
  }

  const fmt = (v: number | null | undefined) => inputText(v)
  const list = (t: string) =>
    t
      .split(/[,;]/)
      .map((s) => s.trim())
      .filter(Boolean)

  async function readPhotos() {
    if (!photos.length) return
    reading = true
    error = ''
    try {
      const d = await api.upload<FoodDetails>(
        '/api/foods/ai',
        photos.map((p, i) => ({ name: `foto${i + 1}.jpg`, blob: p.blob })),
        code.replace(/\D/g, '') ? { barcode: code.replace(/\D/g, '') } : {},
      )
      const f = d.food
      name = f.name
      if (f.brand) brand = f.brand
      kcal = fmt(f.kcal100)
      protein = fmt(f.protein100)
      carbs = fmt(f.carbs100)
      fat = fmt(f.fat100)
      saturated = fmt(f.extra100?.saturatedFat)
      sugar = fmt(f.extra100?.sugar)
      fiber = fmt(f.extra100?.fiber)
      salt = fmt(f.extra100?.salt)
      if (f.servingGrams) portion = fmt(f.servingGrams)
      if (f.barcode && !code.trim()) code = f.barcode
      ingredients = d.ingredients ?? ''
      allergens = d.allergens.join(', ')
      traces = d.traces.join(', ')
      keep = {
        mono: f.extra100?.monounsaturatedFat ?? null,
        poly: f.extra100?.polyunsaturatedFat ?? null,
      }
      nutriScore = f.nutriScore ?? null
      nova = f.nova ?? null
      novaEstimated = !!d.novaEstimated
      additives = d.additives.join(', ')
      labels = d.labels.join(', ')
      quantity = d.quantity ?? ''
      showMore = true
    } catch (e) {
      error = errorText(e)
    } finally {
      reading = false
    }
  }

  async function save() {
    if (!valid) return
    saving = true
    error = ''
    const extra: NutritionExtra = {
      saturatedFat: parseDecimal(saturated),
      monounsaturatedFat: keep.mono,
      polyunsaturatedFat: keep.poly,
      sugar: parseDecimal(sugar),
      fiber: parseDecimal(fiber),
      salt: parseDecimal(salt),
    }
    const food: Food = {
      id: start?.id ?? 0,
      name: name.trim(),
      brand: brand.trim(),
      barcode: code.replace(/\D/g, '') || null,
      source: start?.source ?? 'custom',
      kcal100: parseDecimal(kcal) ?? 0,
      protein100: parseDecimal(protein) ?? 0,
      carbs100: parseDecimal(carbs) ?? 0,
      fat100: parseDecimal(fat) ?? 0,
      servingGrams: parseDecimal(portion),
      extra100: Object.values(extra).some((v) => v != null) ? extra : null,
      nutriScore,
      nova,
      favorite: start?.favorite ?? false,
      lastUsed: start?.lastUsed ?? 0,
      createdAt: start?.createdAt ?? Date.now(),
    }
    try {
      if (custom) {
        const details: FoodDetails = {
          food,
          ingredients: ingredients.trim() || null,
          allergens: list(allergens),
          traces: list(traces),
          additives: list(additives),
          labels: list(labels),
          quantity: quantity.trim() || null,
          nutrientLevels: {},
          fetchedAt: 0,
          novaEstimated: nova != null && novaEstimated,
        }
        onsaved(await api.post<Food>('/api/foods/details', details))
      } else {
        onsaved(await api.post<Food>('/api/foods', food))
      }
    } catch (e) {
      error = errorText(e)
    } finally {
      saving = false
    }
  }
</script>

<Modal title={start ? 'Lebensmittel bearbeiten' : 'Eigenes Lebensmittel'} {onclose}>
  <div class="stack">
    {#if custom && ai}
      <div class="ai card stack">
        <div class="row">
          <Icon name="ai" size={20} />
          <strong class="grow">Mit KI aus Fotos ausfüllen</strong>
        </div>
        <p class="small muted">Fotografiere die Vorderseite und die Rückseite mit Nährwerttabelle und Zutaten. Die KI füllt dann alles aus – bitte kurz prüfen.</p>
        {#if photos.length}
          <div class="photos">
            {#each photos as p, i (p.url)}
              <div class="photo">
                <img src={p.url} alt="Foto {i + 1}" />
                <button class="remove" aria-label="Foto entfernen" onclick={() => removePhoto(i)}><Icon name="close" size={16} /></button>
              </div>
            {/each}
          </div>
        {/if}
        {#if reading}
          <div class="progress"></div>
          <p class="small muted center">KI liest die Verpackung …</p>
        {:else}
          {#if photos.length < 4}
            <div class="row">
              <button class="btn tonal grow" onclick={() => cameraInput?.click()}>
                <Icon name="camera" size={20} />
                {photos.length === 0 ? 'Vorderseite' : photos.length === 1 ? 'Rückseite' : 'Noch ein Foto'}
              </button>
              <button class="btn outlined" onclick={() => galleryInput?.click()}><Icon name="image" size={20} /> Galerie</button>
            </div>
          {/if}
          {#if photos.length}
            <button class="btn filled block" onclick={readPhotos}><Icon name="ai" size={20} /> Auslesen</button>
          {/if}
        {/if}
        <input bind:this={cameraInput} class="hidden-input" type="file" accept="image/*" capture="environment" onchange={addPhotos} />
        <input bind:this={galleryInput} class="hidden-input" type="file" accept="image/*" multiple onchange={addPhotos} />
      </div>
    {/if}

    <label class="field"><span>Name</span><input type="text" bind:value={name} /></label>
    <label class="field"><span>Marke (optional)</span><input type="text" bind:value={brand} /></label>
    {#if custom}
      <div class="rating">
        <div class="label">Nutri-Score</div>
        <div class="choices" role="radiogroup" aria-label="Nutri-Score">
          <button class={['choice', { on: !nutriScore }]} role="radio" aria-checked={!nutriScore} onclick={() => (nutriScore = null)}>–</button>
          {#each ['a', 'b', 'c', 'd', 'e'] as g (g)}
            <button class={['choice', `ns-${g}`, { on: nutriScore === g }]} role="radio" aria-checked={nutriScore === g} onclick={() => (nutriScore = g)}>
              {g.toUpperCase()}
            </button>
          {/each}
        </div>
        <div class="label">NOVA (Verarbeitungsgrad)</div>
        <div class="choices" role="radiogroup" aria-label="NOVA-Gruppe">
          <button class={['choice', { on: !nova }]} role="radio" aria-checked={!nova} onclick={() => ((nova = null), (novaEstimated = false))}>–</button>
          {#each [1, 2, 3, 4] as n (n)}
            <button
              class={['choice', `nova-${n}`, { on: nova === n }]}
              role="radio"
              aria-checked={nova === n}
              onclick={() => ((nova = n), (novaEstimated = false))}>{n}</button
            >
          {/each}
        </div>
        {#if nova}
          <div class="small muted">{NOVA_LABELS[nova]}{novaEstimated ? ' (von der KI geschätzt)' : ''}</div>
        {/if}
      </div>
    {:else if nutriScore || nova}
      <Scores {nutriScore} {nova} large />
    {/if}
    <div class="label">Nährwerte pro 100 g</div>
    <div class="grid">
      <label class="field"><span>kcal</span><input type="text" inputmode="decimal" bind:value={kcal} /></label>
      <label class="field"><span>Eiweiß (g)</span><input type="text" inputmode="decimal" bind:value={protein} /></label>
      <label class="field"><span>Kohlenh. (g)</span><input type="text" inputmode="decimal" bind:value={carbs} /></label>
      <label class="field"><span>Fett (g)</span><input type="text" inputmode="decimal" bind:value={fat} /></label>
    </div>
    <label class="field"><span>Portion/Stück in g (optional)</span><input type="text" inputmode="decimal" bind:value={portion} /></label>
    <div class="field">
      <label for="food-barcode">Barcode (optional)</label>
      <div class="row barcode">
        <input id="food-barcode" class="grow" type="text" inputmode="numeric" bind:value={code} />
        <button class="btn tonal" onclick={() => (scanning = true)}><Icon name="barcode" size={20} /> Scannen</button>
      </div>
    </div>

    <button class="btn text more-toggle" onclick={() => (showMore = !showMore)}>
      <Icon name={showMore ? 'up' : 'down'} size={20} /> Weitere Nährwerte{custom ? ', Zutaten & Allergene' : ''}
    </button>
    {#if showMore}
      <div class="grid">
        <label class="field"><span>davon gesättigt (g)</span><input type="text" inputmode="decimal" bind:value={saturated} /></label>
        <label class="field"><span>davon Zucker (g)</span><input type="text" inputmode="decimal" bind:value={sugar} /></label>
        <label class="field"><span>Ballaststoffe (g)</span><input type="text" inputmode="decimal" bind:value={fiber} /></label>
        <label class="field"><span>Salz (g)</span><input type="text" inputmode="decimal" bind:value={salt} /></label>
      </div>
      {#if custom}
        <label class="field"><span>Zutaten</span><textarea rows="4" bind:value={ingredients}></textarea></label>
        <label class="field"><span>Allergene (mit Komma getrennt)</span><input type="text" bind:value={allergens} /></label>
        <label class="field"><span>Kann Spuren enthalten</span><input type="text" bind:value={traces} /></label>
        <label class="field"><span>Zusatzstoffe (mit Komma getrennt)</span><input type="text" bind:value={additives} /></label>
        <label class="field"><span>Siegel, z. B. Bio, Vegan</span><input type="text" bind:value={labels} /></label>
        <label class="field"><span>Packungsgröße, z. B. 500 g</span><input type="text" bind:value={quantity} /></label>
      {/if}
    {/if}
    {#if error}<div class="error-card">{error}</div>{/if}
  </div>
  {#snippet actions()}
    <button class="btn text" onclick={onclose}>Abbrechen</button>
    <button class="btn text" disabled={!valid || saving || reading} onclick={save}>Speichern</button>
  {/snippet}
</Modal>

{#if scanning}
  <BarcodeScanner
    confirmLabel="Übernehmen"
    onclose={() => (scanning = false)}
    oncode={(c) => {
      code = c
      scanning = false
    }}
  />
{/if}

<style>
  .label {
    font-weight: 600;
    font-size: 0.9rem;
  }
  .grid {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 8px;
    margin-top: 8px;
  }
  .ai {
    background: var(--surface-container);
    border-radius: var(--radius);
    padding: 12px;
    gap: 8px;
  }
  .ai p {
    margin: 0;
  }
  .photos {
    display: flex;
    gap: 8px;
    flex-wrap: wrap;
  }
  .photo {
    position: relative;
    width: 72px;
    height: 72px;
  }
  .photo img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    border-radius: 10px;
  }
  .remove {
    position: absolute;
    top: -6px;
    right: -6px;
    width: 26px;
    height: 26px;
    border-radius: 13px;
    border: none;
    background: var(--on-surface);
    color: var(--surface);
    display: grid;
    place-items: center;
    padding: 0;
    cursor: pointer;
  }
  .rating {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }
  .choices {
    display: flex;
    gap: 6px;
  }
  .choice {
    flex: 1;
    min-height: 38px;
    border-radius: 10px;
    border: 1px solid var(--outline);
    background: transparent;
    color: var(--on-surface);
    font: inherit;
    font-weight: 700;
    cursor: pointer;
    opacity: 0.55;
  }
  .choice.on {
    opacity: 1;
    border-color: transparent;
    outline: 2px solid var(--on-surface);
    outline-offset: 1px;
  }
  .choice:not([class*='-']).on {
    background: var(--secondary-container);
    outline: none;
  }
  .ns-a { background: #038141; color: #fff; }
  .ns-b { background: #85bb2f; color: #10220a; }
  .ns-c { background: #fecb02; color: #2a2100; }
  .ns-d { background: #ee8100; color: #fff; }
  .ns-e { background: #e63e11; color: #fff; }
  .nova-1 { background: #00aa00; color: #fff; }
  .nova-2 { background: #ffcc00; color: #2a2100; }
  .nova-3 { background: #ff6600; color: #fff; }
  .nova-4 { background: #d40000; color: #fff; }
  .field > label {
    font-size: 0.8rem;
    font-weight: 500;
    color: var(--on-surface-variant);
  }
  .barcode {
    gap: 8px;
  }
  .barcode input {
    min-width: 0;
  }
  .more-toggle {
    align-self: flex-start;
    padding-left: 0;
  }
</style>
