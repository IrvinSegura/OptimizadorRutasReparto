/**
 * The panel's language. Each text is written in both languages where it is used, `tr('Guardar', 'Save')`, so a
 * screen never shows a missing key and the Spanish stays the source. The language is read once at start: changing it
 * reloads the page, which keeps labels built at module load (enums, navigation) in step.
 */

export type Language = 'es' | 'en'

export const LANGUAGES: { value: Language; label: string }[] = [
  { value: 'es', label: 'Español' },
  { value: 'en', label: 'English' },
]

const STORAGE_KEY = 'routeplanner.language'

function initial(): Language {
  try {
    const saved = localStorage.getItem(STORAGE_KEY)
    if (saved === 'es' || saved === 'en') {
      return saved
    }
  } catch {
    // Storage blocked: Spanish, the panel's own language
  }
  return 'es'
}

export const language: Language = initial()

/** The locale dates, numbers and money are written in. */
export const locale = language === 'en' ? 'en-US' : 'es-MX'

if (typeof document !== 'undefined') {
  document.documentElement.lang = language
  // index.html names the tab in Spanish
  if (language === 'en') {
    document.title = 'Route planner'
  }
}

/** The text in the panel's language. */
export function tr(es: string, en: string): string {
  return language === 'en' ? en : es
}

/** Saves the choice and reloads, so every screen and label switches at once. */
export function setLanguage(next: Language) {
  if (next === language) {
    return
  }
  try {
    localStorage.setItem(STORAGE_KEY, next)
  } catch {
    // Without storage the choice lasts until the reload only
  }
  window.location.reload()
}
