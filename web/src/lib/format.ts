// Zahlen, Mengen und Daten – entspricht der Logik in core/…/domain (Ingredients.kt, Nutrition.kt).

import type { Nutrition, NutritionExtra } from './types.ts'

// ---- Zahlen ----

/** Deutsch formatiert: 12,5 / 1234 */
export function formatNumber(value: number, decimals = 0): string {
  if (decimals === 0) return String(Math.round(value))
  const f = 10 ** decimals
  const r = Math.round(value * f) / f
  return Number.isInteger(r) ? String(r) : String(r).replace('.', ',')
}

/** "12,5", "12.5", " 7 " -> Zahl; sonst null */
export function parseDecimal(text: string | null | undefined): number | null {
  const t = (text ?? '').trim().replace(',', '.')
  if (!t) return null
  const n = Number(t)
  return Number.isFinite(n) ? n : null
}

export function inputText(v: number | null | undefined): string {
  return v == null ? '' : formatNumber(v, 1)
}

export const kcalText = (v: number) => `${formatNumber(v)} kcal`
export const gramText = (v: number) => `${formatNumber(v, v < 10 ? 1 : 0)} g`
export const nutritionLine = (n: Nutrition) =>
  `${kcalText(n.kcal)} · E ${gramText(n.protein)} · KH ${gramText(n.carbs)} · F ${gramText(n.fat)}`

export function scaleNutrition(n: Nutrition, f: number): Nutrition {
  return { kcal: n.kcal * f, protein: n.protein * f, carbs: n.carbs * f, fat: n.fat * f }
}

export function per100(n: Nutrition, grams: number): Nutrition {
  return scaleNutrition(n, grams / 100)
}

// ---- Weitere Nährwerte, Nutri-Score, NOVA ----

export function scaleExtra(x: NutritionExtra | null | undefined, f: number): NutritionExtra | null {
  if (!x) return null
  const s = (v: number | null | undefined) => (v == null ? null : v * f)
  return {
    saturatedFat: s(x.saturatedFat),
    monounsaturatedFat: s(x.monounsaturatedFat),
    polyunsaturatedFat: s(x.polyunsaturatedFat),
    sugar: s(x.sugar),
    fiber: s(x.fiber),
    salt: s(x.salt),
  }
}

/** Ungesättigte Fettsäuren; estimated = aus Fett minus gesättigt berechnet. */
export function unsaturatedFat(x: NutritionExtra | null | undefined, fat: number): { value: number; estimated: boolean } | null {
  if (!x) return null
  if (x.monounsaturatedFat != null && x.polyunsaturatedFat != null)
    return { value: x.monounsaturatedFat + x.polyunsaturatedFat, estimated: false }
  if (x.saturatedFat != null && fat >= x.saturatedFat) return { value: fat - x.saturatedFat, estimated: true }
  return null
}

export function hasExtra(x: NutritionExtra | null | undefined): x is NutritionExtra {
  return !!x && Object.values(x).some((v) => v != null)
}

export const NOVA_LABELS: Record<number, string> = {
  1: 'Unverarbeitet oder minimal verarbeitet',
  2: 'Verarbeitete Küchenzutat',
  3: 'Verarbeitetes Lebensmittel',
  4: 'Hochverarbeitetes Lebensmittel',
}

export const LEVEL_LABELS: Record<string, string> = { low: 'niedrig', moderate: 'mittel', high: 'hoch' }

// ---- Zutaten ----

export interface Ingredient {
  raw: string
  prefix: string
  amount: number | null
  amountMax: number | null
  unit: string
  name: string
  isHeader: boolean
}

const fractionChars: Record<string, number> = {
  '½': 0.5, '¼': 0.25, '¾': 0.75, '⅓': 1 / 3, '⅔': 2 / 3,
  '⅛': 0.125, '⅜': 0.375, '⅝': 0.625, '⅞': 0.875, '⅕': 0.2, '⅙': 1 / 6,
}
const prefixes = ['ca.', 'ca', 'circa', 'etwa', 'ungefähr', 'je']
const units = new Set([
  'g', 'gr', 'gramm', 'kg', 'kilo', 'mg', 'ml', 'l', 'liter', 'cl', 'dl',
  'el', 'tl', 'esslöffel', 'teelöffel', 'msp', 'messerspitze', 'messerspitzen',
  'prise', 'prisen', 'pck', 'päckchen', 'pkt', 'packung', 'packungen', 'pack',
  'dose', 'dosen', 'tasse', 'tassen', 'becher', 'bund', 'bunde', 'stück', 'stk', 'st',
  'scheibe', 'scheiben', 'zehe', 'zehen', 'glas', 'gläser', 'würfel',
  'blatt', 'blätter', 'zweig', 'zweige', 'handvoll', 'schuss', 'spritzer', 'tropfen',
  'kugel', 'kugeln', 'stange', 'stangen', 'knolle', 'knollen', 'kopf', 'köpfe',
  'beutel', 'flasche', 'flaschen', 'rolle', 'rollen', 'tafel', 'tafeln', 'netz',
  'cup', 'cups', 'tbsp', 'tsp', 'oz', 'lb', 'lbs', 'pfund', 'kl', 'gr.',
])
const gluedUnit = /^(kg|g|mg|ml|cl|dl|l)\b/i
const isDigit = (c: string | undefined) => c !== undefined && c >= '0' && c <= '9'

/** Liest ab [start] eine Zahl ("2", "1,5", "1/2", "½", "1 ½", "1 1/2"); gibt Wert und Endposition zurück. */
function parseNumber(s: string, start: number): [number, number] | null {
  let i = start
  while (i < s.length && s[i] === ' ') i++
  if (i >= s.length) return null
  if (fractionChars[s[i]] !== undefined) return [fractionChars[s[i]], i + 1]
  if (!isDigit(s[i])) return null

  const intStart = i
  while (i < s.length && isDigit(s[i])) i++
  const intPart = s.substring(intStart, i)

  if (i + 1 < s.length && (s[i] === ',' || s[i] === '.') && isDigit(s[i + 1])) {
    const decStart = i + 1
    i = decStart
    while (i < s.length && isDigit(s[i])) i++
    return [Number(`${intPart}.${s.substring(decStart, i)}`), i]
  }
  const slash = /^\s*\/\s*(\d+)/.exec(s.substring(i))
  if (slash) {
    const denom = Number(slash[1])
    if (denom !== 0) return [Number(intPart) / denom, i + slash[0].length]
  }
  const whole = Number(intPart)
  let j = i
  while (j < s.length && s[j] === ' ') j++
  if (j < s.length && fractionChars[s[j]] !== undefined) return [whole + fractionChars[s[j]], j + 1]
  const mixed = /^ +(\d+)\s*\/\s*(\d+)/.exec(s.substring(i))
  if (mixed) {
    const num = Number(mixed[1])
    const den = Number(mixed[2])
    if (den !== 0 && num < den) return [whole + num / den, i + mixed[0].length]
  }
  return [whole, i]
}

export function parseIngredient(line: string): Ingredient {
  const raw = line.trim()
  const base: Ingredient = { raw, prefix: '', amount: null, amountMax: null, unit: '', name: raw, isHeader: false }
  let s = raw.replace(/^[•\-*–·○▪ \t]+/, '')
  if (!s) return base
  if (s.endsWith(':') && !isDigit(s[0]) && fractionChars[s[0]] === undefined) {
    return { ...base, name: s.slice(0, -1), isHeader: true }
  }
  let prefix = ''
  for (const p of prefixes) {
    if (s.toLowerCase().startsWith(p + ' ')) {
      prefix = s.substring(0, p.length)
      s = s.substring(p.length).trimStart()
      break
    }
  }
  const first = parseNumber(s, 0)
  if (!first) return { ...base, name: s }
  const amount = first[0]
  let pos = first[1]
  let amountMax: number | null = null
  const range = /^\s*(-|–|bis)\s*/.exec(s.substring(pos))
  if (range) {
    const second = parseNumber(s, pos + range[0].length)
    if (second) {
      amountMax = second[0]
      pos = second[1]
    }
  }
  let rest = s.substring(pos)
  let unit = ''
  const glued = gluedUnit.exec(rest)
  if (glued) {
    unit = glued[0]
    rest = rest.substring(glued[0].length)
  } else {
    const trimmed = rest.trimStart()
    const word = /^[^\s,]*/.exec(trimmed)?.[0] ?? ''
    const key = word.toLowerCase().replace(/\.$/, '')
    if (word && units.has(key)) {
      unit = word
      rest = trimmed.substring(word.length)
    }
  }
  const name = rest.trim().replace(/^,/, '').trim()
  return { raw, prefix, amount, amountMax, unit, name, isHeader: false }
}

const niceFractions: [number, string][] = [
  [0, ''], [0.25, '¼'], [1 / 3, '⅓'], [0.5, '½'], [2 / 3, '⅔'], [0.75, '¾'], [1, ''],
]
const metricUnits = new Set(['g', 'gr', 'gramm', 'ml', 'mg', 'kg', 'l', 'liter', 'cl', 'dl'])

function trimDecimal(value: number, decimals: number): string {
  const factor = decimals === 1 ? 10 : 100
  const r = Math.round(value * factor) / factor
  return (Number.isInteger(r) ? String(r) : String(r)).replace('.', ',')
}

/** Schöne Darstellung einer Menge: 1,5 -> "1 ½", 333,3 g -> "335". */
export function formatAmount(value: number, unit = ''): string {
  if (value <= 0) return '0'
  const u = unit.toLowerCase().replace(/\.$/, '')
  if (u === 'g' || u === 'gr' || u === 'gramm' || u === 'ml' || u === 'mg') {
    const rounded = value >= 50 ? Math.round(value / 5) * 5 : Math.max(1, Math.round(value))
    return String(rounded)
  }
  if (metricUnits.has(u)) return trimDecimal(value, 2)
  const whole = Math.floor(value)
  const frac = value - whole
  for (const [f, sym] of niceFractions) {
    if (Math.abs(frac - f) < 0.04) {
      const w = f === 1 ? whole + 1 : whole
      if (!sym) return String(w)
      return w === 0 ? sym : `${w} ${sym}`
    }
  }
  return trimDecimal(value, 1)
}

/** Zutatenzeile für einen Umrechnungsfaktor. */
export function formatIngredient(ing: Ingredient, factor: number): string {
  if (ing.isHeader) return ing.raw.trim()
  if (ing.amount == null || Math.abs(factor - 1) < 1e-9) return ing.raw.trim()
  return [quantityText(ing, factor), ing.name].filter((s) => s).join(' ')
}

/** Nur Menge + Einheit (für die zweispaltige Darstellung). */
export function quantityText(ing: Ingredient, factor: number): string {
  if (ing.isHeader || ing.amount == null) return ''
  let s = ing.prefix ? ing.prefix + ' ' : ''
  s += formatAmount(ing.amount * factor, ing.unit)
  if (ing.amountMax != null) s += '–' + formatAmount(ing.amountMax * factor, ing.unit)
  if (ing.unit) s += ' ' + ing.unit
  return s
}

// ---- Tage (wie LocalDate.toEpochDay) ----

export function todayEpochDay(): number {
  const d = new Date()
  return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86_400_000)
}

export function epochDayToDate(day: number): Date {
  const d = new Date(day * 86_400_000)
  return new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate())
}

export function dateToEpochDay(d: Date): number {
  return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86_400_000)
}

const weekday = new Intl.DateTimeFormat('de-DE', { weekday: 'short', day: 'numeric', month: 'long' })

export function dayLabel(day: number): string {
  const today = todayEpochDay()
  if (day === today) return 'Heute'
  if (day === today - 1) return 'Gestern'
  if (day === today + 1) return 'Morgen'
  return weekday.format(epochDayToDate(day))
}

// ---- Quellen ----

const domainLike = /^(www\.)?[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}(\/\S*)?$/i

/** Ist die Quelle ein Weblink (und nicht z. B. "Omas Backbuch S. 12")? */
export function isWebUrl(source: string | null | undefined): boolean {
  const s = (source ?? '').trim()
  if (!s || s.includes(' ')) return false
  return /^https?:\/\//i.test(s) || domainLike.test(s)
}

export function webUrl(source: string): string {
  return /^http/i.test(source) ? source.trim() : 'https://' + source.trim()
}

/** Name der Quelle für Filter/Anzeige: Webseite ("chefkoch.de") oder Buchtitel ohne Seitenangabe. */
export function sourceName(source: string | null | undefined): string {
  const s = (source ?? '').trim()
  if (!s) return ''
  if (isWebUrl(s)) {
    const host = /^(?:https?:\/\/)?([^/?#]+)/i.exec(s)?.[1]
    if (!host) return s
    return host.toLowerCase().replace(/^www\./, '').replace(/^m\./, '')
  }
  const cleaned = s
    .replace(/[,;:(]?\s*(s\.|seite|page|p\.)\s*\d+.*$/i, '')
    .trim()
    .replace(/[,;\-–]+$/, '')
    .trim()
  return cleaned || s
}

/** Alle Links aus einem Text. */
export function extractLinks(text: string): string[] {
  const found = text.match(/https?:\/\/[^\s"'<>]+/gi) ?? []
  return [...new Set(found.map((u) => u.replace(/[.,)\]]+$/, '')))]
}

/** Erster Link aus einem Text oder eine nackte Domain. */
export function extractLink(text: string): string | null {
  const all = extractLinks(text)
  if (all.length) return all[0]
  const t = text.trim()
  return /^(www\.)?[a-z0-9-]+(\.[a-z0-9-]+)+(\/\S*)?$/i.test(t) ? t : null
}

// ---- Rezeptanzeige ----

/** "pro Portion" bzw. "pro Stück" */
export function perLabel(servingsLabel: string): string {
  const l = servingsLabel.trim()
  if (!l || /^(portion|person)/i.test(l)) return 'pro Portion'
  return `pro ${l}`
}

/** Zwischenüberschrift in den Schritten ("Für den Teig:") */
export const isStepHeader = (s: string) => s.endsWith(':') && s.length < 60

/** Nummern der Schritte; Zwischenüberschriften bekommen 0. */
export function stepNumbers(steps: string[]): number[] {
  let n = 0
  return steps.map((s) => (isStepHeader(s) ? 0 : ++n))
}

/** Schritte: durch Leerzeilen getrennt; ohne Leerzeilen ist jede Zeile ein Schritt. */
export function splitSteps(text: string): string[] {
  const t = text.replace(/\r\n/g, '\n').trim()
  if (!t) return []
  const parts = /\n\s*\n/.test(t) ? t.split(/\n\s*\n/).map((p) => p.replace(/\n/g, ' ')) : t.split('\n')
  return parts.map((p) => p.trim()).filter(Boolean)
}

/** "Haferflocken (Kölln)" */
export const foodName = (f: { name: string; brand: string }) => (f.brand.trim() ? `${f.name} (${f.brand})` : f.name)

export const per100Of = (f: { kcal100: number; protein100: number; carbs100: number; fat100: number }): Nutrition => ({
  kcal: f.kcal100,
  protein: f.protein100,
  carbs: f.carbs100,
  fat: f.fat100,
})

/** Gramm-Ziele aus kcal und Prozentanteilen (Eiweiß/KH 4 kcal, Fett 9 kcal je g). */
export function goalGrams(g: { kcal: number; proteinPct: number; carbsPct: number; fatPct: number }) {
  return {
    protein: (g.kcal * g.proteinPct) / 100 / 4,
    carbs: (g.kcal * g.carbsPct) / 100 / 4,
    fat: (g.kcal * g.fatPct) / 100 / 9,
  }
}

export function sumNutrition(list: Nutrition[]): Nutrition {
  return list.reduce((a, n) => ({ kcal: a.kcal + n.kcal, protein: a.protein + n.protein, carbs: a.carbs + n.carbs, fat: a.fat + n.fat }), {
    kcal: 0,
    protein: 0,
    carbs: 0,
    fat: 0,
  })
}
