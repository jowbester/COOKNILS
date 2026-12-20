<script lang="ts">
  // Vollbild-Zuschneiden: Ecken ziehen, Rahmen verschieben, um 90° drehen.
  import { toJpeg, type Crop } from './image.ts'
  import Icon from './Icon.svelte'

  let {
    source,
    maxSide = 2400,
    onclose,
    ondone,
  }: { source: ImageBitmap; maxSide?: number; onclose: () => void; ondone: (blob: Blob) => void } = $props()

  // svelte-ignore state_referenced_locally
  let bitmap = $state<ImageBitmap>(source)
  let rotated = false
  // Rahmen in Bruchteilen der Bildgröße (0..1)
  let box = $state({ x: 0.04, y: 0.04, w: 0.92, h: 0.92 })
  let img: HTMLCanvasElement
  let busy = $state(false)

  $effect(() => {
    const b = bitmap
    img.width = b.width
    img.height = b.height
    img.getContext('2d')!.drawImage(b, 0, 0)
  })

  async function rotate() {
    const c = document.createElement('canvas')
    c.width = bitmap.height
    c.height = bitmap.width
    const ctx = c.getContext('2d')!
    ctx.translate(c.width, 0)
    ctx.rotate(Math.PI / 2)
    ctx.drawImage(bitmap, 0, 0)
    const next = await createImageBitmap(c)
    if (rotated) bitmap.close()
    rotated = true
    bitmap = next
    box = { x: 1 - box.y - box.h, y: box.x, w: box.h, h: box.w }
  }

  type Mode = 'move' | 'nw' | 'ne' | 'sw' | 'se'
  let drag: { mode: Mode; startX: number; startY: number; start: typeof box; rect: DOMRect } | null = null
  const MIN = 0.08

  function down(mode: Mode, e: PointerEvent) {
    e.preventDefault()
    e.stopPropagation()
    ;(e.currentTarget as Element).setPointerCapture(e.pointerId)
    drag = { mode, startX: e.clientX, startY: e.clientY, start: { ...box }, rect: img.getBoundingClientRect() }
  }

  function move(e: PointerEvent) {
    if (!drag) return
    const dx = (e.clientX - drag.startX) / drag.rect.width
    const dy = (e.clientY - drag.startY) / drag.rect.height
    const s = drag.start
    const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v))
    if (drag.mode === 'move') {
      box = { ...s, x: clamp(s.x + dx, 0, 1 - s.w), y: clamp(s.y + dy, 0, 1 - s.h) }
      return
    }
    let { x, y, w, h } = s
    if (drag.mode === 'nw' || drag.mode === 'sw') {
      const nx = clamp(s.x + dx, 0, s.x + s.w - MIN)
      w = s.w + (s.x - nx)
      x = nx
    } else {
      w = clamp(s.w + dx, MIN, 1 - s.x)
    }
    if (drag.mode === 'nw' || drag.mode === 'ne') {
      const ny = clamp(s.y + dy, 0, s.y + s.h - MIN)
      h = s.h + (s.y - ny)
      y = ny
    } else {
      h = clamp(s.h + dy, MIN, 1 - s.y)
    }
    box = { x, y, w, h }
  }

  async function done() {
    busy = true
    try {
      const crop: Crop = {
        x: Math.round(box.x * bitmap.width),
        y: Math.round(box.y * bitmap.height),
        w: Math.round(box.w * bitmap.width),
        h: Math.round(box.h * bitmap.height),
      }
      ondone(await toJpeg(bitmap, maxSide, crop))
    } finally {
      busy = false
      if (rotated) bitmap.close()
    }
  }
</script>

<div class="crop" role="dialog" aria-label="Zuschneiden">
  <p class="hint">Ecken ziehen zum Zuschneiden, Rahmen verschieben zum Bewegen</p>
  <div class="area">
    <div class="holder">
      <canvas bind:this={img}></canvas>
      <div
        class="box"
        role="presentation"
        style:left="{box.x * 100}%"
        style:top="{box.y * 100}%"
        style:width="{box.w * 100}%"
        style:height="{box.h * 100}%"
        onpointerdown={(e) => down('move', e)}
        onpointermove={move}
        onpointerup={() => (drag = null)}
      >
        {#each ['nw', 'ne', 'sw', 'se'] as const as corner (corner)}
          <span
            class="handle {corner}"
            role="presentation"
            onpointerdown={(e) => down(corner, e)}
            onpointermove={move}
            onpointerup={() => (drag = null)}
          ></span>
        {/each}
      </div>
    </div>
  </div>
  <div class="bar">
    <button class="btn text light" onclick={onclose}>Abbrechen</button>
    <button class="icon-btn light" aria-label="Drehen" onclick={rotate}><Icon name="rotate" /></button>
    <button
      class="btn text light"
      onclick={() => (box = { x: 0, y: 0, w: 1, h: 1 })}>Ganzes Bild</button
    >
    <button class="btn filled" disabled={busy} onclick={done}><Icon name="check" size={20} /> Fertig</button>
  </div>
</div>

<style>
  .crop {
    position: fixed;
    inset: 0;
    z-index: 200;
    display: flex;
    flex-direction: column;
    background: #000;
    color: #fff;
    padding: var(--top) 0 var(--bottom);
    touch-action: none;
  }
  .hint {
    margin: 12px 16px 0;
    text-align: center;
    font-size: 0.85rem;
    opacity: 0.8;
  }
  .area {
    flex: 1;
    min-height: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 24px;
  }
  .holder {
    position: relative;
    line-height: 0;
  }
  canvas {
    display: block;
    width: auto;
    height: auto;
    max-width: calc(100vw - 48px);
    max-height: calc(100dvh - 150px - var(--top) - var(--bottom));
  }
  .box {
    position: absolute;
    border: 2px solid #fff;
    box-shadow: 0 0 0 9999px rgb(0 0 0 / 0.55);
    cursor: move;
  }
  .handle {
    position: absolute;
    width: 36px;
    height: 36px;
    margin: -18px;
  }
  .handle::after {
    content: '';
    position: absolute;
    inset: 10px;
    border-radius: 50%;
    background: #fff;
  }
  .nw {
    left: 0;
    top: 0;
    cursor: nwse-resize;
  }
  .ne {
    right: 0;
    top: 0;
    cursor: nesw-resize;
  }
  .sw {
    left: 0;
    bottom: 0;
    cursor: nesw-resize;
  }
  .se {
    right: 0;
    bottom: 0;
    cursor: nwse-resize;
  }
  .bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding: 12px 16px;
  }
  .light {
    color: #fff;
  }
</style>
