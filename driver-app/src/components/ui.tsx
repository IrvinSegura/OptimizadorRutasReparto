import { AlertCircle, Camera, Check, ChevronLeft, Eraser, X } from 'lucide-react'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { STOP_STATUS, STOP_TONE } from '../lib/format'
import { canvasBlob, compressPhoto } from '../device/images'
import { discardFile, saveFile } from '../offline/sync'
import type { StopStatus } from '../api/types'

/**
 * A screen below the route: back, title and what it is about. Forms read best narrow; the stop detail uses the width.
 */
export function Screen({
  title,
  subtitle,
  onBack,
  backLabel = 'Regresar',
  width = 'narrow',
  children,
}: {
  title: ReactNode
  subtitle?: ReactNode
  onBack?: () => void
  backLabel?: string
  width?: 'narrow' | 'wide'
  children: ReactNode
}) {
  return (
    <section className={`screen screen-${width}`}>
      <div className="screen-title">
        {onBack && (
          <button className="back-button" onClick={onBack} aria-label="Regresar">
            <ChevronLeft />
            <span className="back-label">{backLabel}</span>
          </button>
        )}
        <div className="grow">
          <h1>{title}</h1>
          {subtitle && <p className="screen-subtitle">{subtitle}</p>}
        </div>
      </div>
      {children}
    </section>
  )
}

/** A form's main button, kept in reach at the bottom of the phone while the driver scrolls. */
export function SubmitBar({ children }: { children: ReactNode }) {
  return <div className="submit-bar">{children}</div>
}

export function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: string }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
      {hint && <small>{hint}</small>}
    </label>
  )
}

export function ErrorText({ children }: { children: ReactNode }) {
  return (
    <p className="error" role="alert">
      <AlertCircle />
      <span>{children}</span>
    </p>
  )
}

export function StatusBadge({ status }: { status: StopStatus }) {
  const tone = STOP_TONE[status]
  return <span className={`badge${tone === 'neutral' ? '' : ` badge-${tone}`}`}>{STOP_STATUS[status]}</span>
}

/**
 * One choice among a few, as big buttons a thumb can hit: easier than a dropdown in a moving cab.
 */
export function Choices<T extends string>({
  options,
  value,
  onChange,
  columns = 2,
  label,
}: {
  options: Record<T, string>
  value: T
  onChange: (value: T) => void
  columns?: 1 | 2
  label: string
}) {
  return (
    <div className={`choices cols-${columns}`} role="radiogroup" aria-label={label}>
      {(Object.keys(options) as T[]).map((key) => (
        <button
          key={key}
          type="button"
          role="radio"
          aria-checked={value === key}
          className={value === key ? 'selected' : ''}
          onClick={() => onChange(key)}
        >
          <span className="choice-dot" aria-hidden>
            {value === key && <Check />}
          </span>
          {options[key]}
        </button>
      ))}
    </div>
  )
}

export function Spinner() {
  return <span className="spinner" aria-hidden />
}

/**
 * Takes photos with the camera, shrinks them and keeps them on the phone; the ids go with the action.
 */
export function PhotoPicker({
  ids,
  onChange,
  label,
}: {
  ids: string[]
  onChange: (ids: string[]) => void
  label: string
}) {
  const [previews, setPreviews] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const input = useRef<HTMLInputElement>(null)
  // Every preview made, released only when the picker goes away: the thumbnails on screen keep using theirs
  const made = useRef<string[]>([])

  useEffect(() => () => made.current.forEach(URL.revokeObjectURL), [])

  const add = async (files: FileList | null) => {
    if (!files?.length) {
      return
    }
    setBusy(true)
    setError(null)
    const added: string[] = []
    const urls: Record<string, string> = {}
    try {
      for (const file of Array.from(files)) {
        const blob = await compressPhoto(file)
        const id = await saveFile(blob)
        added.push(id)
        urls[id] = URL.createObjectURL(blob)
        made.current.push(urls[id])
      }
    } catch {
      // A format the phone cannot draw (HEIC on some browsers) or a full storage: the photos taken so far stay
      setError('No se pudo guardar la foto. Intenta de nuevo o tómala con la cámara de la app.')
    } finally {
      if (added.length > 0) {
        setPreviews((current) => ({ ...current, ...urls }))
        onChange([...ids, ...added])
      }
      setBusy(false)
      if (input.current) {
        input.current.value = ''
      }
    }
  }

  return (
    <div className="field">
      <span>{label}</span>
      <div className="photos">
        {ids.map((id) => (
          <button
            key={id}
            type="button"
            className="photo"
            aria-label="Quitar foto"
            onClick={() => {
              onChange(ids.filter((other) => other !== id))
              // Not used by any action yet: nothing will ever send it
              void discardFile(id)
            }}
          >
            {previews[id] ? <img src={previews[id]} alt="Foto tomada" /> : 'Foto'}
            <span className="remove">
              <X />
            </span>
          </button>
        ))}
        <button type="button" className="photo add" disabled={busy} onClick={() => input.current?.click()}>
          {busy ? <Spinner /> : <Camera />}
          {busy ? 'Guardando' : 'Tomar foto'}
        </button>
      </div>
      <input
        ref={input}
        type="file"
        accept="image/*"
        capture="environment"
        hidden
        onChange={(event) => void add(event.target.files)}
      />
      {error && <ErrorText>{error}</ErrorText>}
    </div>
  )
}

/**
 * Whoever receives signs with a finger; the drawing is saved as a PNG when they accept it.
 */
export function SignaturePad({ value, onChange }: { value: string | null; onChange: (id: string | null) => void }) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const drawing = useRef(false)
  const [empty, setEmpty] = useState(true)

  useEffect(() => {
    const element = canvas.current!
    const ratio = window.devicePixelRatio || 1
    element.width = element.clientWidth * ratio
    element.height = element.clientHeight * ratio
    const context = element.getContext('2d')!
    context.scale(ratio, ratio)
    context.lineWidth = 2.5
    context.lineCap = 'round'
    context.lineJoin = 'round'
    context.strokeStyle = '#111'
  }, [])

  const point = (event: React.PointerEvent<HTMLCanvasElement>) => {
    const rect = canvas.current!.getBoundingClientRect()
    return [event.clientX - rect.left, event.clientY - rect.top] as const
  }

  const start = (event: React.PointerEvent<HTMLCanvasElement>) => {
    if (value) {
      return
    }
    drawing.current = true
    canvas.current!.setPointerCapture(event.pointerId)
    const context = canvas.current!.getContext('2d')!
    context.beginPath()
    context.moveTo(...point(event))
  }

  const move = (event: React.PointerEvent<HTMLCanvasElement>) => {
    if (!drawing.current) {
      return
    }
    const context = canvas.current!.getContext('2d')!
    context.lineTo(...point(event))
    context.stroke()
    setEmpty(false)
  }

  const clear = () => {
    const element = canvas.current!
    element.getContext('2d')!.clearRect(0, 0, element.width, element.height)
    setEmpty(true)
    onChange(null)
  }

  const accept = async () => {
    // A white background, so the signature reads on any viewer
    const element = canvas.current!
    const copy = document.createElement('canvas')
    copy.width = element.width
    copy.height = element.height
    const context = copy.getContext('2d')!
    context.fillStyle = '#fff'
    context.fillRect(0, 0, copy.width, copy.height)
    context.drawImage(element, 0, 0)
    onChange(await saveFile(await canvasBlob(copy, 'image/png')))
  }

  return (
    <div className="field">
      <span>Firma de quien recibe</span>
      <canvas
        ref={canvas}
        className={`signature${value ? ' accepted' : ''}`}
        onPointerDown={start}
        onPointerMove={move}
        onPointerUp={() => (drawing.current = false)}
        onPointerCancel={() => (drawing.current = false)}
      />
      <div className="signature-actions">
        <button type="button" className="secondary" onClick={clear}>
          <Eraser />
          Borrar
        </button>
        {value ? (
          <span className="saved">
            <Check />
            Firma guardada
          </span>
        ) : (
          <button type="button" className="secondary" disabled={empty} onClick={() => void accept()}>
            <Check />
            Aceptar firma
          </button>
        )}
      </div>
    </div>
  )
}
