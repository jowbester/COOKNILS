// Teilen: auf dem iPhone über das Teilen-Menü, sonst Zwischenablage.

export async function shareText(title: string, text: string): Promise<'shared' | 'copied' | 'cancelled'> {
  if (navigator.share) {
    try {
      await navigator.share({ title, text })
      return 'shared'
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return 'cancelled'
    }
  }
  await copyText(text)
  return 'copied'
}

export async function copyText(text: string) {
  try {
    await navigator.clipboard.writeText(text)
  } catch {
    // Fallback für Seiten ohne Clipboard-API (z. B. ohne HTTPS)
    const area = document.createElement('textarea')
    area.value = text
    document.body.appendChild(area)
    area.select()
    document.execCommand('copy')
    area.remove()
  }
}

/** Offizieller Bring-Import: Bring liest das Rezept selbst von der Webseite und rechnet um. */
export function bringUrl(recipeUrl: string, baseServings: number, wantedServings: number): string {
  const u = new URL('https://api.getbring.com/rest/bringrecipes/deeplink')
  u.searchParams.set('url', recipeUrl)
  u.searchParams.set('source', 'web')
  u.searchParams.set('baseQuantity', String(baseServings))
  u.searchParams.set('requestedQuantity', String(wantedServings))
  return u.toString()
}

/** Rezept als Text (wie in der Android-App). */
export function recipeText(
  r: { title: string; servingsLabel: string; steps: string[]; sourceUrl?: string | null },
  ingredients: string[],
  servings: number,
  isWeb: boolean,
): string {
  const lines = [r.title, '', `Zutaten für ${servings} ${r.servingsLabel}:`, ...ingredients.map((i) => `• ${i}`)]
  if (r.steps.length) lines.push('', 'Zubereitung:', ...r.steps.map((s, i) => `${i + 1}. ${s}`))
  if (r.sourceUrl) lines.push('', isWeb ? r.sourceUrl : `Quelle: ${r.sourceUrl}`)
  return lines.join('\n')
}
