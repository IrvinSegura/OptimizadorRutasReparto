import { Keyboard, ScanLine, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'

// The browser's own barcode reader: Chrome on Android has it, so no library ships with the app. Without it the
// driver types the code
interface DetectedBarcode {
  rawValue: string
}

interface BarcodeDetectorLike {
  detect(source: HTMLVideoElement): Promise<DetectedBarcode[]>
}

type BarcodeDetectorClass = new (options?: { formats?: string[] }) => BarcodeDetectorLike

function detectorClass(): BarcodeDetectorClass | null {
  return (window as Window & { BarcodeDetector?: BarcodeDetectorClass }).BarcodeDetector ?? null
}

// Package labels: linear codes and QR
const FORMATS = ['code_128', 'code_39', 'ean_13', 'ean_8', 'upc_a', 'itf', 'qr_code', 'data_matrix']
const EVERY_MS = 250
// The same package held in front of the camera is one read, not ten
const SAME_CODE_MS = 2_500

/**
 * Reads package codes with the camera, or by hand. Each new code goes to {@link onCode}; the caller says whether it
 * belongs to the stop.
 */
export function Scanner({ onCode, onClose }: { onCode: (code: string) => void; onClose: () => void }) {
  const video = useRef<HTMLVideoElement>(null)
  const [camera, setCamera] = useState<'starting' | 'on' | 'none' | 'denied'>(detectorClass() ? 'starting' : 'none')
  const [typed, setTyped] = useState('')
  // The camera starts once; each read calls the latest handler, which sees the latest marks
  const handler = useRef(onCode)
  handler.current = onCode

  useEffect(() => {
    const Detector = detectorClass()
    if (!Detector || !navigator.mediaDevices?.getUserMedia) {
      setCamera('none')
      return
    }
    let stream: MediaStream | null = null
    let timer: ReturnType<typeof setTimeout> | undefined
    let stopped = false
    const last = new Map<string, number>()
    const detector = new Detector({ formats: FORMATS })

    const scan = async () => {
      if (stopped || !video.current) {
        return
      }
      try {
        for (const barcode of await detector.detect(video.current)) {
          const now = Date.now()
          if (barcode.rawValue && now - (last.get(barcode.rawValue) ?? 0) > SAME_CODE_MS) {
            last.set(barcode.rawValue, now)
            navigator.vibrate?.(60)
            handler.current(barcode.rawValue)
          }
        }
      } catch {
        // A frame that is not ready yet: try the next one
      }
      timer = setTimeout(() => void scan(), EVERY_MS)
    }

    void (async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' }, audio: false })
        if (stopped || !video.current) {
          stream.getTracks().forEach((track) => track.stop())
          return
        }
        video.current.srcObject = stream
        await video.current.play()
        setCamera('on')
        void scan()
      } catch {
        setCamera('denied')
      }
    })()
    return () => {
      stopped = true
      clearTimeout(timer)
      stream?.getTracks().forEach((track) => track.stop())
    }
  }, [])

  const add = () => {
    if (typed.trim()) {
      onCode(typed.trim())
      setTyped('')
    }
  }

  return (
    <div className="card stack scanner">
      <div className="card-title">
        <ScanLine />
        <span className="grow">Escanear paquetes</span>
        <button type="button" className="icon-button" onClick={onClose} aria-label="Cerrar escáner">
          <X />
        </button>
      </div>
      {camera !== 'none' && camera !== 'denied' && (
        <div className="scanner-view">
          <video ref={video} muted playsInline aria-label="Cámara" />
          <span className="scanner-frame" aria-hidden />
          {camera === 'starting' && <span className="scanner-hint">Abriendo la cámara…</span>}
        </div>
      )}
      {camera === 'none' && (
        <p className="muted">Este teléfono no puede leer códigos con la cámara. Escribe el código de cada paquete.</p>
      )}
      {camera === 'denied' && (
        <p className="muted">Sin permiso para la cámara. Escribe el código o permite la cámara en el navegador.</p>
      )}
      {/* Not a form: the scanner sits inside the delivery form, and a nested submit would also save the delivery */}
      <div className="scanner-manual">
        <Keyboard />
        <input
          placeholder="Escribir código"
          value={typed}
          onChange={(event) => setTyped(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === 'Enter') {
              event.preventDefault()
              add()
            }
          }}
          autoCapitalize="characters"
          inputMode="text"
          enterKeyHint="done"
          aria-label="Código del paquete"
        />
        <button type="button" className="secondary small" onClick={add} disabled={!typed.trim()}>
          Agregar
        </button>
      </div>
    </div>
  )
}
