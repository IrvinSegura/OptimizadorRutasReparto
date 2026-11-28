import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { registerSW } from 'virtual:pwa-register'
import { App } from './App'
import { isNative } from './device/native'
import '@fontsource-variable/inter'
import './styles.css'

// The app shell is cached by the service worker so it opens without signal; a new version installs itself. The
// installed Android app carries its screens inside and updates with the app, so it needs none
if (!isNative) {
  registerSW({ immediate: true })
}

// Ask the browser not to evict the outbox when the phone runs low on space
void navigator.storage?.persist?.()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
