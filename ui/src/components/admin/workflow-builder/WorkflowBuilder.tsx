import {
  ArrowLeft,
  Check,
  Code2,
  Copy,
  Download,
  Plus,
  Save,
  Trash2,
  X,
  AlertCircle,
  RotateCcw,
} from 'lucide-react'
import { useMemo, useState, type ReactNode } from 'react'
import { useDefinition, useImportWorkflow } from '../../../api/hooks'
import type { ImportedWorkflow } from '../../../api/types'
import { ErrorNote } from '../../ui'
import { WorkflowCanvas, type WorkflowSelection } from './WorkflowCanvas'
import {
  WORKFLOW_TONES,
  compileWorkflow,
  emptyWorkflowModel,
  expressionForVariable,
  fromDefinition,
  uniqueStepKey,
  validateWorkflow,
  variableKeyFromExpression,
  INSTITUTIONAL_ROLES,
  INSTITUTIONAL_ROLE_LABELS,
  isValidVariableKeyFormat,
  type ScopeMode,
  type StepScope,
  type TransitionComment,
  type TransitionUi,
  type WorkflowModel,
  type WorkflowStepModel,
  type WorkflowStepType,
  type WorkflowTransitionModel,
  type WorkflowVariableModel,
  WORKFLOW_EFFECTS,
  type WorkflowEffect,
} from './workflowCompiler'

const SMALL_INPUT =
  'rounded border border-line-strong bg-surface px-2 py-1 text-xs text-ink focus:border-mfp-green focus:outline-none'
const BUTTON =
  'flex items-center gap-1.5 rounded-md border border-line-strong px-3 py-1.5 text-sm text-ink hover:bg-surface-muted disabled:opacity-50'
const GREEN_BUTTON =
  'flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50'


const VIRTUAL_TARGET_LABELS: Record<string, string> = {
  INITIATEUR: "Retour à l'initiateur",
  ETAPE_PRECEDENTE: 'Étape précédente',
  RESPONSABLE_TRAITEMENT: 'Responsable du traitement',
}

interface StepPreset {
  label: string
  description: string
  type: WorkflowStepType
  baseKey: string
  owners: string[]
}

const STEP_PRESETS: StepPreset[] = [
  {
    label: 'Dépôt usager',
    description: 'START — le citoyen dépose la demande',
    type: 'START',
    baseKey: 'DEPOT_USAGER',
    owners: ['CITOYEN'],
  },
  {
    label: 'Instruction',
    description: 'TASK — un agent instruit le dossier',
    type: 'TASK',
    baseKey: 'INSTRUCTION',
    owners: ['AGENT_TRAITEMENT'],
  },
  {
    label: 'Avis',
    description: 'TASK — avis du chef de bureau',
    type: 'TASK',
    baseKey: 'AVIS',
    owners: ['CHEF_BUREAU'],
  },
  {
    label: 'Validation',
    description: 'TASK — validation du directeur',
    type: 'TASK',
    baseKey: 'VALIDATION',
    owners: ['DIRECTEUR'],
  },
  {
    label: 'Signature',
    description: 'TASK — signature DGFP',
    type: 'TASK',
    baseKey: 'SIGNATURE',
    owners: ['DGFP'],
  },
  {
    label: 'Numérotation',
    description: 'TASK — numérotation et visa',
    type: 'TASK',
    baseKey: 'NUMEROTATION',
    owners: ['NUMEROTEUR'],
  },
  {
    label: 'Clôture',
    description: 'END — le dossier est clos',
    type: 'END',
    baseKey: 'CLOTURE',
    owners: ['DGFP'],
  },
  {
    label: 'Étape vide',
    description: 'TASK — à configurer entièrement',
    type: 'TASK',
    baseKey: 'ETAPE',
    owners: [],
  },
]

function Field({
  label,
  hint,
  children,
}: {
  label: string
  hint?: string
  children: ReactNode
}) {
  return (
    <label className="grid gap-1 text-sm">
      <span className="text-xs text-ink-muted">{label}</span>
      {children}
      {hint && <span className="text-[11px] text-ink-muted">{hint}</span>}
    </label>
  )
}


function splitLines(value: string): string[] {
  return value.split('\n').map((item) => item.trim())
}

function effectType(effect: WorkflowEffect): string {
  return typeof effect === 'string' ? effect : effect.type
}

function effectParams(effect: WorkflowEffect): Record<string, unknown> {
  if (typeof effect === 'string') return {}
  return effect.params ?? Object.fromEntries(Object.entries(effect).filter(([key]) => key !== 'type'))
}

/** Chargement de la definition puis edition : le composant enfant ne voit qu'un modele. */
export function WorkflowBuilder({
  target,
  onClose,
  onImported,
}: {
  target: { mode: 'create' } | { mode: 'edit'; key: string }
  onClose: () => void
  onImported: (result: ImportedWorkflow) => void
}) {
  const isEdit = target.mode === 'edit'
  const editKey = target.mode === 'edit' ? target.key : ''
  const definition = useDefinition(editKey, isEdit)
  const [draft, setDraft] = useState<WorkflowModel | null>(
    target.mode === 'create' ? emptyWorkflowModel() : null,
  )
  const loaded = useMemo(
    () => (definition.data ? fromDefinition(definition.data) : null),
    [definition.data],
  )
  const model = draft ?? loaded

  if (!model) {
    return (
      <div className="grid gap-3">
        <button type="button" onClick={onClose} className={BUTTON}>
          <ArrowLeft className="h-4 w-4" /> Retour au type de demande
        </button>
        {definition.isLoading ? (
          <p className="text-sm text-ink-muted">Chargement du circuit…</p>
        ) : (
          <ErrorNote error={definition.error} />
        )}
        {!definition.isLoading && !definition.error && (
          <p className="text-sm text-ink-muted">
            Le circuit <span className="font-mono">{editKey}</span> est introuvable.
          </p>
        )}
      </div>
    )
  }

  return (
    <WorkflowBuilderEditor
      key={isEdit ? editKey : 'new'}
      initialModel={model}
      isEdit={isEdit}
      currentVersion={definition.data?.version ?? null}
      onClose={onClose}
      onImported={onImported}
      onDraft={setDraft}
    />
  )
}

function WorkflowBuilderEditor({
  initialModel,
  isEdit,
  currentVersion,
  onClose,
  onImported,
  onDraft,
}: {
  initialModel: WorkflowModel
  isEdit: boolean
  currentVersion: number | null
  onClose: () => void
  onImported: (result: ImportedWorkflow) => void
  onDraft: (model: WorkflowModel) => void
}) {
  const [model, setModel] = useState<WorkflowModel>(initialModel)
  const [selection, setSelection] = useState<WorkflowSelection>({ kind: 'none' })
  const [showYaml, setShowYaml] = useState(false)
  const [copied, setCopied] = useState(false)
  const [confirming, setConfirming] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const [error, setError] = useState<unknown>(null)
  const importWorkflow = useImportWorkflow()

  const yaml = useMemo(() => compileWorkflow(model), [model])
  const issues = useMemo(() => validateWorkflow(model), [model])
  const busy = importWorkflow.isPending

  function apply(next: WorkflowModel): void {
    setModel(next)
    onDraft(next)
    setConfirming(false)
    setNotice(null)
  }

  function updateStep(key: string, patch: Partial<WorkflowStepModel>): void {
    apply({
      ...model,
      steps: model.steps.map((step) => (step.key === key ? { ...step, ...patch } : step)),
    })
  }

  function renameStep(key: string, nextKey: string): void {
    apply({
      ...model,
      steps: model.steps.map((step) => (step.key === key ? { ...step, key: nextKey } : step)),
      transitions: model.transitions.map((transition) => ({
        ...transition,
        source: transition.source === key ? nextKey : transition.source,
        target: transition.target === key ? nextKey : transition.target,
      })),
      entryPoints: model.entryPoints.map((entry) =>
        entry.startStepKey === key ? { ...entry, startStepKey: nextKey } : entry,
      ),
    })
    setSelection({ kind: 'step', key: nextKey })
  }

  function deleteStep(key: string): void {
    if (!window.confirm(`Supprimer l'étape ${key} et toutes ses transitions ?`)) {
      return
    }
    apply({
      ...model,
      steps: model.steps.filter((step) => step.key !== key),
      transitions: model.transitions.filter(
        (transition) => transition.source !== key && transition.target !== key,
      ),
      entryPoints: model.entryPoints.filter((entry) => entry.startStepKey !== key),
    })
    setSelection({ kind: 'none' })
  }

  function addStep(preset: StepPreset): void {
    const key = uniqueStepKey(preset.baseKey, model)
    const nextStep: WorkflowStepModel = {
      key,
      name: preset.label,
      type: preset.type,
      owners: [...preset.owners],
      requiredData: [],
      scope: null,
    }
    let transitions = model.transitions
    if (preset.type !== 'START' && selection.kind === 'step') {
      const source = model.steps.find((step) => step.key === selection.key)
      if (source && source.type !== 'END') {
        transitions = [
          ...model.transitions,
          {
            source: source.key,
            action: source.type === 'START' ? 'SOUMETTRE' : 'VALIDER',
            target: key,
            condition: '',
            setsHandler: false,
            effects: [],
            ui: {},
          },
        ]
      }
    }
    apply({ ...model, steps: [...model.steps, nextStep], transitions })
    setSelection({ kind: 'step', key })
  }

  function addTransition(source: string): void {
    const step = model.steps.find((item) => item.key === source)
    const base = step?.type === 'START' ? 'SOUMETTRE' : 'VALIDER'
    let action = base
    let suffix = 2
    while (model.transitions.some((item) => item.source === source && item.action === action)) {
      action = `${base}_${suffix}`
      suffix += 1
    }
    const target =
      model.steps.find(
        (item) =>
          item.key !== source &&
          item.type !== 'START' &&
          !model.transitions.some(
            (transition) => transition.source === source && transition.target === item.key,
          ),
      )?.key ?? 'INITIATEUR'
    apply({
      ...model,
      transitions: [
        ...model.transitions,
        {
          source,
          action,
          target,
          condition: '',
          setsHandler: false,
          effects: [],
          ui: {},
        },
      ],
    })
    setSelection({ kind: 'transition', source, action })
  }

  function addRejectTransition(source: string, targetChoice: string): void {
    let action = targetChoice === 'CLOTURE' ? 'REJET_DEFINITIF' : 'REJETER'
    let suffix = 2
    while (model.transitions.some((item) => item.source === source && item.action === action)) {
      action = `REJET_${suffix}`
      suffix += 1
    }

    let target = targetChoice
    if (!model.steps.some((step) => step.key === targetChoice)) {
      if (targetChoice === 'DEPOT_USAGER') {
        target = model.steps.find((step) => step.type === 'START')?.key ?? 'DEPOT_USAGER'
      } else if (targetChoice === 'CLOTURE') {
        target = model.steps.find((step) => step.type === 'END')?.key ?? 'CLOTURE'
      }
    }

    apply({
      ...model,
      steps: model.steps.map((step) => step.key === source
        ? { ...step, requiredData: [...new Set([...step.requiredData, 'motif_rejet'])] }
        : step),
      variables: model.variables.some((variable) => variable.key === 'motif_rejet')
        ? model.variables
        : [...model.variables, { key: 'motif_rejet', type: 'string', required: false }],
      transitions: [
        ...model.transitions,
        {
          source,
          action,
          target,
          condition: '',
          setsHandler: false,
          effects: ['RECORD_REJECT'],
          ui: {
            label: 'Rejeter',
            tone: 'danger',
            confirm: 'Confirmer le rejet du dossier ?',
            comment: {
              required: true,
              choices: [
                'Dossier incomplet ou pièces illisibles',
                'Pièce justificative non conforme',
                'Critères réglementaires non satisfaits',
              ],
            },
          },
        },
      ],
    })
    setSelection({ kind: 'transition', source, action })
  }

  function renameAction(source: string, action: string, nextAction: string): void {
    const isImputer = nextAction.trim().toUpperCase() === 'IMPUTER'
    const isReject =
      nextAction.trim().toUpperCase() === 'REJET' ||
      nextAction.trim().toUpperCase().startsWith('REJET_')
    const group = model.transitions.filter(
      (transition) => transition.source === source && transition.action === action,
    )
    const baseUi = group[0]?.ui ?? {}
    const nextUi: TransitionUi = {
      ...baseUi,
      ...(isImputer ? {} : { imputation: undefined }),
      ...(isReject
        ? {
            tone: baseUi.tone ?? 'danger',
            label: baseUi.label ?? 'Rejeter',
            confirm: baseUi.confirm ?? 'Confirmer le rejet du dossier ?',
            comment: {
              required: true,
              choices: baseUi.comment?.choices?.length
                ? baseUi.comment.choices
                : [
                    'Dossier incomplet ou pièces illisibles',
                    'Pièce justificative non conforme',
                    'Critères réglementaires non satisfaits',
                  ],
            },
          }
        : {}),
    }
    apply({
      ...model,
      transitions: model.transitions.map((transition) => {
        if (transition.source === source && transition.action === action) {
          const effects =
            isReject && !transition.effects.some((e) => effectType(e) === 'RECORD_REJECT')
              ? [...transition.effects, 'RECORD_REJECT']
              : transition.effects
          return { ...transition, action: nextAction, ui: nextUi, effects }
        }
        return transition
      }),
    })
    setSelection({ kind: 'transition', source, action: nextAction })
  }

  function setGroupUi(source: string, action: string, ui: TransitionUi): void {
    apply({
      ...model,
      transitions: model.transitions.map((transition) =>
        transition.source === source && transition.action === action
          ? { ...transition, ui }
          : transition,
      ),
    })
  }

  function addRoute(source: string, action: string): void {
    const group = model.transitions.filter(
      (transition) => transition.source === source && transition.action === action,
    )
    const target =
      model.steps.find((step) => step.key !== source && step.type !== 'START')?.key ??
      'INITIATEUR'
    apply({
      ...model,
      transitions: [
        ...model.transitions,
        {
          source,
          action,
          target,
          condition: '',
          setsHandler: false,
          effects: [],
          ui: group[0]?.ui ?? {},
        },
      ],
    })
  }

  function updateRoute(index: number, patch: Partial<WorkflowTransitionModel>): void {
    apply({
      ...model,
      transitions: model.transitions.map((transition, position) =>
        position === index ? { ...transition, ...patch } : transition,
      ),
    })
  }

  function toggleReject(source: string, action: string, enabled: boolean): void {
    const nextTransitions = model.transitions.map((transition) => {
      if (transition.source !== source || transition.action !== action) return transition
      const effects = enabled
        ? transition.effects.some((effect) => effectType(effect) === 'RECORD_REJECT')
          ? transition.effects
          : [...transition.effects, 'RECORD_REJECT' as const]
        : transition.effects.filter((effect) => effectType(effect) !== 'RECORD_REJECT')
      return {
        ...transition,
        effects,
        ui: enabled
          ? {
              ...transition.ui,
              label: transition.ui.label ?? 'Rejeter',
              tone: 'danger' as const,
              confirm: transition.ui.confirm ?? 'Confirmer le rejet du dossier ?',
              comment: { ...transition.ui.comment, required: true, choices: transition.ui.comment?.choices ?? [] },
            }
          : {
              ...transition.ui,
              tone: transition.ui.tone === 'danger' ? undefined : transition.ui.tone,
              comment: { ...transition.ui.comment, required: false, choices: transition.ui.comment?.choices ?? [] },
            },
      }
    })
    const hasOtherReject = nextTransitions.some(
      (transition) => transition.source === source && transition.action !== action
        && transition.effects.some((effect) => effectType(effect) === 'RECORD_REJECT'),
    )
    const steps = model.steps.map((step) => {
      if (step.key !== source) return step
      const requiredData = enabled
        ? [...new Set([...step.requiredData, 'motif_rejet'])]
        : hasOtherReject ? step.requiredData : step.requiredData.filter((key) => key !== 'motif_rejet')
      return { ...step, requiredData }
    })
    const variables = enabled && !model.variables.some((variable) => variable.key === 'motif_rejet')
      ? [...model.variables, { key: 'motif_rejet', type: 'string' as const, required: false }]
      : model.variables
    apply({ ...model, steps, transitions: nextTransitions, variables })
  }

  function chooseRejectTarget(source: string, action: string, index: number, shortcut: 'DEPOT_USAGER' | 'CLOTURE'): void {
    const target = shortcut === 'DEPOT_USAGER'
      ? model.steps.find((step) => step.key === shortcut)?.key ?? model.steps.find((step) => step.type === 'START')?.key ?? shortcut
      : model.steps.find((step) => step.key === shortcut)?.key ?? model.steps.find((step) => step.type === 'END')?.key ?? shortcut
    let nextAction = shortcut === 'CLOTURE' ? 'REJET_DEFINITIF' : 'REJETER'
    let suffix = 2
    while (model.transitions.some((item) => item.source === source && item.action === nextAction && item.action !== action)) {
      nextAction = `${shortcut === 'CLOTURE' ? 'REJET_DEFINITIF' : 'REJETER'}_${suffix++}`
    }
    const firstUi = model.transitions.find((item) => item.source === source && item.action === action)?.ui ?? {}
    const ui: TransitionUi = {
      ...firstUi,
      label: firstUi.label ?? 'Rejeter',
      tone: 'danger',
      confirm: firstUi.confirm ?? 'Confirmer le rejet du dossier ?',
      comment: { ...firstUi.comment, required: true, choices: firstUi.comment?.choices ?? [] },
    }
    apply({
      ...model,
      steps: model.steps.map((step) => step.key === source ? { ...step, requiredData: [...new Set([...step.requiredData, 'motif_rejet'])] } : step),
      variables: model.variables.some((variable) => variable.key === 'motif_rejet') ? model.variables : [...model.variables, { key: 'motif_rejet', type: 'string', required: false }],
      transitions: model.transitions.map((transition, position) => {
        if (transition.source !== source || transition.action !== action) return transition
        return {
          ...transition,
          action: nextAction,
          target: position === index ? target : transition.target,
          effects: transition.effects.some((effect) => effectType(effect) === 'RECORD_REJECT') ? transition.effects : [...transition.effects, 'RECORD_REJECT'],
          ui,
        }
      }),
    })
    setSelection({ kind: 'transition', source, action: nextAction })
  }

  function deleteRoute(index: number, source: string, action: string): void {
    const next = model.transitions.filter((_transition, position) => position !== index)
    apply({ ...model, transitions: next })
    if (!next.some((transition) => transition.source === source && transition.action === action)) {
      setSelection({ kind: 'step', key: source })
    }
  }

  function deleteGroup(source: string, action: string): void {
    if (!window.confirm(`Supprimer l'action ${action} et toutes ses routes ?`)) {
      return
    }
    apply({
      ...model,
      transitions: model.transitions.filter(
        (transition) => !(transition.source === source && transition.action === action),
      ),
    })
    setSelection({ kind: 'step', key: source })
  }

  async function copyYaml(): Promise<void> {
    try {
      await navigator.clipboard.writeText(yaml)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    } catch {
      setCopied(false)
    }
  }

  function exportYaml(): void {
    const url = URL.createObjectURL(new Blob([yaml], { type: 'application/x-yaml;charset=utf-8' }))
    const link = document.createElement('a')
    link.href = url
    link.download = `${model.key.trim() || 'workflow'}.yaml`
    document.body.append(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(url)
  }

  async function importCircuit(): Promise<void> {
    setError(null)
    setNotice(null)
    if (issues.errors.length > 0) {
      setConfirming(false)
      return
    }
    try {
      const result = await importWorkflow.mutateAsync(yaml)
      setConfirming(false)
      setNotice(`Circuit ${result.key} importé en version ${result.version}.`)
      onImported(result)
    } catch (cause) {
      setError(cause)
      setConfirming(false)
    }
  }

  const selectedStep =
    selection.kind === 'step'
      ? (model.steps.find((step) => step.key === selection.key) ?? null)
      : null
  const selectedRoutes =
    selection.kind === 'transition'
      ? model.transitions.flatMap((transition, index) =>
          transition.source === selection.source && transition.action === selection.action
            ? [{ transition, index }]
            : [],
        )
      : []

  const versionNote = isEdit
    ? currentVersion !== null
      ? `Version ${currentVersion} → l'import créera la version ${currentVersion + 1}`
      : "L'import créera une nouvelle version"
    : 'Première version du circuit'

  return (
    <div className="workflow-studio grid gap-3">
      <div className="workflow-toolbar flex flex-wrap items-end justify-between gap-3 border-b border-line pb-3">
        <div className="flex flex-wrap items-end gap-2">
          <button type="button" onClick={onClose} className={BUTTON}>
            <ArrowLeft className="h-4 w-4" /> Retour
          </button>
          <Field label="Clé du circuit">
            <input
              value={model.key}
              disabled={isEdit || busy}
              placeholder="DEMANDE_CONGE"
              onChange={(event) =>
                apply({
                  ...model,
                  key: event.target.value.toUpperCase().replace(/\s+/g, '_'),
                })
              }
              className={`${SMALL_INPUT} w-52 font-mono`}
            />
          </Field>
          <Field label="Libellé">
            <input
              value={model.name}
              disabled={busy}
              placeholder="Demande de congé"
              onChange={(event) => apply({ ...model, name: event.target.value })}
              className={`${SMALL_INPUT} w-64`}
            />
          </Field>
          <span className="pb-1.5 text-[11px] text-ink-muted">{versionNote}</span>
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="button" onClick={exportYaml} className={BUTTON}>
            <Download className="h-4 w-4" /> Exporter YAML
          </button>
          <button
            type="button"
            onClick={() => setShowYaml((value) => !value)}
            className={BUTTON}
          >
            <Code2 className="h-4 w-4" />
            {showYaml ? 'Vue visuelle' : 'Voir le YAML'}
          </button>
          <button
            type="button"
            disabled={busy || issues.errors.length > 0}
            onClick={() => setConfirming(true)}
            className={GREEN_BUTTON}
            title={
              issues.errors.length > 0
                ? 'Corrigez les erreurs signalées avant d’importer.'
                : undefined
            }
          >
            <Save className="h-4 w-4" />
            {isEdit ? 'Importer la nouvelle version' : 'Importer le circuit'}
          </button>
        </div>
      </div>

      {confirming && (
        <div className="grid gap-2 rounded-md border border-mfp-yellow bg-mfp-yellow/25 px-3 py-2 text-sm text-ink">
          <p>
            Importer le circuit <span className="font-mono">{model.key}</span> ?{' '}
            {isEdit
              ? currentVersion !== null
                ? `Une version ${currentVersion + 1} sera créée ; la version ${currentVersion} reste inchangée.`
                : 'Une nouvelle version sera créée.'
              : 'La première version sera créée.'}
          </p>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => void importCircuit()}
              disabled={busy}
              className={GREEN_BUTTON}
            >
              <Check className="h-4 w-4" />
              {busy ? 'Import…' : "Confirmer l'import"}
            </button>
            <button type="button" onClick={() => setConfirming(false)} className={BUTTON}>
              Annuler
            </button>
          </div>
        </div>
      )}

      {notice && (
        <p className="rounded-md border border-mfp-green bg-mfp-green/10 px-3 py-2 text-sm text-mfp-green">
          {notice}
        </p>
      )}
      <ErrorNote error={error} />

      {issues.errors.length > 0 && (
        <div className="rounded-md border border-mfp-red/50 bg-mfp-red/10 px-3 py-2 text-xs text-mfp-red">
          <p className="font-medium">
            Import bloqué par {issues.errors.length} erreur
            {issues.errors.length > 1 ? 's' : ''} :
          </p>
          <ul className="mt-1 list-inside list-disc space-y-0.5">
            {issues.errors.slice(0, 6).map((message) => (
              <li key={message}>{message}</li>
            ))}
          </ul>
          {issues.errors.length > 6 && (
            <p className="mt-1">… et {issues.errors.length - 6} autre(s).</p>
          )}
        </div>
      )}
      {issues.warnings.length > 0 && (
        <details className="rounded-md border border-line bg-surface-muted px-3 py-2 text-xs text-ink-muted">
          <summary className="cursor-pointer font-medium text-ink">
            {issues.warnings.length} avertissement{issues.warnings.length > 1 ? 's' : ''}
          </summary>
          <ul className="mt-1 list-inside list-disc space-y-0.5">
            {issues.warnings.map((message) => (
              <li key={message}>{message}</li>
            ))}
          </ul>
        </details>
      )}

      {showYaml ? (
        <div className="workflow-yaml grid gap-2">
          <div className="flex items-center justify-between gap-2">
            <p className="text-xs text-ink-muted">
              YAML généré depuis le modèle. Lecture seule : modifiez le circuit en vue
              visuelle, puis importez.
            </p>
            <button type="button" onClick={() => void copyYaml()} className={BUTTON}>
              {copied ? <Check className="h-4 w-4" /> : <Copy className="h-4 w-4" />}
              {copied ? 'Copié' : 'Copier'}
            </button>
          </div>
          <pre className="max-h-[640px] overflow-auto rounded-md border border-line bg-mfp-dark p-4 font-mono text-xs leading-relaxed text-mfp-light">
            {yaml}
          </pre>
        </div>
      ) : (
        <div className="workflow-editor-grid grid gap-3 xl:grid-cols-[190px_minmax(0,1fr)_350px]">
          <aside className="workflow-palette grid content-start gap-2">
            <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
              Ajouter une étape
            </p>
            {STEP_PRESETS.map((preset) => (
              <button
                key={preset.label}
                type="button"
                onClick={() => addStep(preset)}
                className="grid gap-0.5 rounded-md border border-line-strong bg-surface px-2.5 py-2 text-left hover:border-mfp-green hover:bg-mfp-green/5"
              >
                <span className="flex items-center justify-between gap-2 text-sm text-ink">
                  {preset.label}
                  <Plus className="h-3.5 w-3.5 text-mfp-green" />
                </span>
                <span className="text-[11px] text-ink-muted">{preset.description}</span>
              </button>
            ))}
            <p className="text-[11px] text-ink-muted">
              Sélectionnez une étape avant d’en ajouter une : la transition sera créée
              automatiquement.
            </p>
          </aside>

          <div className="workflow-canvas-scroll"><WorkflowCanvas model={model} selection={selection} onSelect={setSelection} /></div>

          <aside className="workflow-inspector grid min-w-0 content-start gap-3">
            {selectedStep && (
              <StepInspector
                step={selectedStep}
                steps={model.steps}
                variables={model.variables}
                outgoing={model.transitions.filter(
                  (transition) => transition.source === selectedStep.key,
                )}
                onRename={(key) => renameStep(selectedStep.key, key)}
                onPatch={(patch) => updateStep(selectedStep.key, patch)}
                onDelete={() => deleteStep(selectedStep.key)}
                onAddAction={() => addTransition(selectedStep.key)}
                onAddReject={(target) => addRejectTransition(selectedStep.key, target)}
                onSelectAction={(action) =>
                  setSelection({ kind: 'transition', source: selectedStep.key, action })
                }
              />
            )}

            {selection.kind === 'transition' && selectedRoutes.length > 0 && (
              <TransitionInspector
                source={selection.source}
                action={selection.action}
                routes={selectedRoutes}
                steps={model.steps}
                onRenameAction={(next) => renameAction(selection.source, selection.action, next)}
                onSetUi={(ui) => setGroupUi(selection.source, selection.action, ui)}
                onUpdateRoute={updateRoute}
                onDeleteRoute={(index) =>
                  deleteRoute(index, selection.source, selection.action)
                }
                onAddRoute={() => addRoute(selection.source, selection.action)}
                onDeleteGroup={() => deleteGroup(selection.source, selection.action)}
                onSelectStep={(key) => setSelection({ kind: 'step', key })}
                onToggleReject={(enabled) => toggleReject(selection.source, selection.action, enabled)}
                onChooseRejectTarget={(index, shortcut) => chooseRejectTarget(selection.source, selection.action, index, shortcut)}
              />
            )}

            {selection.kind === 'none' && (
              <CircuitSettings model={model} onApply={apply} />
            )}
          </aside>
        </div>
      )}
    </div>
  )
}

function RoleMultiSelect({
  selected,
  onChange,
}: {
  selected: string[]
  onChange: (owners: string[]) => void
}) {
  const institutionalSet = new Set<string>(INSTITUTIONAL_ROLES)
  const nonStandardRoles = selected.filter((role) => !institutionalSet.has(role))

  function toggleRole(role: string): void {
    if (selected.includes(role)) {
      onChange(selected.filter((item) => item !== role))
    } else {
      onChange([...selected, role])
    }
  }

  return (
    <div className="grid gap-2">
      <select
        value=""
        onChange={(event) => {
          const role = event.target.value
          if (role && !selected.includes(role)) {
            onChange([...selected, role])
          }
        }}
        className={SMALL_INPUT}
        aria-label="Sélectionner un rôle institutionnel"
      >
        <option value="">— Sélectionner un rôle dans la liste —</option>
        {INSTITUTIONAL_ROLES.map((role) => (
          <option key={role} value={role} disabled={selected.includes(role)}>
            {role} — {INSTITUTIONAL_ROLE_LABELS[role] ?? role} {selected.includes(role) ? '✓' : ''}
          </option>
        ))}
      </select>

      <div className="grid grid-cols-2 gap-1.5 rounded border border-line bg-surface p-2">
        {INSTITUTIONAL_ROLES.map((role) => {
          const isChecked = selected.includes(role)
          return (
            <label
              key={role}
              className={`flex items-start gap-2 rounded border p-1.5 text-xs cursor-pointer select-none transition-colors ${
                isChecked
                  ? 'border-mfp-green bg-mfp-green/10 text-mfp-green font-medium'
                  : 'border-transparent text-ink hover:bg-surface-muted'
              }`}
            >
              <input
                type="checkbox"
                checked={isChecked}
                onChange={() => toggleRole(role)}
                className="mt-0.5 rounded border-line-strong text-mfp-green focus:ring-mfp-green"
              />
              <span className="grid leading-tight min-w-0">
                <span className="font-mono text-[11px] truncate">{role}</span>
                <span className="text-[9px] text-ink-muted truncate">
                  {INSTITUTIONAL_ROLE_LABELS[role] ?? role}
                </span>
              </span>
            </label>
          )
        })}
      </div>

      {nonStandardRoles.length > 0 && (
        <div className="flex flex-wrap items-center gap-1.5 rounded border border-amber-300/40 bg-amber-500/5 p-1.5">
          <span className="text-[10px] text-amber-700">Rôles importés hors standard :</span>
          {nonStandardRoles.map((role) => (
            <span
              key={role}
              className="inline-flex items-center gap-1 rounded bg-amber-500/10 px-1.5 py-0.5 text-[10px] font-mono text-amber-700 border border-amber-300/30"
            >
              {role}
              <button
                type="button"
                onClick={() => onChange(selected.filter((item) => item !== role))}
                className="hover:text-red-600"
                title={`Retirer ${role}`}
              >
                <X className="h-3 w-3" />
              </button>
            </span>
          ))}
        </div>
      )}

      {selected.length === 0 && (
        <p className="text-[11px] text-amber-600 font-medium">
          ⚠️ Aucun rôle sélectionné : cette étape sera invisible pour les agents et usagers.
        </p>
      )}
    </div>
  )
}

function RequiredDataEditor({
  value,
  variables,
  onChange,
}: {
  value: string[]
  variables: WorkflowVariableModel[]
  onChange: (data: string[]) => void
}) {
  const [draft, setDraft] = useState('')
  const [feedback, setFeedback] = useState<{ type: 'error' | 'success'; message: string } | null>(null)

  const declaredVarsNotSelected = variables.filter(
    (v) => v.key.trim() && !value.includes(v.key.trim()),
  )

  function handleAdd(keyToAdd: string): void {
    const trimmed = keyToAdd.trim()
    if (!trimmed) return
    if (value.includes(trimmed)) {
      setFeedback({ type: 'error', message: `"${trimmed}" est déjà requise.` })
      return
    }
    if (!isValidVariableKeyFormat(trimmed)) {
      setFeedback({
        type: 'error',
        message: 'Format invalide : utilisez camelCase (ex: dateAvis) ou snake_case (ex: date_avis).',
      })
      return
    }
    onChange([...value, trimmed])
    setDraft('')
    setFeedback(null)
  }

  function handleDraftChange(text: string): void {
    setDraft(text)
    const trimmed = text.trim()
    if (!trimmed) {
      setFeedback(null)
      return
    }
    if (value.includes(trimmed)) {
      setFeedback({ type: 'error', message: 'Cette variable est déjà requise.' })
    } else if (!isValidVariableKeyFormat(trimmed)) {
      setFeedback({
        type: 'error',
        message: 'Format invalide : utilisez camelCase (ex: dateAvis) ou snake_case (ex: date_avis).',
      })
    } else {
      setFeedback({ type: 'success', message: 'Format valide (Appuyez sur Entrée ou +)' })
    }
  }

  function handleRemove(keyToRemove: string): void {
    onChange(value.filter((item) => item !== keyToRemove))
  }

  return (
    <div className="grid gap-2">
      <div className="flex flex-wrap gap-1.5 min-h-[32px] items-center rounded border border-line bg-surface p-2">
        {value.length === 0 ? (
          <span className="text-[11px] text-ink-muted">Aucune variable requise.</span>
        ) : (
          value.map((key) => {
            const isValid = isValidVariableKeyFormat(key)
            return (
              <span
                key={key}
                className={`inline-flex items-center gap-1.5 rounded-md px-2 py-0.5 text-xs font-mono transition-colors ${
                  isValid
                    ? 'border border-mfp-green/40 bg-mfp-green/10 text-mfp-green'
                    : 'border border-mfp-red/50 bg-mfp-red/10 text-mfp-red'
                }`}
                title={isValid ? 'Clé valide' : 'Format invalide (doit être camelCase ou snake_case)'}
              >
                {!isValid && <AlertCircle className="h-3 w-3 shrink-0" />}
                <span>{key}</span>
                <button
                  type="button"
                  onClick={() => handleRemove(key)}
                  className="rounded hover:bg-black/10 p-0.5 text-inherit"
                  title={`Retirer ${key}`}
                >
                  <X className="h-3 w-3" />
                </button>
              </span>
            )
          })
        )}
      </div>

      {declaredVarsNotSelected.length > 0 && (
        <select
          value=""
          onChange={(event) => {
            if (event.target.value) {
              handleAdd(event.target.value)
            }
          }}
          className={SMALL_INPUT}
          aria-label="Ajouter une variable déclarée"
        >
          <option value="">+ Ajouter depuis les variables du circuit…</option>
          {declaredVarsNotSelected.map((variable) => (
            <option key={variable.key} value={variable.key}>
              {variable.key} ({variable.type})
            </option>
          ))}
        </select>
      )}

      <div className="grid gap-1">
        <div className="flex items-center gap-1.5">
          <input
            value={draft}
            onChange={(event) => handleDraftChange(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                event.preventDefault()
                handleAdd(draft)
              }
            }}
            placeholder="Nouvelle variable (ex: avisTechnique, date_decision)"
            className={`${SMALL_INPUT} font-mono flex-1`}
          />
          <button
            type="button"
            onClick={() => handleAdd(draft)}
            disabled={!draft.trim() || !isValidVariableKeyFormat(draft.trim()) || value.includes(draft.trim())}
            className={`${BUTTON} text-xs py-1 px-2.5 disabled:opacity-40`}
            title="Ajouter la variable"
          >
            <Plus className="h-3.5 w-3.5" />
          </button>
        </div>
        {feedback && (
          <p
            className={`text-[11px] ${
              feedback.type === 'error' ? 'text-mfp-red' : 'text-mfp-green'
            }`}
          >
            {feedback.message}
          </p>
        )}
      </div>
    </div>
  )
}

function StepInspector({
  step,
  steps,
  variables,
  outgoing,
  onRename,
  onPatch,
  onDelete,
  onAddAction,
  onAddReject,
  onSelectAction,
}: {
  step: WorkflowStepModel
  steps: WorkflowStepModel[]
  variables: WorkflowVariableModel[]
  outgoing: WorkflowTransitionModel[]
  onRename: (key: string) => void
  onPatch: (patch: Partial<WorkflowStepModel>) => void
  onDelete: () => void
  onAddAction: () => void
  onAddReject: (target: string) => void
  onSelectAction: (action: string) => void
}) {
  const actions = [...new Set(outgoing.map((transition) => transition.action))]
  const [showRejectCreator, setShowRejectCreator] = useState(false)
  const [rejectTarget, setRejectTarget] = useState('DEPOT_USAGER')

  const otherSteps = steps.filter(
    (s) => s.key !== step.key && !['DEPOT_USAGER', 'CLOTURE'].includes(s.key),
  )

  return (
    <div className="grid gap-3 rounded-md border border-line bg-surface p-3">
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="text-[10px] font-semibold tracking-wide text-ink-muted uppercase">
            Étape sélectionnée
          </p>
          <p className="font-mono text-xs text-ink">{step.key || '(clé vide)'}</p>
        </div>
        <button
          type="button"
          onClick={onDelete}
          className="rounded p-1 text-ink-muted hover:bg-mfp-red/10 hover:text-mfp-red"
          title="Supprimer l’étape"
        >
          <Trash2 className="h-4 w-4" />
        </button>
      </div>

      <Field label="Clé">
        <input
          value={step.key}
          onChange={(event) => onRename(event.target.value.toUpperCase().replace(/\s+/g, '_'))}
          className={`${SMALL_INPUT} font-mono`}
        />
      </Field>
      <Field label="Libellé">
        <input
          value={step.name}
          onChange={(event) => onPatch({ name: event.target.value })}
          className={SMALL_INPUT}
        />
      </Field>
      <Field label="Type">
        <select
          value={step.type}
          onChange={(event) => onPatch({ type: event.target.value as WorkflowStepType })}
          className={SMALL_INPUT}
        >
          <option value="START">START — initiation</option>
          <option value="TASK">TASK — traitement</option>
          <option value="END">END — clôture</option>
        </select>
      </Field>

      <Field
        label="Rôles responsables"
        hint="Sélectionnez un ou plusieurs rôles institutionnels autorisés."
      >
        <RoleMultiSelect
          selected={step.owners}
          onChange={(owners) => onPatch({ owners })}
        />
      </Field>

      <Field
        label="Données requises à la validation"
        hint="Variables obligatoires pour valider l'étape (format camelCase ou snake_case)."
      >
        <RequiredDataEditor
          value={step.requiredData}
          variables={variables}
          onChange={(requiredData) => onPatch({ requiredData })}
        />
      </Field>

      <ScopeEditor
        scope={step.scope}
        variables={variables}
        onChange={(scope) => onPatch({ scope })}
      />

      <div className="grid gap-1.5 rounded-md border border-blue-200 bg-blue-50/60 p-2.5">
        <p className="text-xs font-semibold text-ink">Consultation documentaire (lecture seule)</p>
        <label className="flex items-start gap-2 text-[11px] text-ink-muted"><input type="checkbox" checked disabled /> Visualiser la fiche de demande et les pièces du catalogue</label>
        <label className="flex items-start gap-2 text-[11px] text-ink-muted"><input type="checkbox" checked disabled /> Prévisualiser le PDF généré ou le projet d’acte</label>
        <label className="flex items-start gap-2 text-[11px] text-ink-muted"><input type="checkbox" checked disabled /> Consulter l’historique et les motifs d’avis</label>
        <p className="text-[10px] text-ink-muted">Ces consultations sont disponibles dans la fiche dossier de l’agent à chaque étape et ne déclenchent aucune transition.</p>
      </div>

      <div className="grid gap-2 border-t border-line pt-3">
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
            Actions sortantes
          </span>
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={onAddAction}
              className={BUTTON}
              title="Ajouter une action standard (ex: VALIDER)"
            >
              <Plus className="h-3.5 w-3.5" /> Action
            </button>
            <button
              type="button"
              onClick={() => setShowRejectCreator((prev) => !prev)}
              className={`${BUTTON} border-mfp-red/40 text-mfp-red hover:bg-mfp-red/5`}
              title="Créer une action de rejet avec RECORD_REJECT"
            >
              <RotateCcw className="h-3.5 w-3.5" /> Rejet
            </button>
          </div>
        </div>

        {showRejectCreator && (
          <div className="grid gap-2.5 rounded-md border border-mfp-red/30 bg-mfp-red/5 p-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-mfp-red flex items-center gap-1.5">
                <RotateCcw className="h-3.5 w-3.5" /> Nouvelle action de REJET
              </span>
              <button
                type="button"
                onClick={() => setShowRejectCreator(false)}
                className="text-ink-muted hover:text-ink"
                title="Fermer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
            <p className="text-[11px] text-ink-muted">
              Configure automatiquement l'action <span className="font-mono font-medium text-ink">REJET</span>, l'effet{' '}
              <span className="font-mono font-semibold text-mfp-red">RECORD_REJECT</span>, la tonalité rouge et le motif obligatoire.
            </p>

            <div className="grid gap-1.5">
              <span className="text-xs font-medium text-ink">Cible du rejet :</span>
              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={() => setRejectTarget('DEPOT_USAGER')}
                  className={`rounded border p-2 text-left text-xs transition-colors ${
                    rejectTarget === 'DEPOT_USAGER'
                      ? 'border-mfp-red bg-mfp-red/10 font-medium text-mfp-red ring-1 ring-mfp-red'
                      : 'border-line bg-surface hover:bg-surface-muted text-ink'
                  }`}
                >
                  <span className="font-mono font-bold block text-xs">DEPOT_USAGER</span>
                  <span className="text-[10px] text-ink-muted leading-tight block mt-0.5">
                    Retour à l'usager
                  </span>
                </button>
                <button
                  type="button"
                  onClick={() => setRejectTarget('CLOTURE')}
                  className={`rounded border p-2 text-left text-xs transition-colors ${
                    rejectTarget === 'CLOTURE'
                      ? 'border-mfp-red bg-mfp-red/10 font-medium text-mfp-red ring-1 ring-mfp-red'
                      : 'border-line bg-surface hover:bg-surface-muted text-ink'
                  }`}
                >
                  <span className="font-mono font-bold block text-xs">CLOTURE</span>
                  <span className="text-[10px] text-ink-muted leading-tight block mt-0.5">
                    Rejet définitif
                  </span>
                </button>
              </div>

              {otherSteps.length > 0 && (
                <div className="mt-1">
                  <span className="text-[10px] text-ink-muted">Ou sélectionner une autre étape cible :</span>
                  <select
                    value={['DEPOT_USAGER', 'CLOTURE'].includes(rejectTarget) ? '' : rejectTarget}
                    onChange={(e) => {
                      if (e.target.value) setRejectTarget(e.target.value)
                    }}
                    className={`${SMALL_INPUT} mt-0.5 w-full`}
                  >
                    <option value="">— Autre étape du circuit —</option>
                    {otherSteps.map((s) => (
                      <option key={s.key} value={s.key}>
                        {s.key} — {s.name || s.type}
                      </option>
                    ))}
                  </select>
                </div>
              )}
            </div>

            <div className="flex items-center justify-end gap-2 pt-1 border-t border-line/40">
              <button
                type="button"
                onClick={() => setShowRejectCreator(false)}
                className={BUTTON}
              >
                Annuler
              </button>
              <button
                type="button"
                onClick={() => {
                  onAddReject(rejectTarget)
                  setShowRejectCreator(false)
                }}
                className="flex items-center gap-1.5 rounded-md bg-mfp-red px-3 py-1.5 text-xs font-medium text-white hover:bg-mfp-red/90"
              >
                <Check className="h-3.5 w-3.5" /> Créer l'action REJET
              </button>
            </div>
          </div>
        )}

        {actions.length === 0 ? (
          <p className="text-xs text-ink-muted">
            Aucune action : cette étape ne peut pas avancer le dossier.
          </p>
        ) : (
          <div className="grid gap-1">
            {actions.map((action) => {
              const routes = outgoing.filter((transition) => transition.action === action)
              const isRejectAction = action.toUpperCase().includes('REJET')
              return (
                <button
                  key={action}
                  type="button"
                  onClick={() => onSelectAction(action)}
                  className={`flex items-center justify-between gap-2 rounded border px-2 py-1.5 text-left text-xs transition-colors ${
                    isRejectAction
                      ? 'border-mfp-red/40 hover:border-mfp-red hover:bg-mfp-red/5'
                      : 'border-line hover:border-mfp-green hover:bg-mfp-green/5'
                  }`}
                >
                  <span className={`font-mono font-medium ${isRejectAction ? 'text-mfp-red' : 'text-ink'}`}>
                    {action}
                  </span>
                  <span className="text-ink-muted text-[11px]">
                    {routes.length} route{routes.length > 1 ? 's' : ''}
                  </span>
                </button>
              )
            })}
          </div>
        )}
        <p className="text-[11px] text-ink-muted">
          Une même action peut mener à plusieurs étapes : les routes partagent alors le
          même bouton et la même présentation.
        </p>
      </div>
    </div>
  )
}

function ScopeEditor({
  scope,
  variables,
  onChange,
}: {
  scope: StepScope | null
  variables: WorkflowVariableModel[]
  onChange: (scope: StepScope | null) => void
}) {
  const mode: ScopeMode = scope?.mode ?? 'INHERITED'

  function chooseMode(next: ScopeMode): void {
    if (next === 'INHERITED') {
      onChange(null)
      return
    }
    if (next === 'STATIC') {
      onChange({
        mode: 'STATIC',
        direction: scope?.direction ?? '',
        bureau: scope?.bureau ?? '',
      })
      return
    }
    onChange({
      mode: 'PAYLOAD_DYNAMIC',
      directionExpression: scope?.directionExpression ?? '',
      bureauExpression: scope?.bureauExpression ?? '',
    })
  }

  return (
    <div className="grid gap-2 rounded-md border border-line p-2">
      <div>
        <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
          Périmètre de traitement
        </p>
        <p className="mt-0.5 text-[11px] text-ink-muted">
          Le moteur utilise ce périmètre pour filtrer la bannette et vérifier le droit
          d’agir sur le dossier.
        </p>
      </div>
      <div className="grid grid-cols-3 gap-1">
        {(
          [
            ['INHERITED', 'Hérité'],
            ['STATIC', 'Statique'],
            ['PAYLOAD_DYNAMIC', 'Dynamique'],
          ] as const
        ).map(([value, label]) => (
          <button
            key={value}
            type="button"
            onClick={() => chooseMode(value)}
            aria-pressed={mode === value}
            className={
              mode === value
                ? 'rounded border border-mfp-green bg-mfp-green/10 px-1 py-1 text-[11px] font-medium text-mfp-green'
                : 'rounded border border-line px-1 py-1 text-[11px] text-ink hover:bg-surface-muted'
            }
          >
            {label}
          </button>
        ))}
      </div>
      {scope === null && (
        <p className="text-[11px] text-ink-muted">
          Aucun bloc <span className="font-mono">scope:</span> n’est émis : le périmètre est
          hérité.
        </p>
      )}
      {scope?.mode === 'INHERITED' && (
        <p className="text-[11px] text-ink-muted">
          Bloc explicite <span className="font-mono">scope: INHERITED</span> conservé.{' '}
          <button
            type="button"
            onClick={() => onChange(null)}
            className="underline hover:text-ink"
          >
            Omettre le bloc
          </button>
        </p>
      )}
      {scope?.mode === 'STATIC' && (
        <div className="grid gap-2">
          <Field label="Direction" hint="Code de la direction destinataire.">
            <input
              value={scope.direction ?? ''}
              onChange={(event) => onChange({ ...scope, direction: event.target.value })}
              placeholder="DGFP"
              className={`${SMALL_INPUT} font-mono`}
            />
          </Field>
          <Field label="Bureau (facultatif)">
            <input
              value={scope.bureau ?? ''}
              onChange={(event) => onChange({ ...scope, bureau: event.target.value })}
              placeholder="BUREAU_ACTES"
              className={`${SMALL_INPUT} font-mono`}
            />
          </Field>
        </div>
      )}
      {scope?.mode === 'PAYLOAD_DYNAMIC' && (
        <div className="grid gap-2">
          <ExpressionField
            label="Expression de direction"
            value={scope.directionExpression ?? ''}
            variables={variables}
            onChange={(value) => onChange({ ...scope, directionExpression: value })}
          />
          <ExpressionField
            label="Expression de bureau (facultatif)"
            value={scope.bureauExpression ?? ''}
            variables={variables}
            onChange={(value) => onChange({ ...scope, bureauExpression: value })}
          />
        </div>
      )}
    </div>
  )
}

function ExpressionField({
  label,
  value,
  variables,
  onChange,
}: {
  label: string
  value: string
  variables: WorkflowVariableModel[]
  onChange: (value: string) => void
}) {
  const key = variableKeyFromExpression(value)
  const known = key !== null && variables.some((variable) => variable.key === key)
  const [advanced, setAdvanced] = useState(value.trim() !== '' && !known)

  return (
    <div className="grid gap-1">
      <span className="text-xs text-ink-muted">{label}</span>
      {advanced || variables.length === 0 ? (
        <div className="grid gap-1">
          <input
            value={value}
            onChange={(event) => onChange(event.target.value)}
            placeholder="#variables['directionDestinataire']"
            className={`${SMALL_INPUT} font-mono`}
          />
          <div className="flex items-center justify-between gap-2">
            <span className="text-[10px] text-ink-muted">
              Expression SpEL (garde-fous serveur appliqués).
            </span>
            {variables.length > 0 && (
              <button
                type="button"
                onClick={() => setAdvanced(false)}
                className="text-[10px] underline hover:text-ink"
              >
                Choisir une variable
              </button>
            )}
          </div>
        </div>
      ) : (
        <div className="grid gap-1">
          <select
            value={known ? (key ?? '') : ''}
            onChange={(event) => {
              if (event.target.value === '__raw__') {
                setAdvanced(true)
                return
              }
              onChange(
                event.target.value === '' ? '' : expressionForVariable(event.target.value),
              )
            }}
            className={SMALL_INPUT}
          >
            <option value="">— choisir une variable —</option>
            {variables.map((variable) => (
              <option key={variable.key} value={variable.key}>
                {variable.key} ({variable.type})
              </option>
            ))}
            <option value="__raw__">Expression avancée…</option>
          </select>
          <span className="text-[10px] text-ink-muted">
            Produit <span className="font-mono">#variables['clé']</span>.
          </span>
        </div>
      )}
    </div>
  )
}

function TransitionInspector({
  source,
  action,
  routes,
  steps,
  onRenameAction,
  onSetUi,
  onUpdateRoute,
  onDeleteRoute,
  onAddRoute,
  onDeleteGroup,
  onSelectStep,
  onToggleReject,
  onChooseRejectTarget,
}: {
  source: string
  action: string
  routes: { transition: WorkflowTransitionModel; index: number }[]
  steps: WorkflowStepModel[]
  onRenameAction: (action: string) => void
  onSetUi: (ui: TransitionUi) => void
  onUpdateRoute: (index: number, patch: Partial<WorkflowTransitionModel>) => void
  onDeleteRoute: (index: number) => void
  onAddRoute: () => void
  onDeleteGroup: () => void
  onSelectStep: (key: string) => void
  onToggleReject: (enabled: boolean) => void
  onChooseRejectTarget: (index: number, shortcut: 'DEPOT_USAGER' | 'CLOTURE') => void
}) {
  const first = routes[0]?.transition
  if (!first) {
    return null
  }
  const ui = first.ui
  const comment: TransitionComment = ui.comment ?? { required: false, choices: [] }
  const rejectEnabled = routes.some((route) => route.transition.effects.some((effect) => effectType(effect) === 'RECORD_REJECT'))

  function setUi(patch: Partial<TransitionUi>): void {
    onSetUi({ ...ui, ...patch })
  }

  function setComment(patch: Partial<TransitionComment>): void {
    setUi({ comment: { ...comment, ...patch } })
  }

  return (
    <div className="grid gap-3 rounded-md border border-line bg-surface p-3">
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="text-[10px] font-semibold tracking-wide text-ink-muted uppercase">
            Bouton de transition
          </p>
          <button
            type="button"
            onClick={() => onSelectStep(source)}
            className="font-mono text-xs text-mfp-green underline"
          >
            {source}
          </button>
        </div>
        <button
          type="button"
          onClick={onDeleteGroup}
          className="rounded p-1 text-ink-muted hover:bg-mfp-red/10 hover:text-mfp-red"
          title="Supprimer l’action"
        >
          <Trash2 className="h-4 w-4" />
        </button>
      </div>

      <Field label="Action">
        <input
          list={`transition-actions-${source}`}
          value={action}
          onChange={(event) => onRenameAction(event.target.value.toUpperCase())}
          className={`${SMALL_INPUT} font-mono`}
          placeholder="VALIDER"
        />
        <datalist id={`transition-actions-${source}`}>
          {['VALIDER', 'TRANSMETTRE', 'REJETER'].map((suggestion) => <option key={suggestion} value={suggestion} />)}
        </datalist>
      </Field>

      <label className="flex items-center gap-2 rounded border border-mfp-red/30 bg-mfp-red/5 p-2 text-xs font-medium text-ink">
        <input
          type="checkbox"
          checked={rejectEnabled}
          onChange={(event) => onToggleReject(event.target.checked)}
        />
        C’est une action de rejet
      </label>

      {rejectEnabled && (
        <div className="grid gap-1.5 rounded border border-mfp-red/30 bg-mfp-red/5 p-2 text-xs">
          <div className="flex items-center justify-between">
            <span className="font-semibold text-mfp-red flex items-center gap-1.5">
              <RotateCcw className="h-3.5 w-3.5" /> Action de rejet
            </span>
            <span className="font-mono text-[10px] text-mfp-red font-semibold">RECORD_REJECT</span>
          </div>
          <p className="text-[11px] text-ink-muted">
            L’effet est appliqué à toutes les routes, et <code>motif_rejet</code> est ajouté aux données requises de l’étape source.
          </p>
        </div>
      )}
      <Field label="Libellé du bouton" hint="80 caractères maximum. Vide = action brute.">
        <input
          value={ui.label ?? ''}
          maxLength={80}
          onChange={(event) => setUi({ label: event.target.value })}
          placeholder={action}
          className={SMALL_INPUT}
        />
      </Field>
      <div className="grid grid-cols-2 gap-2">
        <Field label="Tonalité">
          <select
            value={rejectEnabled ? 'danger' : ui.tone ?? ''}
            onChange={(event) => setUi({ tone: event.target.value || undefined })}
            disabled={rejectEnabled}
            className={SMALL_INPUT}
          >
            <option value="">Automatique</option>
            {WORKFLOW_TONES.map((tone) => (
              <option key={tone.value} value={tone.value}>
                {tone.label}
              </option>
            ))}
          </select>
        </Field>
        <Field label="Confirmation">
          <input
            value={ui.confirm ?? ''}
            maxLength={200}
            onChange={(event) => setUi({ confirm: event.target.value })}
            placeholder="Confirmer l’action ?"
            className={SMALL_INPUT}
          />
        </Field>
      </div>
      <div className="grid gap-2 rounded border border-line p-2">
        <label className="flex items-center gap-2 text-xs text-ink">
          <input
            type="checkbox"
            checked={comment.required}
            onChange={(event) => setComment({ required: event.target.checked })}
          />
          Commentaire obligatoire
        </label>
        <Field
          label="Motifs proposés"
          hint="Un motif par ligne. Ils sont proposés dans la modale de commentaire."
        >
          <textarea
            value={comment.choices.join('\n')}
            rows={3}
            onChange={(event) => setComment({ choices: splitLines(event.target.value) })}
            className={`${SMALL_INPUT} font-mono`}
          />
        </Field>
        {action.trim().toUpperCase() === 'IMPUTER' && (
          <label className="flex items-center gap-2 text-xs text-ink">
            <input
              type="checkbox"
              checked={ui.imputation === true}
              onChange={(event) => setUi({ imputation: event.target.checked || undefined })}
            />
            Ouvrir la modale d’imputation
          </label>
        )}
      </div>

      <div className="grid gap-2 border-t border-line pt-3">
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
            Routes
          </span>
          <button type="button" onClick={onAddRoute} className={BUTTON}>
            <Plus className="h-3.5 w-3.5" /> Route
          </button>
        </div>
        {routes.map(({ transition, index }, position) => (
          <div key={index} className="grid gap-2 rounded border border-line p-2">
            <div className="flex items-center justify-between">
              <span className="text-[10px] font-semibold tracking-wide text-ink-muted uppercase">
                Route {position + 1}
              </span>
              <button
                type="button"
                onClick={() => onDeleteRoute(index)}
                className="rounded p-0.5 text-ink-muted hover:bg-mfp-red/10 hover:text-mfp-red"
                title="Supprimer la route"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
            <Field label="Cible">
              <select
                value={transition.target}
                onChange={(event) => onUpdateRoute(index, { target: event.target.value })}
                className={SMALL_INPUT}
              >
                {steps.map((step) => (
                  <option key={step.key} value={step.key}>
                    {step.key} — {step.name || step.type}
                  </option>
                ))}
                {Object.entries(VIRTUAL_TARGET_LABELS).map(([target, label]) => (
                  <option key={target} value={target}>
                    {target} — {label}
                  </option>
                ))}
              </select>
            </Field>
            <div className="flex items-center gap-1.5 -mt-1">
              <span className="text-[10px] text-ink-muted">Cible de rejet :</span>
              <button
                type="button"
                onClick={() => onChooseRejectTarget(index, 'DEPOT_USAGER')}
                title="Retour à l’usager pour régularisation"
                className={`rounded border px-1.5 py-0.5 text-[10px] font-mono transition-colors ${
                  transition.target === 'DEPOT_USAGER'
                    ? 'border-mfp-red bg-mfp-red/10 text-mfp-red font-medium'
                    : 'border-line hover:bg-surface-muted text-ink'
                }`}
              >
                DEPOT_USAGER · Régularisation
              </button>
              <button
                type="button"
                onClick={() => onChooseRejectTarget(index, 'CLOTURE')}
                title="Clôture du dossier en rejet définitif"
                className={`rounded border px-1.5 py-0.5 text-[10px] font-mono transition-colors ${
                  transition.target === 'CLOTURE'
                    ? 'border-mfp-red bg-mfp-red/10 text-mfp-red font-medium'
                    : 'border-line hover:bg-surface-muted text-ink'
                }`}
              >
                CLOTURE · Rejet définitif
              </button>
            </div>
            <Field label="Condition (facultative)" hint="Expression SpEL évaluée avant la cible.">
              <input
                value={transition.condition}
                onChange={(event) => onUpdateRoute(index, { condition: event.target.value })}
                placeholder="#variables['accord'] == true"
                className={`${SMALL_INPUT} font-mono`}
              />
            </Field>
            <label className="flex items-center gap-2 text-xs text-ink">
              <input
                type="checkbox"
                checked={transition.setsHandler}
                onChange={(event) =>
                  onUpdateRoute(index, { setsHandler: event.target.checked })
                }
              />
              Pose le responsable du traitement (setsHandler)
            </label>
            <div className="grid gap-1 rounded border border-line p-2">
              <span className="text-[10px] font-semibold tracking-wide text-ink-muted uppercase">Effets de la transition</span>
              <div className="grid gap-1 sm:grid-cols-2">
                {WORKFLOW_EFFECTS.map((effectName) => {
                  const checked = transition.effects.some((effect) => effectType(effect) === effectName)
                  return <label key={effectName} className="flex items-center gap-2 text-[10px] text-ink">
                    <input type="checkbox" checked={checked} onChange={(event) => {
                      const effects = event.target.checked
                        ? [...transition.effects, effectName === 'CREER_ENFANT' ? { type: effectName, params: { workflowKey: '', startStep: 'START' } } : effectName]
                        : transition.effects.filter((effect) => effectType(effect) !== effectName)
                      onUpdateRoute(index, { effects, ...(effectName === 'SET_HANDLER' ? { setsHandler: event.target.checked } : {}) })
                    }} />
                    {effectName}
                  </label>
                })}
              </div>
              {transition.effects.some((effect) => effectType(effect) === 'CREER_ENFANT') && <div className="grid grid-cols-2 gap-2"><Field label="Clé du workflow enfant">
                <input value={String(effectParams(transition.effects.find((effect) => effectType(effect) === 'CREER_ENFANT')!).workflowKey ?? '')} onChange={(event) => {
                  const effects = transition.effects.map((effect) => effectType(effect) === 'CREER_ENFANT' && typeof effect !== 'string' ? { type: effect.type, params: { ...effectParams(effect), workflowKey: event.target.value } } : effect)
                  onUpdateRoute(index, { effects })
                }} className={`${SMALL_INPUT} font-mono`} placeholder="PROJET_LETTRE" />
              </Field><Field label="Étape de départ enfant">
                <input value={String(effectParams(transition.effects.find((effect) => effectType(effect) === 'CREER_ENFANT')!).startStep ?? 'START')} onChange={(event) => {
                  const effects = transition.effects.map((effect) => effectType(effect) === 'CREER_ENFANT' && typeof effect !== 'string' ? { type: effect.type, params: { ...effectParams(effect), startStep: event.target.value } } : effect)
                  onUpdateRoute(index, { effects })
                }} className={`${SMALL_INPUT} font-mono`} placeholder="START" />
              </Field></div>}
              <span className="text-[9px] text-ink-muted">Les paramètres existants restent préservés. Les effets de génération nécessitent un bloc document configuré.</span>
            </div>
          </div>
        ))}
        <p className="text-[11px] text-ink-muted">
          Les routes d’une même action sont évaluées dans l’ordre ; la première condition
          vraie l’emporte.
        </p>
      </div>
    </div>
  )
}

function CircuitSettings({
  model,
  onApply,
}: {
  model: WorkflowModel
  onApply: (model: WorkflowModel) => void
}) {
  const settings = model.settings
  const document = model.document
  const stamp = (document.stamp ?? {}) as Record<string, unknown>
  const verification = (document.verification ?? {}) as Record<string, unknown>

  function patchSettings(patch: Partial<WorkflowModel['settings']>): void {
    onApply({ ...model, settings: { ...settings, ...patch } })
  }

  return (
    <div className="grid gap-3 rounded-md border border-line bg-surface p-3">
      <div>
        <p className="text-[10px] font-semibold tracking-wide text-ink-muted uppercase">
          Circuit
        </p>
        <p className="text-xs text-ink-muted">
          Sélectionnez une étape ou une flèche pour l’éditer. Les paramètres ci-dessous
          s’appliquent à tout le circuit.
        </p>
      </div>

      <div className="grid gap-2 rounded border border-line p-2">
        <p className="text-xs font-semibold text-ink">Paramètres</p>
        <div className="grid grid-cols-2 gap-2">
          <Field label="Dossiers actifs / initiateur">
            <input
              type="number"
              min={1}
              value={settings.maxActiveInstancesPerInitiator ?? ''}
              onChange={(event) =>
                patchSettings({
                  maxActiveInstancesPerInitiator:
                    event.target.value === '' ? undefined : Number(event.target.value),
                })
              }
              className={SMALL_INPUT}
            />
          </Field>
          <Field label="Dossiers actifs / type">
            <input
              type="number"
              min={1}
              value={settings.maxActiveInstancesPerType ?? ''}
              onChange={(event) =>
                patchSettings({
                  maxActiveInstancesPerType:
                    event.target.value === '' ? undefined : Number(event.target.value),
                })
              }
              className={SMALL_INPUT}
            />
          </Field>
        </div>
        <Field label="Reprise après rejet">
          <select
            value={settings.resumeStrategyDefault ?? ''}
            onChange={(event) =>
              patchSettings({ resumeStrategyDefault: event.target.value || undefined })
            }
            className={SMALL_INPUT}
          >
            <option value="">Par défaut (FROM_START)</option>
            <option value="FROM_START">FROM_START — reprendre au début</option>
            <option value="FROM_REJECTING_STEP">
              FROM_REJECTING_STEP — reprendre à l’étape de rejet
            </option>
          </select>
        </Field>
        <div className="grid gap-1">
          <div className="flex items-center justify-between">
            <span className="text-xs text-ink-muted">Plafonds par rôle</span>
            <button
              type="button"
              onClick={() =>
                patchSettings({
                  activeInstanceLimits: [
                    ...settings.activeInstanceLimits,
                    { role: '', maxPerType: undefined, maxPerInitiator: undefined },
                  ],
                })
              }
              className="rounded border border-line-strong px-1.5 py-0.5 text-[11px] hover:bg-surface-muted"
            >
              + Plafond
            </button>
          </div>
          {settings.activeInstanceLimits.map((limit, index) => (
            <div key={index} className="grid grid-cols-[1fr_60px_60px_auto] items-center gap-1">
              <input
                value={limit.role}
                placeholder="ROLE"
                onChange={(event) =>
                  patchSettings({
                    activeInstanceLimits: settings.activeInstanceLimits.map((item, position) =>
                      position === index ? { ...item, role: event.target.value } : item,
                    ),
                  })
                }
                className={`${SMALL_INPUT} font-mono`}
              />
              <input
                type="number"
                min={1}
                value={limit.maxPerType ?? ''}
                placeholder="type"
                onChange={(event) =>
                  patchSettings({
                    activeInstanceLimits: settings.activeInstanceLimits.map((item, position) =>
                      position === index
                        ? {
                            ...item,
                            maxPerType:
                              event.target.value === '' ? undefined : Number(event.target.value),
                          }
                        : item,
                    ),
                  })
                }
                className={SMALL_INPUT}
              />
              <input
                type="number"
                min={1}
                value={limit.maxPerInitiator ?? ''}
                placeholder="init."
                onChange={(event) =>
                  patchSettings({
                    activeInstanceLimits: settings.activeInstanceLimits.map((item, position) =>
                      position === index
                        ? {
                            ...item,
                            maxPerInitiator:
                              event.target.value === '' ? undefined : Number(event.target.value),
                          }
                        : item,
                    ),
                  })
                }
                className={SMALL_INPUT}
              />
              <button
                type="button"
                onClick={() =>
                  patchSettings({
                    activeInstanceLimits: settings.activeInstanceLimits.filter(
                      (_item, position) => position !== index,
                    ),
                  })
                }
                className="rounded p-0.5 text-ink-muted hover:text-mfp-red"
                title="Supprimer le plafond"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
          ))}
        </div>
        {Object.keys(settings.extra).length > 0 && (
          <p className="text-[11px] text-ink-muted">
            Paramètres avancés conservés :{' '}
            <span className="font-mono">{Object.keys(settings.extra).join(', ')}</span>.
          </p>
        )}
      </div>

      <div className="grid gap-2 rounded border border-line p-2">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold text-ink">Variables</p>
          <button
            type="button"
            onClick={() =>
              onApply({
                ...model,
                variables: [...model.variables, { key: '', type: 'string', required: false }],
              })
            }
            className="rounded border border-line-strong px-1.5 py-0.5 text-[11px] hover:bg-surface-muted"
          >
            + Variable
          </button>
        </div>
        {model.variables.length === 0 && (
          <p className="text-[11px] text-ink-muted">Aucune variable déclarée.</p>
        )}
        {model.variables.map((variable, index) => (
          <div key={index} className="grid grid-cols-[1fr_86px_auto_auto] items-center gap-1">
            <input
              value={variable.key}
              placeholder="cle"
              onChange={(event) =>
                onApply({
                  ...model,
                  variables: model.variables.map((item, position) =>
                    position === index ? { ...item, key: event.target.value } : item,
                  ),
                })
              }
              className={`${SMALL_INPUT} font-mono`}
            />
            <select
              value={variable.type}
              onChange={(event) =>
                onApply({
                  ...model,
                  variables: model.variables.map((item, position) =>
                    position === index ? { ...item, type: event.target.value } : item,
                  ),
                })
              }
              className={SMALL_INPUT}
            >
              {['string', 'number', 'boolean', 'date'].map((type) => (
                <option key={type} value={type}>
                  {type}
                </option>
              ))}
            </select>
            <label className="flex items-center gap-1 text-[11px] text-ink-muted">
              <input
                type="checkbox"
                checked={variable.required}
                onChange={(event) =>
                  onApply({
                    ...model,
                    variables: model.variables.map((item, position) =>
                      position === index
                        ? { ...item, required: event.target.checked }
                        : item,
                    ),
                  })
                }
              />
              requis
            </label>
            <button
              type="button"
              onClick={() =>
                onApply({
                  ...model,
                  variables: model.variables.filter((_item, position) => position !== index),
                })
              }
              className="rounded p-0.5 text-ink-muted hover:text-mfp-red"
              title="Supprimer la variable"
            >
              <Trash2 className="h-3.5 w-3.5" />
            </button>
          </div>
        ))}
      </div>

      <div className="grid gap-2 rounded border border-line p-2">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold text-ink">Points d’entrée</p>
          <button
            type="button"
            onClick={() =>
              onApply({
                ...model,
                entryPoints: [
                  ...model.entryPoints,
                  { role: '', startStepKey: '', condition: '' },
                ],
              })
            }
            className="rounded border border-line-strong px-1.5 py-0.5 text-[11px] hover:bg-surface-muted"
          >
            + Entrée
          </button>
        </div>
        {model.entryPoints.length === 0 && (
          <p className="text-[11px] text-ink-muted">
            Aucun point d’entrée : tout rôle autorisé par le circuit peut démarrer.
          </p>
        )}
        {model.entryPoints.map((entry, index) => (
          <div key={index} className="grid gap-1 rounded border border-line p-2">
            <div className="grid grid-cols-[1fr_auto] gap-1">
              <input
                value={entry.role}
                placeholder="ROLE"
                onChange={(event) =>
                  onApply({
                    ...model,
                    entryPoints: model.entryPoints.map((item, position) =>
                      position === index ? { ...item, role: event.target.value } : item,
                    ),
                  })
                }
                className={`${SMALL_INPUT} font-mono`}
              />
              <button
                type="button"
                onClick={() =>
                  onApply({
                    ...model,
                    entryPoints: model.entryPoints.filter(
                      (_item, position) => position !== index,
                    ),
                  })
                }
                className="rounded p-0.5 text-ink-muted hover:text-mfp-red"
                title="Supprimer le point d’entrée"
              >
                <Trash2 className="h-3.5 w-3.5" />
              </button>
            </div>
            <select
              value={entry.startStepKey}
              onChange={(event) =>
                onApply({
                  ...model,
                  entryPoints: model.entryPoints.map((item, position) =>
                    position === index ? { ...item, startStepKey: event.target.value } : item,
                  ),
                })
              }
              className={SMALL_INPUT}
            >
              <option value="">— étape de départ —</option>
              {model.steps.map((step) => (
                <option key={step.key} value={step.key}>
                  {step.key} — {step.name || step.type}
                </option>
              ))}
            </select>
            <input
              value={entry.condition}
              placeholder="Condition SpEL (facultative)"
              onChange={(event) =>
                onApply({
                  ...model,
                  entryPoints: model.entryPoints.map((item, position) =>
                    position === index ? { ...item, condition: event.target.value } : item,
                  ),
                })
              }
              className={`${SMALL_INPUT} font-mono`}
            />
          </div>
        ))}
      </div>

      <div className="grid gap-3 rounded border border-line p-3">
        <div>
          <p className="text-xs font-semibold text-ink">Document final & vérification</p>
          <p className="mt-1 text-[10px] text-ink-muted">Ces options génèrent le bloc document du YAML v2, attaché au workflow.</p>
        </div>
        <Field label="Identifiant du modèle DOCX">
          <input value={String(document.templateId ?? '')} onChange={(event) => onApply({ ...model, document: { ...document, templateId: event.target.value || undefined } })} className={`${SMALL_INPUT} font-mono`} placeholder="UUID du modèle importé" />
        </Field>
        <div className="grid grid-cols-2 gap-2">
          <Field label="Masque de numérotation">
            <input value={String(document.numberPattern ?? '')} onChange={(event) => onApply({ ...model, document: { ...document, numberPattern: event.target.value || undefined } })} className={`${SMALL_INPUT} font-mono`} placeholder="ACTE-{YYYY}-{DIRECTION}-{SEQ:4}" />
          </Field>
          <Field label="Périmètre de numérotation">
            <input value={String(document.numberScope ?? '')} onChange={(event) => onApply({ ...model, document: { ...document, numberScope: event.target.value || undefined } })} className={`${SMALL_INPUT} font-mono`} placeholder="DGFP" />
          </Field>
        </div>
        <div className="grid gap-2 rounded border border-line p-2">
          <label className="flex items-center gap-2 text-xs"><input type="checkbox" checked={stamp.enabled === true} onChange={(event) => onApply({ ...model, document: { ...document, stamp: { ...stamp, enabled: event.target.checked } } })} />Activer le cachet</label>
          {stamp.enabled === true && <div className="grid grid-cols-2 gap-2"><Field label="Clé image du cachet"><input value={String(stamp.imageKey ?? '')} onChange={(event) => onApply({ ...model, document: { ...document, stamp: { ...stamp, imageKey: event.target.value || undefined } } })} className={SMALL_INPUT} placeholder="tampon-ministeriel" /></Field><Field label="Position"><select value={String(stamp.position ?? 'bottom-right')} onChange={(event) => onApply({ ...model, document: { ...document, stamp: { ...stamp, position: event.target.value } } })} className={SMALL_INPUT}>{['top-left','top-right','bottom-left','bottom-right'].map((value) => <option key={value}>{value}</option>)}</select></Field><Field label="Étape de cachet"><select value={String(stamp.stepKey ?? '')} onChange={(event) => onApply({ ...model, document: { ...document, stamp: { ...stamp, stepKey: event.target.value || undefined } } })} className={SMALL_INPUT}><option value="">Étape END</option>{model.steps.map((step) => <option key={step.key} value={step.key}>{step.key}</option>)}</select></Field></div>}
        </div>
        <div className="grid gap-2 rounded border border-line p-2">
          <label className="flex items-center gap-2 text-xs"><input type="checkbox" checked={verification.enabled === true} onChange={(event) => onApply({ ...model, document: { ...document, verification: { ...verification, enabled: event.target.checked } } })} />Activer la vérification publique par QR code</label>
          {verification.enabled === true && <Field label="Position du QR code"><select value={String(verification.position ?? 'bottom-right')} onChange={(event) => onApply({ ...model, document: { ...document, verification: { ...verification, position: event.target.value } } })} className={SMALL_INPUT}>{['top-left','top-right','bottom-left','bottom-right'].map((value) => <option key={value}>{value}</option>)}</select></Field>}
        </div>
      </div>
    </div>
  )
}
