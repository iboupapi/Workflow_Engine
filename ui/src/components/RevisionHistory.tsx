import { useState } from 'react'
import { useInstanceRevisions, useReviseSubmission } from '../api/hooks'
import type { RevisionView } from '../api/types'
import { Badge, ErrorNote } from './ui'

function format(value: unknown): string {
  if (value === undefined) {
    return '—'
  }
  return typeof value === 'string' ? value : JSON.stringify(value)
}

/**
 * FRM-04 — historique des revisions d'une demande, dans la fiche dossier : chaque version
 * est affichee avec ses champs modifies et sa saisie complete, sans jamais ecraser la
 * precedente (l'API est append-only).
 */
export function RevisionHistory({
  instanceId,
  canRevise,
}: {
  instanceId: string
  canRevise: boolean
}) {
  const revisions = useInstanceRevisions(instanceId)

  return (
    <div>
      <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-muted uppercase">
        Révisions de la demande
      </h3>
      <ErrorNote error={revisions.error} />
      {revisions.isLoading && <p className="text-sm text-ink-muted">Chargement…</p>}
      {revisions.data && revisions.data.length === 0 && (
        <p className="text-sm text-ink-muted">
          Aucune révision : ce dossier n’a pas été créé par une demande d’usager.
        </p>
      )}

      <ol className="space-y-3">
        {revisions.data?.map((revision, index) => {
          const previous = index > 0 ? revisions.data[index - 1] : null
          return (
            <li key={revision.id} className="rounded-md border border-line p-3">
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone="neutral">v{revision.version}</Badge>
                <span className="text-xs text-ink-muted">
                  {new Date(revision.createdAt).toLocaleString('fr-FR')} · {revision.submittedBy}
                  {revision.reason ? ` · « ${revision.reason} »` : ''}
                </span>
              </div>

              {previous && revision.changedFields.length > 0 ? (
                <dl className="mt-2 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-xs">
                  {revision.changedFields.map((field) => (
                    <div key={field} className="contents">
                      <dt className="font-mono text-ink-muted">{field}</dt>
                      <dd className="text-ink">
                        <span className="text-ink-muted line-through">
                          {format(previous.formData[field])}
                        </span>
                        <span className="mx-1.5">→</span>
                        <span className="font-medium">{format(revision.formData[field])}</span>
                      </dd>
                    </div>
                  ))}
                </dl>
              ) : (
                <p className="mt-2 text-xs text-ink-muted">Saisie initiale de la demande.</p>
              )}

              <details className="mt-2">
                <summary className="cursor-pointer text-xs text-ink-muted">
                  Saisie de cette version
                </summary>
                <pre className="mt-1 overflow-auto rounded-md border border-line bg-canvas p-2 text-xs text-ink">
                  {JSON.stringify(revision.formData, null, 2)}
                </pre>
              </details>
            </li>
          )
        })}
      </ol>

      {canRevise && revisions.data && revisions.data.length > 0 && (
        <ReviseForm
          key={`${revisions.data.length}`}
          submissionId={revisions.data[0].submissionId}
          current={revisions.data[revisions.data.length - 1].formData}
        />
      )}
    </div>
  )
}

/** Formulaire de revision : la saisie courante est reprise, l'usager corrige et motive. */
function ReviseForm({
  submissionId,
  current,
}: {
  submissionId: string
  current: Record<string, unknown>
}) {
  const revise = useReviseSubmission()
  const [formDataJson, setFormDataJson] = useState(() => JSON.stringify(current, null, 2))
  const [reason, setReason] = useState('')
  const [message, setMessage] = useState<string | null>(null)

  function submit(): void {
    setMessage(null)
    let formData: Record<string, unknown>
    try {
      formData = JSON.parse(formDataJson) as Record<string, unknown>
    } catch {
      setMessage('La saisie doit être un objet JSON valide.')
      return
    }
    revise.mutate(
      { submissionId, formData, reason: reason.trim() === '' ? undefined : reason.trim() },
      {
        onSuccess: (revision: RevisionView) => {
          setMessage(`Version ${revision.version} enregistrée.`)
          setReason('')
        },
      },
    )
  }

  return (
    <div className="mt-3 border-t border-line pt-3">
      <p className="mb-2 text-xs text-ink-muted">
        Corriger la saisie : la version actuelle reste consultable, la correction s’ajoute.
      </p>
      <textarea
        value={formDataJson}
        onChange={(event) => setFormDataJson(event.target.value)}
        rows={6}
        className="w-full rounded-md border border-line-strong bg-surface p-2 font-mono text-xs text-ink focus:border-mfp-green focus:outline-none"
      />
      <div className="mt-2 flex flex-wrap items-center gap-2">
        <input
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          placeholder="Motif de la correction (facultatif)"
          className="min-w-56 flex-1 rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
        />
        <button
          type="button"
          disabled={revise.isPending}
          onClick={submit}
          className="rounded-md bg-mfp-green px-3 py-1.5 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
        >
          {revise.isPending ? 'Enregistrement…' : 'Enregistrer la révision'}
        </button>
      </div>
      {message && <p className="mt-2 text-xs text-mfp-green">{message}</p>}
      <ErrorNote error={revise.error} />
    </div>
  )
}
