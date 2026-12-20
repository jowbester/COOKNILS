<script lang="ts">
  // Rezept aus Fotos (mehrere Seiten) oder aus einer PDF erkennen – auf dem Server.
  import { api, errorText } from '../lib/api.ts'
  import CropDialog from '../lib/CropDialog.svelte'
  import DuplicateDialog from '../lib/DuplicateDialog.svelte'
  import Icon from '../lib/Icon.svelte'
  import { loadBitmap, prepareImage, toJpeg } from '../lib/image.ts'
  import { hasAiKey, openDraft } from '../lib/importing.ts'
  import { router } from '../lib/router.svelte.ts'
  import type { ImageResponse, ImportResult } from '../lib/types.ts'

  interface Photo {
    blob: Blob
    url: string
    readText: boolean
  }

  const pdfMode = router.query.get('pdf') === '1'

  let photos = $state<Photo[]>([])
  let cover = $state(-1)
  let pdf = $state<File | null>(null)
  let busy = $state('')
  let error = $state('')
  let ai = $state(false)
  let crop = $state<{ index: number; bitmap: ImageBitmap } | null>(null)
  let duplicate = $state<ImportResult | null>(null)
  let cameraInput = $state<HTMLInputElement>()
  let galleryInput = $state<HTMLInputElement>()
  let pdfInput = $state<HTMLInputElement>()

  void hasAiKey().then((v) => (ai = v))

  $effect(() => () => photos.forEach((p) => URL.revokeObjectURL(p.url)))

  async function add(e: Event, cropLast = false) {
    const input = e.target as HTMLInputElement
    const files = [...(input.files ?? [])]
    input.value = ''
    if (!files.length) return
    error = ''
    busy = 'Fotos werden vorbereitet …'
    try {
      for (const f of files) {
        const blob = await prepareImage(f, 2400)
        photos.push({ blob, url: URL.createObjectURL(blob), readText: true })
      }
      if (cover < 0) cover = 0
    } catch {
      error = 'Mindestens ein Foto konnte nicht geöffnet werden'
    } finally {
      busy = ''
    }
    if (cropLast && photos.length) void openCrop(photos.length - 1)
  }

  async function openCrop(index: number) {
    crop = { index, bitmap: await loadBitmap(photos[index].blob) }
  }

  function cropped(blob: Blob) {
    if (!crop) return
    const p = photos[crop.index]
    URL.revokeObjectURL(p.url)
    photos[crop.index] = { ...p, blob, url: URL.createObjectURL(blob) }
    crop.bitmap.close()
    crop = null
  }

  function remove(index: number) {
    URL.revokeObjectURL(photos[index].url)
    photos.splice(index, 1)
    if (!photos.length) cover = -1
    else if (cover === index) cover = 0
    else if (cover > index) cover--
  }

  function toggleText(index: number) {
    const p = photos[index]
    p.readText = !p.readText
    // "Nur Bild" = vermutlich das Foto vom fertigen Gericht
    if (!p.readText) cover = index
  }

  async function run(useAi: boolean) {
    error = ''
    try {
      let res: ImportResult
      if (pdfMode) {
        if (!pdf) return
        busy = useAi ? 'KI liest die PDF …' : 'PDF wird gelesen …'
        res = await api.upload<ImportResult>('/api/import/pdf', [{ name: pdf.name, blob: pdf }], { useAi: String(useAi) })
      } else {
        const text = photos.filter((p) => p.readText)
        if (!text.length) {
          error = 'Mindestens ein Foto muss zum Auslesen markiert sein'
          return
        }
        busy = useAi ? 'KI liest das Rezept …' : 'Text wird erkannt …'
        res = await api.upload<ImportResult>(
          '/api/import/images',
          text.map((p, i) => ({ name: `seite${i + 1}.jpg`, blob: p.blob })),
          { useAi: String(useAi) },
        )
        const coverPhoto = photos[cover]
        if (coverPhoto) {
          busy = 'Bild wird gespeichert …'
          const bmp = await loadBitmap(coverPhoto.blob)
          const small = await toJpeg(bmp, 1600)
          bmp.close()
          const img = await api.upload<ImageResponse>('/api/images', [{ name: 'bild.jpg', blob: small }])
          res.draft.imageFile = img.file
          res.draft.imageUrl = null
        }
      }
      if (res.existingId) duplicate = res
      else openDraft(res.draft)
    } catch (e) {
      error = errorText(e)
    } finally {
      busy = ''
    }
  }

  const ready = $derived(pdfMode ? !!pdf : photos.length > 0)
</script>

<header class="topbar">
  <button class="icon-btn" aria-label="Zurück" onclick={() => router.back()}><Icon name="back" /></button>
  <h1>{pdfMode ? 'PDF einlesen' : 'Rezept fotografieren'}</h1>
</header>

<main class="page stack">
  {#if pdfMode}
    <p>Wähle eine PDF mit einem Rezept – z. B. aus einer E-Mail oder einem Download. Text und das größte Bild werden übernommen.</p>
    <button class="btn tonal" onclick={() => pdfInput?.click()}><Icon name="file" size={20} /> {pdf ? 'Andere PDF wählen' : 'PDF wählen'}</button>
    {#if pdf}<div class="card row"><Icon name="file" /> <span class="grow">{pdf.name}</span></div>{/if}
    <input
      bind:this={pdfInput}
      class="hidden-input"
      type="file"
      accept="application/pdf,.pdf"
      onchange={(e) => {
        pdf = (e.target as HTMLInputElement).files?.[0] ?? null
        error = ''
      }}
    />
  {:else}
    <p>
      Fotografiere das Rezept – auch mehrere Seiten und gern ein Foto vom fertigen Gericht. Tippe auf ein Foto zum Zuschneiden. Das Foto
      mit Stern wird das Rezeptbild (Standard: das erste) – beim Foto vom fertigen Gericht das T ausschalten, dann wird es automatisch das
      Rezeptbild.
    </p>
    <div class="row">
      <button class="btn tonal grow" onclick={() => cameraInput?.click()}><Icon name="camera" size={20} /> {photos.length ? 'Noch ein Foto' : 'Kamera'}</button>
      <button class="btn outlined grow" onclick={() => galleryInput?.click()}><Icon name="image" size={20} /> Galerie</button>
    </div>
    <input bind:this={cameraInput} class="hidden-input" type="file" accept="image/*" capture="environment" onchange={(e) => add(e, true)} />
    <input bind:this={galleryInput} class="hidden-input" type="file" accept="image/*" multiple onchange={(e) => add(e)} />

    {#if photos.length}
      <div class="photos">
        {#each photos as p, i (p.url)}
          <div class="photo">
            <button class="img" aria-label="Foto {i + 1} zuschneiden" onclick={() => openCrop(i)}><img src={p.url} alt="Foto {i + 1}" /></button>
            <button class="corner remove" aria-label="Entfernen" onclick={() => remove(i)}><Icon name="close" size={18} /></button>
            <div class="tools">
              <button class={['tool', { on: cover === i }]} aria-label="Als Rezeptbild" onclick={() => (cover = i)}>
                <Icon name={cover === i ? 'star' : 'starOutline'} size={20} />
              </button>
              <button class={['tool text', { on: p.readText }]} aria-label={p.readText ? 'Text wird ausgelesen' : 'Nur Bild'} onclick={() => toggleText(i)}>
                T
              </button>
            </div>
            <div class="caption">
              {cover === i && !p.readText ? 'Rezeptbild' : cover === i ? 'Bild + Text' : p.readText ? 'Text' : 'Nur Bild'}
            </div>
          </div>
        {/each}
      </div>
    {/if}
  {/if}

  {#if busy}
    <div class="progress"></div>
    <p class="muted center">{busy}</p>
  {:else if ready}
    <button class="btn tonal block" onclick={() => run(false)}>Auf dem Server erkennen (kostenlos)</button>
    {#if ai}
      <button class="btn filled block" onclick={() => run(true)}><Icon name="ai" size={20} /> Mit KI erkennen (genauer)</button>
    {:else}
      <a class="btn text block" href="#/settings">KI-Erkennung einrichten (API-Schlüssel) …</a>
    {/if}
    {#if !pdfMode}
      <p class="muted small">Tipp: Schneide die Fotos auf das Rezept zu – Werbung, Buttons und Ränder verwirren die Erkennung.</p>
    {/if}
  {/if}
  {#if error}<div class="error-card">{error}</div>{/if}
</main>

{#if crop}
  <CropDialog
    source={crop.bitmap}
    onclose={() => {
      crop?.bitmap.close()
      crop = null
    }}
    ondone={cropped}
  />
{/if}

{#if duplicate}
  <DuplicateDialog result={duplicate} onclose={() => (duplicate = null)} />
{/if}

<style>
  .photos {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
    gap: 12px;
  }
  .photo {
    position: relative;
  }
  .img {
    display: block;
    width: 100%;
    aspect-ratio: 3 / 4;
    border-radius: 12px;
    overflow: hidden;
    background: var(--surface-variant);
  }
  .img img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .corner {
    position: absolute;
    top: 6px;
    right: 6px;
    width: 30px;
    height: 30px;
    border-radius: 15px;
    display: flex;
    align-items: center;
    justify-content: center;
    background: rgb(0 0 0 / 0.55);
    color: #fff;
  }
  .tools {
    position: absolute;
    left: 6px;
    bottom: 30px;
    display: flex;
    gap: 6px;
  }
  .tool {
    width: 36px;
    height: 36px;
    border-radius: 10px;
    display: flex;
    align-items: center;
    justify-content: center;
    background: rgb(0 0 0 / 0.55);
    color: #fff;
    font-weight: 700;
  }
  .tool.on {
    background: var(--primary);
    color: var(--on-primary);
  }
  .caption {
    margin-top: 4px;
    font-size: 0.8rem;
    text-align: center;
    color: var(--on-surface-variant);
  }
</style>
