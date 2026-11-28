import { Building2, Coins, Package, Palette, Phone, ShieldCheck, SlidersHorizontal, type LucideIcon } from 'lucide-react'
import { tr } from '../lib/i18n'

/** The blocks of the settings page, in the order of the side index. */
export const SECTIONS: { id: string; label: string; icon: LucideIcon }[] = [
  { id: 'general', label: 'General', icon: Building2 },
  { id: 'contacto', label: tr('Contacto', 'Contact'), icon: Phone },
  { id: 'marca', label: tr('Marca', 'Brand'), icon: Palette },
  { id: 'operacion', label: tr('Operación', 'Operation'), icon: SlidersHorizontal },
  { id: 'entregas', label: tr('Prueba de entrega', 'Proof of delivery'), icon: ShieldCheck },
  { id: 'costos', label: tr('Costos', 'Costs'), icon: Coins },
  { id: 'unidades', label: tr('Unidades de carga', 'Load units'), icon: Package },
]
