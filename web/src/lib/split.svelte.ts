// Aufteilen einer Gesamtmenge auf mehrere Personen (Mittracken für andere).

import { api } from './api.ts'
import { inputText, parseDecimal } from './format.ts'
import { store } from './store.svelte.ts'
import type { Portion, User } from './types.ts'

export interface Person {
  id: number
  name: string
  isMe: boolean
}

let users: Promise<User[]> | null = null

/** Alle Personen auf dem Server (einmal je Sitzung geladen). */
function loadUsers(): Promise<User[]> {
  users ??= api.get<User[]>('/api/users').catch(() => {
    users = null
    return []
  })
  return users
}

/**
 * Beim Ändern der Gesamtmenge oder der Auswahl wird gleichmäßig verteilt;
 * danach lassen sich die einzelnen Mengen noch anpassen.
 */
export class Split {
  active = $state(false)
  people = $state<Person[]>([])
  selected = $state<number[]>([])
  amounts = $state<Record<number, string>>({})

  constructor() {
    const me = store.user
    if (!me) return
    this.people = [{ id: me.id, name: me.name, isMe: true }]
    this.selected = [me.id]
    void loadUsers().then((list) => {
      const others = list
        .filter((u) => u.id !== me.id)
        .sort((a, b) => a.name.localeCompare(b.name, 'de'))
        .map((u) => ({ id: u.id, name: u.name, isMe: false }))
      this.people = [{ id: me.id, name: me.name, isMe: true }, ...others]
    })
  }

  /** Nur anbieten, wenn es außer einem selbst noch jemanden gibt. */
  get available(): boolean {
    return this.people.length > 1
  }

  isSelected(id: number): boolean {
    return this.selected.includes(id)
  }

  amount(id: number): number {
    return this.isSelected(id) ? (parseDecimal(this.amounts[id]) ?? 0) : 0
  }

  toggle(id: number, total: number | null) {
    this.selected = this.isSelected(id) ? this.selected.filter((x) => x !== id) : [...this.selected, id]
    this.spread(total)
  }

  setActive(on: boolean, total: number | null) {
    this.active = on
    if (on) this.spread(total)
  }

  spread(total: number | null) {
    const next: Record<number, string> = {}
    if (total && total > 0 && this.selected.length > 0) {
      const each = total / this.selected.length
      for (const id of this.selected) next[id] = inputText(each)
    }
    this.amounts = next
  }

  get sum(): number {
    return this.selected.reduce((s, id) => s + this.amount(id), 0)
  }

  get valid(): boolean {
    return this.selected.some((id) => this.amount(id) > 0)
  }

  get own(): number {
    const me = this.people.find((p) => p.isMe)
    return me ? this.amount(me.id) : 0
  }

  get others(): Portion[] {
    return this.people.filter((p) => !p.isMe && this.amount(p.id) > 0).map((p) => ({ userId: p.id, amount: this.amount(p.id) }))
  }
}

/** Rückmeldung nach dem Tracken. */
export function trackedText(ownKcal: number, others: Portion[], suffix = ''): string {
  if (others.length === 0) return `${Math.round(ownKcal)} kcal eingetragen${suffix}`
  const count = others.length + (ownKcal > 0 ? 1 : 0)
  return `Für ${count === 1 ? 'eine Person' : `${count} Personen`} eingetragen${suffix}`
}
