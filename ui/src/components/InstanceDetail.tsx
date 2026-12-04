import { useState } from 'react'
import { useActions, useDevTokens, useHistory, useInstance, useTransition } from '../api/hooks'
import type { ActionOption } from '../api/types'
import { statusTone } from '../lib/status'
import { AttachmentList } from './AttachmentList'
import { FinalDocumentCard } from './FinalDocumentCard'
import { RevisionHistory } from './RevisionHistory'
import { Badge, ErrorNote, Panel } from './ui'

function formatTimestamp(value: string): string {
  return new Date(value).toLocaleString('fr-FR')
}

/** Couleur du bouton d'action, telle que configuree dans le studio no-code. */
const TONE_BUTTON: Record<string, string> = {
  success: 'border-mfp-green bg-mfp-green/10 text-mfp-green hover:bg-mfp-green/20',
  danger: 'border-red-500 bg-red-50 text-red-700 hover:bg-red-100',
  warning: 'border-mfp-orange bg-mfp-orange/10 text-mfp-orange hover:bg-mfp-orange/20',
  info: 'border-blue-500 bg-blue-50 text-blue-700 hover:bg-blue-100',
  neutral: 'border-line-strong bg-surface text-ink hover:bg-surface-muted',
}

/** Detail d'un dossier : etat, variables, actions configurées, revisions et historique. */
export function InstanceDetail({ id, viewerSubject, readOnly = false, simulatedRole }: { id: string; viewerSubject?: string | null; readOnly?: boolean; simulatedRole?: string | null }) {
  const instance = useInstance(id)
  const actions = useActions(id)
  const history = useHistory(id)
  const transition = useTransition(id)
  const agents = useDevTokens()
  const [comment, setComment] = useState('')
  const [choice, setChoice] = useState('')
  const [imputing, setImputing] = useState<ActionOption | null>(null)
  const [confirming, setConfirming] = useState<ActionOption | null>(null)
  const [assignee, setAssignee] = useState('')
  const [notice, setNotice] = useState<string | null>(null)

  const trail = history.data ?? []
  const lastEntry = trail.length > 0 ? trail[trail.length - 1] : undefined
  const initiatorStep = trail.length > 0 ? trail[0].fromStep : undefined
  const returnedToInitiator =
    lastEntry != null
    && lastEntry.action.startsWith('REJET')
    && lastEntry.toStep === initiatorStep
  const correctionAsked =
    returnedToInitiator
    && viewerSubject != null
    && instance.data?.initiatorId === viewerSubject

  function run(action: string, variables?: Record<string, unknown>, motif?: string): void {
    setNotice(null)
    transition.mutate({ action, variables, comment: motif === '' ? undefined : motif })
  }

  // La configuration vient du YAML (bloc 'ui') : la console n'invente ni libelle ni regle.
  function startAction(option: ActionOption): void {
    if (option.ui?.imputation === true) {
      setAssignee('')
      setImputing(option)
      return
    }
    if (option.ui?.commentRequired === true || option.ui?.confirm != null) {
      setComment('')
      setChoice('')
      setNotice(null)
      setConfirming(option)
      return
    }
    run(option.action)
  }

  function confirmAction(): void {
    if (confirming == null) return
    const ui = confirming.ui
    const choices = ui?.commentChoices ?? []
    const freeText = choices.length === 0 || choice === '__AUTRE__'
    const motif = freeText ? comment.trim() : choice
    if (ui?.commentRequired === true && motif === '') {
      setNotice(
        choices.length > 0
          ? 'Choisissez un motif dans la liste.'
          : 'Un motif est obligatoire pour cette action.',
      )
      return
    }
    setConfirming(null)
    const variables = confirming.requiredData.includes('motif_rejet')
      ? { motif_rejet: motif }
      : undefined
    run(confirming.action, variables, motif)
  }

  function confirmImputation(): void {
    if (imputing == null || assignee === '') return
    run(imputing.action, { assignee })
    setImputing(null)
  }

  // L'annuaire n'existe pas encore : en dev, la liste des agents vient des jetons de test.
  // Le citoyen n'est jamais un destinataire d'imputation.
  const candidates = (agents.data ?? []).filter(
    (token) => token.role !== 'CITOYEN' && token.identity != null,
  )

  return (
    <Panel
      title="Détail du dossier"
      actions={instance.data ? <Badge tone={statusTone(instance.data.status)}>{instance.data.status}</Badge> : undefined}
    >
      {instance.isLoading && <p className="text-sm text-ink-muted">Chargement…</p>}
      <ErrorNote error={instance.error} />

      {instance.data && (
        <dl className="grid grid-cols-2 gap-2 text-sm">
          <dt className="text-ink-muted">Étape courante</dt>
          <dd className="font-medium text-ink">{instance.data.currentStepKey}</dd>
          <dt className="text-ink-muted">Imputé à</dt>
          <dd className="text-ink">{instance.data.assigneeId ?? '—'}</dd>
          <dt className="text-ink-muted">Initiateur</dt>
          <dd className="text-ink">{instance.data.initiatorId ?? '—'}</dd>
          <dt className="text-ink-muted">Circuit</dt>
          <dd className="text-ink">
            {instance.data.definitionKey} v{instance.data.definitionVersion}
          </dd>
        </dl>
      )}

      {instance.data && (
        <details className="mt-3">
          <summary className="cursor-pointer text-sm text-ink-muted">Variables du dossier</summary>
          <pre className="mt-2 overflow-auto rounded-md border border-line bg-canvas p-3 text-xs text-ink">
            {JSON.stringify(instance.data.variables ?? {}, null, 2)}
          </pre>
        </details>
      )}

      {correctionAsked && (
        <div className="mt-4 rounded-md border border-mfp-orange bg-surface-muted p-3 text-sm">
          <p className="font-medium text-ink">Correction demandée</p>
          <p className="mt-1 text-xs text-ink-muted">
            Motif : « {lastEntry?.comment ?? '—'} » — corrigez la demande ci-dessous
            (nouvelle révision), puis utilisez l'action SOUMETTRE pour la renvoyer.
          </p>
        </div>
      )}

      {instance.data && (
        <div className="mt-4 border-t border-line pt-4">
          <AttachmentList instanceId={id} />
        </div>
      )}

      {instance.data && (
        <div className="mt-4 border-t border-line pt-4">
          <FinalDocumentCard instanceId={id} />
        </div>
      )}

      {instance.data && (
        <div className="mt-4 border-t border-line pt-4">
          <RevisionHistory
            instanceId={id}
            canRevise={
              viewerSubject != null
              && instance.data.initiatorId === viewerSubject
              && instance.data.status === 'ACTIVE'
            }
          />
        </div>
      )}

      {!readOnly && <div className="mt-4 border-t border-line pt-4">
        <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-muted uppercase">
          Actions possibles
        </h3>
        <ErrorNote error={actions.error} />
        <div className="flex flex-wrap gap-2">
          {actions.data?.map((option) => (
            <button
              key={option.action}
              type="button"
              disabled={transition.isPending}
              onClick={() => startAction(option)}
              className={`rounded-md border px-3 py-1.5 text-sm disabled:opacity-50 ${
                TONE_BUTTON[option.ui?.tone ?? 'neutral'] ?? TONE_BUTTON.neutral
              }`}
            >
              {option.ui?.label ?? option.action}
              {option.requiredData.length > 0 && (
                <span className="ml-2 text-xs opacity-80">
                  {option.requiredData.join(', ')}
                </span>
              )}
            </button>
          ))}
          {actions.data && actions.data.length === 0 && (
            <p className="text-sm text-ink-muted">
              {instance.data && instance.data.status === 'ACTIVE'
                ? `Aucune action disponible pour le rôle simulé actuel (${simulatedRole || 'inconnu'}) à cette étape.`
                : 'Dossier terminé : aucune action.'}
            </p>
          )}
        </div>
        <ErrorNote error={transition.error} />
        {notice != null && <p className="mt-2 text-xs text-mfp-orange">{notice}</p>}
      </div>}

      <div className="mt-4 border-t border-line pt-4">
        <h3 className="mb-2 text-xs font-semibold tracking-wide text-ink-muted uppercase">
          Historique
        </h3>
        <ErrorNote error={history.error} />
        <ol className="space-y-2">
          {history.data?.map((entry) => (
            <li key={entry.id} className="text-sm">
              <div className="flex items-center gap-2">
                <Badge tone="neutral">{entry.action}</Badge>
                <span className="font-mono text-xs text-ink-muted">
                  {entry.fromStep ?? '—'} → {entry.toStep ?? '—'}
                </span>
              </div>
              <div className="text-xs text-ink-muted">
                {formatTimestamp(entry.timestamp)} · {entry.actorId ?? '—'}
                {entry.comment ? ` · « ${entry.comment} »` : ''}
              </div>
            </li>
          ))}
        </ol>
      </div>

      {!readOnly && confirming != null && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4">
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="action-title"
            className="w-full max-w-md rounded-lg border border-line bg-surface p-5 shadow-xl"
          >
            <h3 id="action-title" className="text-sm font-semibold text-ink">
              {confirming.ui?.label ?? confirming.action}
            </h3>
            {confirming.ui?.confirm != null && (
              <p className="mt-1 text-xs text-ink-muted">{confirming.ui.confirm}</p>
            )}

            {confirming.ui?.commentRequired === true
              && (confirming.ui.commentChoices?.length ?? 0) > 0 && (
              <>
                <label className="mt-4 block text-xs text-ink-muted" htmlFor="action-reason">
                  Motif
                </label>
                <select
                  id="action-reason"
                  value={choice}
                  onChange={(event) => setChoice(event.target.value)}
                  className="mt-1 w-full rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
                >
                  <option value="">— Choisir un motif —</option>
                  {(confirming.ui.commentChoices ?? []).map((reason) => (
                    <option key={reason} value={reason}>
                      {reason}
                    </option>
                  ))}
                  <option value="__AUTRE__">Autre motif…</option>
                </select>
              </>
            )}

            {confirming.ui?.commentRequired === true
              && ((confirming.ui.commentChoices?.length ?? 0) === 0 || choice === '__AUTRE__') && (
              <>
                <label className="mt-4 block text-xs text-ink-muted" htmlFor="action-comment">
                  Motif
                </label>
                <textarea
                  id="action-comment"
                  rows={3}
                  value={comment}
                  onChange={(event) => setComment(event.target.value)}
                  placeholder="Précisez le motif…"
                  className="mt-1 w-full rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
                />
              </>
            )}

            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirming(null)}
                className="rounded-md border border-line-strong px-3 py-1.5 text-sm text-ink hover:bg-surface-muted"
              >
                Annuler
              </button>
              <button
                type="button"
                disabled={transition.isPending}
                onClick={confirmAction}
                className={`rounded-md border px-3 py-1.5 text-sm font-medium disabled:opacity-50 ${
                  TONE_BUTTON[confirming.ui?.tone ?? 'neutral'] ?? TONE_BUTTON.neutral
                }`}
              >
                {confirming.ui?.label ?? confirming.action}
              </button>
            </div>
          </div>
        </div>
      )}

      {!readOnly && imputing != null && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/30 p-4">
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="imputing-title"
            className="w-full max-w-md rounded-lg border border-line bg-surface p-5 shadow-xl"
          >
            <h3 id="imputing-title" className="text-sm font-semibold text-ink">
              {imputing.ui?.label ?? 'Imputer le dossier'}
            </h3>
            <p className="mt-1 text-xs text-ink-muted">
              Le dossier sort de votre bannette et rejoint celle de l'agent choisi.
            </p>
            <label className="mt-4 block text-xs text-ink-muted" htmlFor="imputing-agent">
              Agent destinataire
            </label>
            <select
              id="imputing-agent"
              value={assignee}
              onChange={(event) => setAssignee(event.target.value)}
              className="mt-1 w-full rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
            >
              <option value="">— Sélectionner —</option>
              {candidates.map((token) => (
                <option key={token.identity} value={token.identity}>
                  {token.role} · {token.identity}
                </option>
              ))}
            </select>
            {agents.error != null && (
              <p className="mt-2 text-xs text-mfp-orange">
                Annuaire indisponible : saisissez l'identité à la main.
              </p>
            )}
            {agents.error != null && (
              <input
                value={assignee}
                onChange={(event) => setAssignee(event.target.value)}
                placeholder="émetteur:dev-rôle"
                className="mt-2 w-full rounded-md border border-line-strong bg-surface p-2 font-mono text-xs text-ink focus:border-mfp-green focus:outline-none"
              />
            )}
            <div className="mt-5 flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setImputing(null)}
                className="rounded-md border border-line-strong px-3 py-1.5 text-sm text-ink hover:bg-surface-muted"
              >
                Annuler
              </button>
              <button
                type="button"
                disabled={assignee === '' || transition.isPending}
                onClick={confirmImputation}
                className="rounded-md bg-mfp-green px-3 py-1.5 text-sm font-medium text-white disabled:opacity-50"
              >
                {imputing.ui?.label ?? 'Imputer'}
              </button>
            </div>
          </div>
        </div>
      )}
    </Panel>
  )
}
