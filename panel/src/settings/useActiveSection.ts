import { useEffect, useState } from 'react'
import { SECTIONS } from './sections'

/** The section in sight, for the index: the last one whose top has passed the upper part of the screen. */
export function useActiveSection(ready: boolean): string {
  const [active, setActive] = useState(SECTIONS[0].id)
  useEffect(() => {
    if (!ready) {
      return
    }
    const update = () => {
      let current = SECTIONS[0].id
      for (const section of SECTIONS) {
        const element = document.getElementById(section.id)
        if (element && element.getBoundingClientRect().top < window.innerHeight * 0.35) {
          current = section.id
        }
      }
      setActive(current)
    }
    update()
    window.addEventListener('scroll', update, { passive: true })
    return () => window.removeEventListener('scroll', update)
  }, [ready])
  return active
}
