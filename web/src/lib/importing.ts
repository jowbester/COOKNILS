// Nach einem Import: Entwurf an die Bearbeiten-Seite übergeben.
import { api } from './api.ts'
import { router } from './router.svelte.ts'
import { store } from './store.svelte.ts'
import type { AiSettings, RecipeInput } from './types.ts'

export function openDraft(draft: RecipeInput) {
  store.pendingDraft = draft
  router.go('/new', true)
}

/** Ist für die angemeldete Person ein KI-Schlüssel hinterlegt? */
export async function hasAiKey(): Promise<boolean> {
  try {
    return (await api.get<AiSettings>('/api/settings/ai')).hasKey
  } catch {
    return false
  }
}
