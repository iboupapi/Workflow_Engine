import { Download, FileText, Loader2, Paperclip, Upload } from 'lucide-react'
import { useRef, useState, type DragEvent } from 'react'
import type { AttachmentView } from '../api/types'
import { ATTACHMENT_LABELS, ATTACHMENT_TONES, formatBytes, isDownloadable } from '../lib/attachments'
import type { FormField } from '../lib/formSchema'
import { Badge, ErrorNote } from './ui'

/*
 * Extensions proposees au selecteur de fichiers : elles refletent la liste positive du
 * serveur, qui reste seul juge du type reel (l'en-tete declare par le navigateur n'est
 * qu'une intention). Un contenu refuse n'est jamais conserve.
 */
const ACCEPT = '.pdf,.png,.jpg,.jpeg,.gif,.zip,.txt'

const MIME_LABELS: Record<string, string> = {
  'application/pdf': 'PDF',
  'image/png': 'PNG',
  'image/jpeg': 'JPEG',
  'image/gif': 'GIF',
  'application/zip': 'ZIP',
  'text/plain': 'texte',
}

function acceptLabel(rule: string): string {
  return MIME_LABELS[rule.toLowerCase()] ?? rule
}

/** Regle `x-accept` : MIME exact, famille `image/*` ou extension `.pdf`. */
function matchesAccept(file: File, accept: string[]): boolean {
  if (accept.length === 0) {
    return true
  }
  const type = file.type.toLowerCase()
  const name = file.name.toLowerCase()
  return accept.some((raw) => {
    const rule = raw.trim().toLowerCase()
    if (rule === '') {
      return false
    }
    if (rule.startsWith('.')) {
      return name.endsWith(rule)
    }
    // Type inconnu du navigateur : le serveur sniffra le contenu, on ne bloque pas ici.
    if (type === '') {
      return true
    }
    if (rule.endsWith('/*')) {
      return type.startsWith(rule.slice(0, -1))
    }
    return type === rule
  })
}

function fileProblem(file: File, accept: string[], maxSizeBytes: number | null): string | null {
  if (!matchesAccept(file, accept)) {
    return `Format non accepté pour ce champ : ${file.type || file.name}.`
  }
  if (maxSizeBytes !== null && file.size > maxSizeBytes) {
    return `Fichier trop volumineux : ${formatBytes(file.size)} (maximum ${formatBytes(maxSizeBytes)}).`
  }
  return null
}

/**
 * Depot d'une piece jointe (FRM-05) : glisser-deposer ou selecteur, avec le verdict du
 * controle sanitaire affiche des la reponse du serveur (analyse en cours, verifiee,
 * rejetee). Un contenu rejete n'est ni stocke ni telechargeable.
 */
export function FileFieldInput({
  field,
  attachment,
  uploading,
  disabled,
  error,
  onFile,
  onDownload,
  downloading,
}: {
  field: FormField
  attachment: AttachmentView | null
  uploading: boolean
  disabled: boolean
  error: unknown
  onFile: (file: File) => void
  onDownload: (attachment: AttachmentView) => void
  downloading: boolean
}) {
  const input = useRef<HTMLInputElement>(null)
  const [hovering, setHovering] = useState(false)
  const [localError, setLocalError] = useState<string | null>(null)

  function deliver(file: File): void {
    const problem = fileProblem(file, field.accept, field.maxSizeBytes)
    setLocalError(problem)
    if (problem === null) {
      onFile(file)
    }
  }

  function dropped(event: DragEvent<HTMLDivElement>): void {
    event.preventDefault()
    setHovering(false)
    const file = event.dataTransfer.files.item(0)
    if (file) {
      deliver(file)
    }
  }

  const restriction =
    field.accept.length > 0 || field.maxSizeBytes !== null
      ? [
          field.accept.length > 0
            ? `Formats : ${field.accept.map(acceptLabel).join(', ')}`
            : null,
          field.maxSizeBytes !== null
            ? `${formatBytes(field.maxSizeBytes)} maximum`
            : null,
        ]
          .filter((part): part is string => part !== null)
          .join(' · ')
      : null

  return (
    <div className="grid gap-2 text-sm">
      <span className="flex flex-wrap items-baseline gap-2 text-ink-muted">
        {field.label}
        {field.required && <span className="text-xs text-mfp-red">obligatoire</span>}
        <span className="text-[11px] tracking-wide text-ink-muted uppercase">pièce jointe</span>
      </span>
      {field.help && <span className="text-xs text-ink-muted">{field.help}</span>}

      <div
        onDragOver={(event) => {
          event.preventDefault()
          setHovering(true)
        }}
        onDragLeave={() => setHovering(false)}
        onDrop={dropped}
        className={`flex flex-wrap items-center gap-3 rounded-md border border-dashed px-3 py-3 transition-colors ${
          hovering ? 'border-mfp-green bg-mfp-green/10' : 'border-line-strong bg-surface-muted'
        }`}
      >
        <input
          ref={input}
          type="file"
          accept={field.accept.length > 0 ? field.accept.join(',') : ACCEPT}
          disabled={disabled}
          className="hidden"
          onChange={(event) => {
            const file = event.target.files?.item(0)
            if (file) {
              deliver(file)
            }
            event.target.value = ''
          }}
        />
        <button
          type="button"
          disabled={disabled}
          onClick={() => input.current?.click()}
          className="flex items-center gap-1.5 rounded-md border border-line-strong bg-surface px-3 py-1.5 text-xs text-ink hover:bg-surface-muted disabled:opacity-60"
        >
          {uploading ? (
            <Loader2 className="h-3.5 w-3.5 animate-spin" />
          ) : (
            <Upload className="h-3.5 w-3.5" />
          )}
          {uploading ? 'Dépôt en cours…' : attachment ? 'Remplacer le fichier' : 'Choisir un fichier'}
        </button>
        <span className="text-xs text-ink-muted">
          ou déposez le fichier ici · PDF, PNG, JPEG, GIF, ZIP ou texte
        </span>
      </div>

      {restriction !== null && (
        <span className="text-xs text-ink-muted">{restriction}</span>
      )}

      {attachment && (
        <div className="flex flex-wrap items-center gap-3 rounded-md border border-line bg-surface px-3 py-2">
          <FileText className="h-4 w-4 shrink-0 text-ink-muted" />
          <span className="font-mono text-xs break-all text-ink">{attachment.filename}</span>
          <span className="text-xs text-ink-muted">{formatBytes(attachment.sizeBytes)}</span>
          <Badge tone={ATTACHMENT_TONES[attachment.scanStatus]}>
            {ATTACHMENT_LABELS[attachment.scanStatus]}
          </Badge>
          <button
            type="button"
            disabled={!isDownloadable(attachment) || downloading}
            title={
              isDownloadable(attachment)
                ? 'Télécharger la pièce jointe'
                : 'Téléchargement impossible : le contrôle sanitaire n’a pas autorisé ce contenu'
            }
            onClick={() => onDownload(attachment)}
            className="flex items-center gap-1.5 rounded-md border border-line-strong px-2 py-1 text-xs text-ink hover:bg-surface-muted disabled:opacity-50"
          >
            <Download className="h-3.5 w-3.5" /> Télécharger
          </button>
        </div>
      )}

      {!attachment && field.required && (
        <span className="flex items-center gap-1.5 text-xs text-ink-muted">
          <Paperclip className="h-3.5 w-3.5" /> Aucun fichier déposé pour ce champ.
        </span>
      )}

      <ErrorNote error={localError !== null ? new Error(localError) : error} />
    </div>
  )
}
