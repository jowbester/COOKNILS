<script lang="ts">
  // Barcode einer Packung lesen: live über die Kamera, sonst über ein Foto.
  import { readProductBarcode } from './barcode.ts'
  import Icon from './Icon.svelte'
  import { prepareImage } from './image.ts'

  let {
    onclose,
    oncode,
    confirmLabel = 'Suchen',
  }: { onclose: () => void; oncode: (code: string) => void; confirmLabel?: string } = $props()

  let video = $state<HTMLVideoElement>()
  let fileInput = $state<HTMLInputElement>()
  let live = $state(!!navigator.mediaDevices?.getUserMedia && window.isSecureContext)
  let status = $state('Kamera wird gestartet …')
  let manual = $state('')
  let dialog = $state<HTMLDialogElement>()

  $effect(() => {
    dialog?.showModal()
  })

  $effect(() => {
    if (!live) return
    let stream: MediaStream | null = null
    let stopped = false
    let timer: ReturnType<typeof setTimeout> | undefined
    const canvas = document.createElement('canvas')
    const ctx = canvas.getContext('2d', { willReadFrequently: true })!

    async function scan() {
      if (stopped) return
      if (video!.readyState >= 2 && video!.videoWidth) {
        // Mittelstreifen auswerten – geht schneller und ignoriert den Rand
        const w = video!.videoWidth
        const h = video!.videoHeight
        const ch = Math.round(h * 0.5)
        canvas.width = w
        canvas.height = ch
        ctx.drawImage(video!, 0, (h - ch) / 2, w, ch, 0, 0, w, ch)
        try {
          const code = await readProductBarcode(ctx.getImageData(0, 0, w, ch))
          if (code && !stopped) {
            stopped = true
            navigator.vibrate?.(60)
            oncode(code)
            return
          }
        } catch {
          // einzelner Fehlversuch
        }
      }
      timer = setTimeout(scan, 120)
    }

    navigator.mediaDevices
      .getUserMedia({ video: { facingMode: 'environment', width: { ideal: 1280 }, height: { ideal: 720 } }, audio: false })
      .then(async (s) => {
        if (stopped) {
          s.getTracks().forEach((t) => t.stop())
          return
        }
        stream = s
        video!.srcObject = s
        await video!.play()
        status = 'Barcode in den Rahmen halten'
        void scan()
      })
      .catch(() => {
        live = false
      })

    return () => {
      stopped = true
      clearTimeout(timer)
      stream?.getTracks().forEach((t) => t.stop())
    }
  })

  async function fromPhoto(e: Event) {
    const file = (e.target as HTMLInputElement).files?.[0]
    ;(e.target as HTMLInputElement).value = ''
    if (!file) return
    status = 'Barcode wird gesucht …'
    try {
      const code = await readProductBarcode(await prepareImage(file, 2000), true)
      if (code) oncode(code)
      else status = 'Kein Barcode erkannt – nochmal versuchen oder Nummer eintippen'
    } catch {
      status = 'Das Foto konnte nicht gelesen werden'
    }
  }

  function submitManual() {
    const code = manual.replace(/\D/g, '')
    if (code.length >= 8) oncode(code)
  }
</script>

<!-- Eigenes <dialog>, damit der Scanner auch über anderen Dialogen (z. B. dem Lebensmittel-Editor) liegt -->
<dialog
  bind:this={dialog}
  class="scanner"
  aria-label="Barcode scannen"
  oncancel={(e) => {
    e.preventDefault()
    onclose()
  }}
>
  <header class="row">
    <button class="icon-btn light" aria-label="Schließen" onclick={onclose}><Icon name="close" /></button>
    <span class="grow">Barcode scannen</span>
  </header>
  {#if live}
    <div class="view">
      <!-- svelte-ignore a11y_media_has_caption -->
      <video bind:this={video} playsinline muted></video>
      <div class="frame"></div>
    </div>
  {:else}
    <div class="view photo">
      <p>Fotografiere den Barcode der Packung – möglichst nah und scharf.</p>
      <button class="btn filled" onclick={() => fileInput?.click()}><Icon name="camera" size={20} /> Foto aufnehmen</button>
      <input bind:this={fileInput} class="hidden-input" type="file" accept="image/*" capture="environment" onchange={fromPhoto} />
    </div>
  {/if}
  <p class="status">{live ? status : status === 'Kamera wird gestartet …' ? '' : status}</p>
  <form
    class="row manual"
    onsubmit={(e) => {
      e.preventDefault()
      submitManual()
    }}
  >
    <input type="text" inputmode="numeric" placeholder="Nummer eintippen" bind:value={manual} />
    <button class="btn tonal" type="submit" disabled={manual.replace(/\D/g, '').length < 8}>{confirmLabel}</button>
  </form>
</dialog>

<style>
  .scanner {
    position: fixed;
    inset: 0;
    z-index: 200;
    width: 100%;
    height: 100%;
    max-width: none;
    max-height: none;
    margin: 0;
    border: none;
    display: flex;
    flex-direction: column;
    background: #000;
    color: #fff;
    padding: var(--top) 0 var(--bottom);
  }
  header {
    padding: 8px;
  }
  .light {
    color: #fff;
  }
  .view {
    position: relative;
    flex: 1;
    min-height: 0;
    display: flex;
    align-items: center;
    justify-content: center;
  }
  video {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .frame {
    position: absolute;
    left: 10%;
    right: 10%;
    top: 35%;
    bottom: 35%;
    border: 3px solid rgb(255 255 255 / 0.85);
    border-radius: 12px;
    box-shadow: 0 0 0 9999px rgb(0 0 0 / 0.35);
  }
  .photo {
    flex-direction: column;
    gap: 16px;
    padding: 24px;
    text-align: center;
  }
  .status {
    min-height: 1.4em;
    margin: 12px 16px;
    text-align: center;
  }
  .manual {
    padding: 0 16px 16px;
  }
  .manual input {
    background: #222;
    color: #fff;
    border-color: #555;
  }
</style>
