import '@fontsource-variable/inter'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { pageFromPath } from './api'
import { App } from './App'
import { StorePage } from './Store'
import './styles.css'

const page = pageFromPath(window.location.pathname)

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    {page?.kind === 'store' ? <StorePage token={page.token} /> : <App link={page?.kind === 'track' ? page.link : null} />}
  </StrictMode>,
)
