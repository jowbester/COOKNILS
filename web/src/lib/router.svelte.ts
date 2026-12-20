// Einfacher Router über den URL-Anker (#/rezept/…), damit der Server keine eigenen Routen braucht.

function current(): string {
  const h = location.hash.replace(/^#/, '')
  return h.startsWith('/') ? h : '/'
}

class Router {
  path = $state(current())

  constructor() {
    window.addEventListener('hashchange', () => {
      this.path = current()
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
      this.path = current()
    } else {
      location.hash = path
    }
  }

  back(fallback = '/') {
    if (history.length > 1) history.back()
    else this.go(fallback, true)
  }
}

export const router = new Router()
