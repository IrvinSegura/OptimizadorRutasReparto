import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, ImageUp, Palette, Phone, Save, Trash2 } from 'lucide-react'
import { useRef, useState, type CSSProperties, type ReactNode } from 'react'
import { organization } from '../api/endpoints'
import type { Brand } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Skeleton } from '../components/ui'
import { BRAND_PRESETS, DEFAULT_BRAND_COLOR, normalizeHex, textOn } from '../lib/brand'
import { initials } from '../messages/inbox'
import { tr } from '../lib/i18n'

const LOGO_TYPES = ['image/png', 'image/jpeg', 'image/webp']
const MAX_LOGO_BYTES = 1024 * 1024

export const BRAND_QUERY = ['organization-brand'] as const

export function useBrand() {
  return useQuery({ queryKey: BRAND_QUERY, queryFn: organization.brand, staleTime: 5 * 60_000 })
}

/** The organization's mark: its logo, or its initials on its color. */
export function BrandMark({ name, brand, className }: { name: string; brand: Brand | undefined; className: string }) {
  const color = brand?.color ?? DEFAULT_BRAND_COLOR
  if (brand?.logoUrl) {
    return (
      <span className={`${className} has-logo`} aria-hidden>
        <img src={brand.logoUrl} alt="" />
      </span>
    )
  }
  return (
    <span className={className} style={{ background: color, color: textOn(color) }} aria-hidden>
      {initials(name)}
    </span>
  )
}

/**
 * The look of the customer's tracking page: the logo and the color of buttons and highlights. The logo is saved as
 * soon as it is chosen; the color, with the button, after trying it in the preview.
 */
export function BrandSection({ name, editable, wrap }: { name: string; editable: boolean; wrap: Wrap }) {
  const brand = useBrand()
  if (brand.isPending) {
    return wrap({
      description: tr('Cargando…', 'Loading…'),
      children: <Skeleton height={120} />,
    })
  }
  if (brand.isError) {
    return wrap({ description: tr('No se pudo cargar.', 'Could not load.'), children: <ErrorMessage error={brand.error} /> })
  }
  return <BrandForm key={brand.data.color ?? ''} name={name} brand={brand.data} editable={editable} wrap={wrap} />
}

type Wrap = (props: { description: ReactNode; children: ReactNode; footer?: ReactNode }) => ReactNode

const DESCRIPTION =
  tr('Tu logo y tu color en el enlace de seguimiento que reciben tus clientes, para que reconozcan a tu empresa al abrirlo.', 'Your logo and color on the tracking link your customers get, so they recognize your company when they open it.')

function BrandForm({ name, brand, editable, wrap }: { name: string; brand: Brand; editable: boolean; wrap: Wrap }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const fileInput = useRef<HTMLInputElement>(null)
  const saved = brand.color ?? DEFAULT_BRAND_COLOR
  const [color, setColor] = useState(saved)
  const [hex, setHex] = useState(saved)
  const [fileProblem, setFileProblem] = useState<string | null>(null)

  const store = (next: Brand) => queryClient.setQueryData(BRAND_QUERY, next)
  const saveColor = useMutation({
    mutationFn: () => organization.changeBrandColor(color === DEFAULT_BRAND_COLOR ? null : color),
    onSuccess: (next) => {
      store(next)
      toast.success(tr('Color guardado', 'Color saved'))
    },
  })
  const upload = useMutation({
    mutationFn: organization.uploadLogo,
    onSuccess: (next) => {
      store(next)
      toast.success(tr('Logo guardado', 'Logo saved'))
    },
  })
  const remove = useMutation({
    mutationFn: organization.removeLogo,
    onSuccess: (next) => {
      store(next)
      toast.success(tr('Logo quitado', 'Logo removed'))
    },
  })

  const pick = (next: string) => {
    setColor(next)
    setHex(next)
  }

  const chooseFile = (file: File | undefined) => {
    setFileProblem(null)
    if (!file) {
      return
    }
    if (!LOGO_TYPES.includes(file.type)) {
      setFileProblem(tr('Usa una imagen PNG, JPG o WebP.', 'Use a PNG, JPG or WebP image.'))
    } else if (file.size > MAX_LOGO_BYTES) {
      setFileProblem(tr('La imagen pesa más de 1 MB. Redúcela e inténtalo de nuevo.', 'The image is larger than 1 MB. Shrink it and try again.'))
    } else {
      upload.mutate(file)
    }
  }

  const changed = color !== saved
  const busy = upload.isPending || remove.isPending
  const preview = { ...brand, color }
  const onColor = textOn(color)

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault()
        saveColor.mutate()
      }}
    >
      {wrap({
        description: DESCRIPTION,
        footer: editable && (
          <>
            <span className="settings-footer-note">
              {changed ? tr('Color sin guardar', 'Unsaved color') : tr('El logo se guarda al elegirlo.', 'The logo is saved as soon as you choose it.')}
            </span>
            <button type="submit" className="sm" disabled={saveColor.isPending || !changed}>
              {saveColor.isPending ? <ButtonSpinner /> : <Save />}
              {tr('Guardar color', 'Save color')}
            </button>
          </>
        ),
        children: (
          <>
            <div className="brand-logo-row">
              <BrandMark name={name} brand={preview} className="brand-logo-tile" />
              <div className="brand-logo-text">
                <strong>Logo</strong>
                <small>{tr('PNG, JPG o WebP de hasta 1 MB. Se ve mejor cuadrado, con fondo de color o blanco.', 'PNG, JPG or WebP up to 1 MB. It looks best square, on a colored or white background.')}</small>
                {editable && (
                  <div className="brand-logo-actions">
                    <input
                      ref={fileInput}
                      type="file"
                      accept={LOGO_TYPES.join(',')}
                      hidden
                      onChange={(event) => {
                        chooseFile(event.target.files?.[0])
                        event.target.value = ''
                      }}
                    />
                    <button
                      type="button"
                      className="secondary sm"
                      disabled={busy}
                      onClick={() => fileInput.current?.click()}
                    >
                      {upload.isPending ? <ButtonSpinner /> : <ImageUp />}
                      {brand.logoUrl ? tr('Cambiar logo', 'Change logo') : tr('Subir logo', 'Upload logo')}
                    </button>
                    {brand.logoUrl && (
                      <button type="button" className="ghost sm" disabled={busy} onClick={() => remove.mutate()}>
                        {remove.isPending ? <ButtonSpinner /> : <Trash2 />}
                        {tr('Quitar', 'Remove')}
                      </button>
                    )}
                  </div>
                )}
              </div>
            </div>
            {fileProblem && (
              <p className="field-error" role="alert">
                {fileProblem}
              </p>
            )}
            <ErrorMessage error={upload.error ?? remove.error} />

            <fieldset className="brand-colors" disabled={!editable}>
              <legend>Color</legend>
              <div className="brand-swatches" role="radiogroup" aria-label={tr('Colores sugeridos', 'Suggested colors')}>
                {BRAND_PRESETS.map((preset) => (
                  <button
                    key={preset.color}
                    type="button"
                    role="radio"
                    aria-checked={color === preset.color}
                    aria-label={preset.name}
                    title={preset.name}
                    className="brand-swatch"
                    style={{ background: preset.color, color: textOn(preset.color) } as CSSProperties}
                    onClick={() => pick(preset.color)}
                  >
                    {color === preset.color && <Check />}
                  </button>
                ))}
              </div>
              <div className="brand-custom">
                <label className="brand-picker" title={tr('Elegir otro color', 'Choose another color')}>
                  <input type="color" value={color} onChange={(event) => pick(event.target.value)} />
                  <Palette />
                </label>
                <Field label={tr('Otro color (hex)', 'Other color (hex)')} className="brand-hex">
                  <input
                    value={hex}
                    maxLength={7}
                    spellCheck={false}
                    onChange={(event) => {
                      setHex(event.target.value)
                      const valid = normalizeHex(event.target.value)
                      if (valid) {
                        setColor(valid)
                      }
                    }}
                    onBlur={() => setHex(color)}
                  />
                </Field>
              </div>
            </fieldset>
            <ErrorMessage error={saveColor.error} />

            <div className="settings-preview" aria-label={tr('Así lo ve tu cliente', 'How your customer sees it')}>
              <span className="settings-preview-label">{tr('Así lo ve tu cliente', 'How your customer sees it')}</span>
              <div className="brand-preview">
                <div className="brand-preview-head">
                  <BrandMark name={name} brand={preview} className="brand-preview-mark" />
                  <span>
                    <strong>{name}</strong>
                    <small>{tr('Seguimiento de entrega', 'Delivery tracking')}</small>
                  </span>
                </div>
                <div className="brand-preview-hero" style={{ borderColor: color }}>
                  <strong>{tr('Tu pedido va en camino', 'Your order is on its way')}</strong>
                  <small>{tr('Llega entre 10:30 y 11:00', 'Arrives between 10:30 and 11:00')}</small>
                  <span className="brand-preview-steps" aria-hidden>
                    <i style={{ background: color }} />
                    <i style={{ background: color }} />
                    <i />
                  </span>
                </div>
                <span className="brand-preview-button" style={{ background: color, color: onColor }}>
                  <Phone />
                  {tr('Llamar a', 'Call')} {name}
                </span>
              </div>
            </div>
          </>
        ),
      })}
    </form>
  )
}
