// Barcodes lesen mit zxing-wasm; die WASM-Datei liegt mit im Build (kein Internet nötig).
import wasmUrl from 'zxing-wasm/reader/zxing_reader.wasm?url'
import { prepareZXingModule, readBarcodes } from 'zxing-wasm/reader'

let prepared = false

function prepare() {
  if (prepared) return
  prepared = true
  prepareZXingModule({
    overrides: {
      locateFile: (path: string, prefix: string) => (path.endsWith('.wasm') ? wasmUrl : prefix + path),
    },
  })
}

const formats = ['EAN13', 'EAN8', 'UPCA', 'UPCE'] as const

/** Liefert den ersten erkannten Produkt-Barcode oder null. */
export async function readProductBarcode(input: Blob | ImageData, tryHarder = false): Promise<string | null> {
  prepare()
  const results = await readBarcodes(input, { formats: [...formats], tryHarder, maxNumberOfSymbols: 1 })
  const text = results.find((r) => r.isValid)?.text ?? ''
  return /^\d{8,14}$/.test(text) ? text : null
}
