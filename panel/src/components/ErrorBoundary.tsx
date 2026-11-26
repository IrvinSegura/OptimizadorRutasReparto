import { RefreshCw, TriangleAlert } from 'lucide-react'
import { Component, type ErrorInfo, type ReactNode } from 'react'
import { EmptyState } from './ui'
import { tr } from '../lib/i18n'

/**
 * Keeps a crash in one screen from blanking the whole panel. The most common one is a screen that failed to load
 * after a new version was deployed; reloading fetches the new files.
 */
export class ErrorBoundary extends Component<{ children: ReactNode }, { error: Error | null }> {
  state: { error: Error | null } = { error: null }

  static getDerivedStateFromError(error: Error) {
    return { error }
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error(error, info.componentStack)
  }

  render() {
    if (!this.state.error) {
      return this.props.children
    }
    return (
      <div className="card" role="alert">
        <EmptyState
          icon={TriangleAlert}
          title={tr('Esta pantalla no se pudo mostrar', 'This screen could not be shown')}
          action={
            <button type="button" onClick={() => window.location.reload()}>
              <RefreshCw />
              {tr('Recargar', 'Reload')}
            </button>
          }
        >
          {this.state.error.message}
        </EmptyState>
      </div>
    )
  }
}
