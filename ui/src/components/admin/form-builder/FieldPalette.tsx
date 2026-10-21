import {
  AlignLeft,
  Calendar,
  CheckSquare,
  Hash,
  List,
  ListChecks,
  Mail,
  Paperclip,
  Type,
  type LucideIcon,
} from 'lucide-react'
import { FIELD_KIND_LABELS, type FieldKind } from './schemaCompiler'

/** Type MIME interne du glisser-deposer palette -> composition. */
export const FIELD_KIND_MIME = 'application/x-form-field-kind'

const PALETTE: { kind: FieldKind; icon: LucideIcon; hint: string }[] = [
  { kind: 'text', icon: Type, hint: 'Nom, prénom, adresse…' },
  { kind: 'textarea', icon: AlignLeft, hint: 'Motif, description longue…' },
  { kind: 'number', icon: Hash, hint: 'Durée, montant, effectif…' },
  { kind: 'date', icon: Calendar, hint: 'Date de début, de naissance…' },
  { kind: 'select', icon: List, hint: 'Un choix parmi une liste.' },
  { kind: 'multiselect', icon: ListChecks, hint: 'Plusieurs choix à cocher.' },
  { kind: 'checkbox', icon: CheckSquare, hint: 'Oui / non (case unique).' },
  { kind: 'email', icon: Mail, hint: 'Adresse électronique validée.' },
  { kind: 'file', icon: Paperclip, hint: 'Pièce jointe (FRM-05).' },
]

/**
 * Palette des champs : chaque bouton ajoute un champ, et peut aussi etre glisse dans la
 * composition. Le glisser-deposer est un confort : le clic reste le chemin accessible.
 */
export function FieldPalette({
  onAdd,
  disabled = false,
}: {
  onAdd: (kind: FieldKind) => void
  disabled?: boolean
}) {
  return (
    <div className="grid content-start gap-2">
      <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
        Champs disponibles
      </p>
      {PALETTE.map(({ kind, icon: Icon, hint }) => (
        <button
          key={kind}
          type="button"
          draggable={!disabled}
          title={hint}
          disabled={disabled}
          onClick={() => onAdd(kind)}
          onDragStart={(event) => {
            event.dataTransfer.setData(FIELD_KIND_MIME, kind)
            event.dataTransfer.effectAllowed = 'copy'
          }}
          className="flex items-center gap-2 rounded-md border border-line-strong bg-surface px-2.5 py-2 text-left text-sm text-ink hover:border-mfp-green hover:bg-surface-muted disabled:cursor-not-allowed disabled:opacity-50"
        >
          <Icon className="h-4 w-4 shrink-0 text-mfp-green" />
          <span>{FIELD_KIND_LABELS[kind]}</span>
        </button>
      ))}
      <p className="mt-1 text-xs text-ink-muted">
        Cliquez ou glissez un champ dans la composition.
      </p>
    </div>
  )
}
