import { useEffect, useState } from 'react'
import { Download, Eye, FileText, Loader2, X } from 'lucide-react'
import { useDownloadFinalDocument, useInstanceDocuments, usePreviewFinalDocument } from '../api/hooks'
import { formatBytes } from '../lib/attachments'
import { ErrorNote } from './ui'

/**
 * Document final d'un dossier (FRM-06) : PDF numéroté produit à la clôture, et jamais
 * modifiable ensuite (scellé en base). Avant la clôture, l'écran explique simplement
 * quand il apparaîtra ; le téléchargement suit les règles de visibilité du dossier.
 */
export function FinalDocumentCard({ instanceId }: { instanceId: string }) {
  const documents = useInstanceDocuments(instanceId)
  const download = useDownloadFinalDocument(instanceId)
  const preview = usePreviewFinalDocument(instanceId)
  const [previewUrl, setPreviewUrl] = useState<string | null>(null)
  const rows = documents.data ?? []
  useEffect(() => () => { if (previewUrl) URL.revokeObjectURL(previewUrl) }, [previewUrl])

  return (
    <div className="grid gap-2">
      <div className="flex items-center justify-between">
        <h3 className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
          Document final ({rows.length})
        </h3>
        {documents.isFetching && <Loader2 className="h-3.5 w-3.5 animate-spin text-ink-muted" />}
      </div>

      <ErrorNote error={documents.error ?? download.error ?? preview.error} />

      {documents.isLoading && <p className="text-sm text-ink-muted">Chargement du document final…</p>}

      {!documents.isLoading && rows.length === 0 && (
        <p className="text-sm text-ink-muted">
          Produit automatiquement à la clôture du dossier (étape de fin).
        </p>
      )}

      {rows.map((document) => (
        <div
          key={document.id}
          className="flex flex-wrap items-center gap-3 rounded-md border border-line bg-surface-muted px-3 py-2 text-sm"
        >
          <FileText className="h-4 w-4 text-ink-muted" />
          <div className="grid min-w-48 flex-1 gap-0.5">
            <span className="font-mono text-xs break-all text-ink">{document.number}</span>
            <span className="text-xs text-ink-muted">
              {document.mimeType} · {formatBytes(document.sizeBytes)}
            </span>
            <span className="font-mono text-[11px] break-all text-ink-muted" title="Empreinte SHA-256">
              sha256 {document.sha256Hash}
            </span>
          </div>
          <button
            type="button"
            disabled={download.isPending}
            title="Télécharger le document final"
            onClick={() => download.mutate(document)}
            className="flex items-center gap-1.5 rounded-md border border-line-strong bg-surface px-2 py-1 text-xs text-ink hover:bg-surface-muted disabled:opacity-50"
          >
            <Download className="h-3.5 w-3.5" /> Télécharger
          </button>
          <button
            type="button"
            disabled={preview.isPending}
            title="Prévisualiser le document final"
            onClick={() => preview.mutate(document, { onSuccess: setPreviewUrl })}
            className="flex items-center gap-1.5 rounded-md border border-line-strong bg-surface px-2 py-1 text-xs text-ink hover:bg-surface-muted disabled:opacity-50"
          >
            <Eye className="h-3.5 w-3.5" /> Prévisualiser
          </button>
        </div>
      ))}
      {previewUrl && <div className="fixed inset-0 z-50 grid place-items-center bg-black/50 p-4" role="dialog" aria-modal="true" aria-label="Prévisualisation du document final"><section className="flex h-[90vh] w-full max-w-5xl flex-col rounded-lg bg-white shadow-xl"><header className="flex items-center justify-between border-b border-line px-4 py-3"><h3 className="text-sm font-semibold text-ink">Aperçu du document final</h3><button type="button" onClick={() => setPreviewUrl(null)} className="rounded p-1 text-ink-muted hover:bg-surface-muted" aria-label="Fermer l’aperçu"><X className="h-5 w-5" /></button></header><iframe title="Aperçu PDF du document final" src={previewUrl} className="min-h-0 flex-1" /></section></div>}
    </div>
  )
}
