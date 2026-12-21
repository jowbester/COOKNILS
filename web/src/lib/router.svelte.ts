// Einfacher Router über den URL-Anker (#/rezept/…), damit der Server keine eigenen Routen braucht.

function current(): string {
  const h = location.hash.replace(/^#/, '')
  return h.startsWith('/') ? h : '/'
}

class Router {
  path = $state(current())

  /**
   * Eigener Verlauf der Seiten. Als Web-App auf dem iPhone-Home-Bildschirm führt Safari
   * history.back() nicht immer aus – dann springt back() selbst zur vorigen Seite.
   */
  private stack: string[] = [current()]
  private backTimer: number | undefined

  constructor() {
    window.addEventListener('hashchange', () => {
      const p = current()
      window.clearTimeout(this.backTimer)
      this.backTimer = undefined
      if (this.stack.length > 1 && this.stack[this.stack.length - 2] === p) this.stack.pop()
      else if (this.stack[this.stack.length - 1] !== p) this.stack.push(p)
      this.path = p
      window.scrollTo(0, 0)
    })
  }

  /** Pfadteile, z. B. "/recipe/abc/edit" -> ["recipe", "abc", "edit"] */
  get parts(): string[] {
    return this.path.split('?')[0].split('/').filter(Boolean).map(decodeURIComponent)
  }

  get query(): URLSearchParams {
    return new URLSearchParams(this.path.split('?')[1] ?? '')
  }

  go(path: string, replace = false) {
    if (replace) {
      history.replaceState(null, '', '#' + path)
      this.stack[this.stack.length - 1] = current()
      this.path = current()
    } else {
      location.hash = path
    }
  }

  /** Zur vorigen Seite der App, sonst zu [fallback]. */
  back(fallback = '/') {
    if (this.stack.length < 2) {
      this.go(fallback, true)
      return
    }
    const target = this.stack[this.stack.length - 2]
    history.back()
    // Kommt keine Rückmeldung vom Browser, selbst hinspringen
    window.clearTimeout(this.backTimer)
    this.backTimer = window.setTimeout(() => {
      this.backTimer = undefined
      if (current() !== target) {
        this.stack.pop()
        this.go(target, true)
      }
    }, 300)
  }
}

export const router = new Router()
