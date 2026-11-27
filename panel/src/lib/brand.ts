import { tr } from './i18n'

/** The platform's blue: what customers see until the organization picks its own color. */
export const DEFAULT_BRAND_COLOR = '#1a56db'

export const BRAND_PRESETS: { color: string; name: string }[] = [
  { color: '#1a56db', name: tr('Azul', 'Blue') },
  { color: '#0e7490', name: tr('Turquesa', 'Teal') },
  { color: '#0f7a3d', name: tr('Verde', 'Green') },
  { color: '#4d7c0f', name: tr('Oliva', 'Olive') },
  { color: '#b45309', name: tr('Ámbar', 'Amber') },
  { color: '#c2410c', name: tr('Naranja', 'Orange') },
  { color: '#b91c1c', name: tr('Rojo', 'Red') },
  { color: '#be185d', name: tr('Rosa', 'Pink') },
  { color: '#6d28d9', name: tr('Morado', 'Purple') },
  { color: '#1f2937', name: tr('Grafito', 'Graphite') },
]

// The color math lives in shared/: the tracking page must read the color exactly as the panel previews it
export { contrast, normalizeHex, textOn } from '@shared'
