// Bilder im Browser vorbereiten: richtig gedreht (EXIF), verkleinert und als JPEG.
// So kommen auch HEIC-Fotos vom iPhone beim Server als normales JPEG an.

export async function loadBitmap(file: Blob): Promise<ImageBitmap> {
  try {
    return await createImageBitmap(file, { imageOrientation: 'from-image' })
  } catch {
    // Ältere Browser: über ein <img> laden
    const url = URL.createObjectURL(file)
    try {
      const img = new Image()
      img.src = url
      await img.decode()
      return await createImageBitmap(img)
    } finally {
      URL.revokeObjectURL(url)
    }
  }
}

export interface Crop { x: number; y: number; w: number; h: number }

/** Zeichnet (einen Ausschnitt von) [source] verkleinert auf [maxSide] und gibt ein JPEG zurück. */
export async function toJpeg(source: ImageBitmap, maxSide: number, crop?: Crop, quality = 0.88): Promise<Blob> {
  const c = crop ?? { x: 0, y: 0, w: source.width, h: source.height }
  const scale = Math.min(1, maxSide / Math.max(c.w, c.h))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round(c.w * scale))
  canvas.height = Math.max(1, Math.round(c.h * scale))
  const ctx = canvas.getContext('2d')!
  ctx.fillStyle = '#fff'
  ctx.fillRect(0, 0, canvas.width, canvas.height)
  ctx.imageSmoothingQuality = 'high'
  ctx.drawImage(source, c.x, c.y, c.w, c.h, 0, 0, canvas.width, canvas.height)
  return await new Promise<Blob>((resolve, reject) =>
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('Bild konnte nicht umgewandelt werden'))), 'image/jpeg', quality),
  )
}

/** Datei -> verkleinertes JPEG (für Rezeptbilder 1600 px, für Texterkennung 2400 px). */
export async function prepareImage(file: Blob, maxSide = 1600): Promise<Blob> {
  const bmp = await loadBitmap(file)
  try {
    return await toJpeg(bmp, maxSide)
  } finally {
    bmp.close()
  }
}
