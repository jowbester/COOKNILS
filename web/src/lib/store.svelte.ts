// Gemeinsamer Zustand: angemeldete Person, Rezepte, Kategorien, Wochenplan.
// Änderungen anderer kommen per Server-Sent Events und lösen ein Neuladen aus.

import { api, errorText } from './api.ts'
import { todayEpochDay } from './format.ts'
import type { Category, PlanEntry, Recipe, RecipeInput, User } from './types.ts'

type Listener = (topic: string) => void

class Store {
  user = $state<User | null>(null)
  recipes = $state<Recipe[] | null>(null)
  categories = $state<Category[]>([])
  plan = $state<PlanEntry[]>([])
  /** Entwurf aus einem Import, den die Bearbeiten-Seite übernimmt. */
  pendingDraft = $state<RecipeInput | null>(null)
  /** Tag, der im Tracking angezeigt wird (bleibt beim Wechseln zwischen Seiten erhalten). */
  trackingDay = $state(todayEpochDay())
  toast = $state<{ text: string; action?: { label: string; run: () => void } } | null>(null)

  private listeners = new Set<Listener>()
  private source: EventSource | null = null
  private toastTimer: ReturnType<typeof setTimeout> | undefined

  recipe(id: string | null | undefined): Recipe | undefined {
    return id ? this.recipes?.find((r) => r.id === id) : undefined
  }

  get plannedIds(): Set<string> {
    return new Set(this.plan.map((p) => p.recipeId).filter((x): x is string => !!x))
  }

  async loadRecipes() {
    try {
      this.recipes = await api.get<Recipe[]>('/api/recipes')
    } catch (e) {
      this.show(errorText(e))
    }
  }

  async loadCategories() {
    this.categories = await api.get<Category[]>('/api/categories').catch(() => this.categories)
  }

  async loadPlan() {
    this.plan = await api.get<PlanEntry[]>('/api/plan').catch(() => this.plan)
  }

  async loadAll() {
    await Promise.all([this.loadRecipes(), this.loadCategories(), this.loadPlan()])
  }

  /** Auf Änderungen eines Bereichs reagieren ("recipes", "plan", "shopping", "log", …). */
  subscribe(listener: Listener): () => void {
    this.listeners.add(listener)
    return () => this.listeners.delete(listener)
  }

  connect() {
    this.source?.close()
    const source = new EventSource('/api/events')
    this.source = source
    let first = true
    source.addEventListener('hello', () => {
      // Nach einem Verbindungsabbruch alles neu laden, es könnte sich etwas geändert haben
      if (!first) {
        void this.loadAll()
        this.listeners.forEach((l) => l('*'))
      }
      first = false
    })
    source.addEventListener('change', (e) => this.onChange((e as MessageEvent).data))
  }

  disconnect() {
    this.source?.close()
    this.source = null
  }

  private pending = new Set<string>()
  private flushTimer: ReturnType<typeof setTimeout> | undefined

  private onChange(topic: string) {
    // Mehrere Meldungen kurz hintereinander zusammenfassen
    this.pending.add(topic)
    clearTimeout(this.flushTimer)
    this.flushTimer = setTimeout(() => {
      const topics = [...this.pending]
      this.pending.clear()
      if (topics.includes('recipes') || topics.includes('foods')) void this.loadRecipes()
      if (topics.includes('categories')) void this.loadCategories()
      if (topics.includes('plan')) void this.loadPlan()
      topics.forEach((t) => this.listeners.forEach((l) => l(t)))
    }, 150)
  }

  show(text: string, action?: { label: string; run: () => void }) {
    this.toast = { text, action }
    clearTimeout(this.toastTimer)
    this.toastTimer = setTimeout(() => (this.toast = null), action ? 6000 : 3500)
  }

  reset() {
    this.disconnect()
    this.user = null
    this.recipes = null
    this.categories = []
    this.plan = []
    this.pendingDraft = null
    this.trackingDay = todayEpochDay()
  }
}

export const store = new Store()
