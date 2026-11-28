import { useEffect, useState } from 'react'
import { isUnlocked, rememberPin } from './api/client'
import { device, mode } from './offline/db'
import { useLive } from './lib/hooks'
import { ActivateScreen, UnlockScreen } from './screens/Access'
import { Workday } from './screens/Workday'
import { SalesWorkday } from './screens/Sales'
import { fetchSalesDay } from './sales/sales'
import { Spinner } from './components/ui'

export function App() {
  const linked = useLive(async () => ({ device: (await device()) ?? null }))
  const [unlocked, setUnlocked] = useState(isUnlocked)

  if (!linked) {
    return (
      <div className="splash">
        <img src="/icon.svg" alt="" />
        <Spinner />
      </div>
    )
  }
  if (!linked.device) {
    return <ActivateScreen onDone={() => setUnlocked(true)} />
  }
  if (!unlocked) {
    return <UnlockScreen device={linked.device} onUnlock={() => setUnlocked(true)} />
  }
  const lock = () => {
    rememberPin(null)
    setUnlocked(false)
  }
  return <ByRole name={linked.device.driverName} onLock={lock} />
}

/**
 * A sales rep gets the sales mode and a driver the route. Which one is asked of the server on every start and kept,
 * so the app opens in the right mode without signal; until the first answer, it is the route.
 */
function ByRole({ name, onLock }: { name: string; onLock: () => void }) {
  const known = useLive(async () => ({ mode: (await mode())?.mode ?? null }))
  const [asked, setAsked] = useState(false)
  useEffect(() => {
    fetchSalesDay()
      .catch(() => null)
      .finally(() => setAsked(true))
  }, [])
  if (!known || (known.mode === null && !asked)) {
    return (
      <div className="splash">
        <img src="/icon.svg" alt="" />
        <Spinner />
      </div>
    )
  }
  return known.mode === 'sales' ? (
    <SalesWorkday repName={name} onLock={onLock} />
  ) : (
    <Workday driverName={name} onLock={onLock} />
  )
}
