import {
  ArrowLeft,
  Check,
  Code2,
  Copy,
  Plus,
  Save,
  Trash2,
  X,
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
  type ScopeMode,
  type StepScope,
  type TransitionComment,
  type TransitionUi,
  type WorkflowModel,
  type WorkflowStepModel,
  type WorkflowStepType,
  type WorkflowTransitionModel,
  type WorkflowVariableModel,
} from './workflowCompiler'

const SMALL_INPUT =
  'rounded border border-line-strong bg-surface px-2 py-1 text-xs text-ink focus:border-mfp-green focus:outline-none'
const BUTTON =
  'flex items-center gap-1.5 rounded-md border border-line-strong px-3 py-1.5 text-sm text-ink hover:bg-surface-muted disabled:opacity-50'
const GREEN_BUTTON =
  'flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50'

const DEV_ROLES = [
  'AGENT_BUREAU',
  'AGENT_TRAITEMENT',
  'CHEF_BUREAU',
  'CHEF_DIVISION',
  'CITOYEN',
  'DGFP',
  'DLEC',
  'DPB',
  'DPR',
  'DS',
  'MINISTRE',
  'NUMEROTEUR',
  'SG',
  'SGG',
  'SG_CABINET',
  'S_VISA',
]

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
    description: 'TASK — validation du chef de division',
    type: 'TASK',
    baseKey: 'VALIDATION',
    owners: ['CHEF_DIVISION'],
  },
  {
    label: 'Signature',
    description: 'TASK — signature DGFP',
    type: 'TASK',
    baseKey: 'SIGNATURE',
    owners: ['DGFP'],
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

function splitComma(value: string): string[] {
  return value.split(',').map((item) => item.trim())
}

function splitLines(value: string): string[] {
  return value.split('\n').map((item) => item.trim())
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
          ui: {},
        },
      ],
    })
    setSelection({ kind: 'transition', source, action })
  }

  function renameAction(source: string, action: string, nextAction: string): void {
    const group = model.transitions.filter(
      (transition) => transition.source === source && transition.action === action,
    )
    const nextUi: TransitionUi =
      nextAction.trim().toUpperCase() === 'IMPUTER'
        ? (group[0]?.ui ?? {})
        : { ...(group[0]?.ui ?? {}), imputation: undefined }
    apply({
      ...model,
      transitions: model.transitions.map((transition) =>
        transition.source === source && transition.action === action
          ? { ...transition, action: nextAction, ui: nextUi }
          : transition,
      ),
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
    <div className="grid gap-3">
      <div className="flex flex-wrap items-end justify-between gap-3 border-b border-line pb-3">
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
        <div className="grid gap-2">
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
        <div className="grid gap-3 xl:grid-cols-[190px_minmax(0,1fr)_350px]">
          <aside className="grid content-start gap-2">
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

          <WorkflowCanvas model={model} selection={selection} onSelect={setSelection} />

          <aside className="grid min-w-0 content-start gap-3">
            {selectedStep && (
              <StepInspector
                step={selectedStep}
                variables={model.variables}
                outgoing={model.transitions.filter(
                  (transition) => transition.source === selectedStep.key,
                )}
                onRename={(key) => renameStep(selectedStep.key, key)}
                onPatch={(patch) => updateStep(selectedStep.key, patch)}
                onDelete={() => deleteStep(selectedStep.key)}
                onAddAction={() => addTransition(selectedStep.key)}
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

function StepInspector({
  step,
  variables,
  outgoing,
  onRename,
  onPatch,
  onDelete,
  onAddAction,
  onSelectAction,
}: {
  step: WorkflowStepModel
  variables: WorkflowVariableModel[]
  outgoing: WorkflowTransitionModel[]
  onRename: (key: string) => void
  onPatch: (patch: Partial<WorkflowStepModel>) => void
  onDelete: () => void
  onAddAction: () => void
  onSelectAction: (action: string) => void
}) {
  const actions = [...new Set(outgoing.map((transition) => transition.action))]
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
        hint="Séparés par des virgules. Le rôle ADMIN est interdit."
      >
        <input
          value={step.owners.join(', ')}
          list="workflow-roles"
          placeholder="AGENT_TRAITEMENT"
          onChange={(event) => onPatch({ owners: splitComma(event.target.value) })}
          className={`${SMALL_INPUT} font-mono`}
        />
        <datalist id="workflow-roles">
          {DEV_ROLES.map((role) => (
            <option key={role} value={role} />
          ))}
        </datalist>
      </Field>
      <Field
        label="Données requises à la validation"
        hint="Clés de variables déclarées, séparées par des virgules."
      >
        <input
          value={step.requiredData.join(', ')}
          onChange={(event) => onPatch({ requiredData: splitComma(event.target.value) })}
          className={`${SMALL_INPUT} font-mono`}
        />
      </Field>

      <ScopeEditor
        scope={step.scope}
        variables={variables}
        onChange={(scope) => onPatch({ scope })}
      />

      <div className="grid gap-2 border-t border-line pt-3">
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
            Actions sortantes
          </span>
          <button type="button" onClick={onAddAction} className={BUTTON}>
            <Plus className="h-3.5 w-3.5" /> Action
          </button>
        </div>
        {actions.length === 0 ? (
          <p className="text-xs text-ink-muted">
            Aucune action : cette étape ne peut pas avancer le dossier.
          </p>
        ) : (
          <div className="grid gap-1">
            {actions.map((action) => {
              const routes = outgoing.filter((transition) => transition.action === action)
              return (
                <button
                  key={action}
                  type="button"
                  onClick={() => onSelectAction(action)}
                  className="flex items-center justify-between gap-2 rounded border border-line px-2 py-1.5 text-left text-xs hover:border-mfp-green hover:bg-mfp-green/5"
                >
                  <span className="font-mono text-ink">{action}</span>
                  <span className="text-ink-muted">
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
          Configuration enregistrée avec le circuit. Le moteur ne l’applique pas encore
          au filtrage des dossiers.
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
}) {
  const first = routes[0]?.transition
  if (!first) {
    return null
  }
  const ui = first.ui
  const comment: TransitionComment = ui.comment ?? { required: false, choices: [] }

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
          value={action}
          onChange={(event) => onRenameAction(event.target.value.toUpperCase())}
          className={`${SMALL_INPUT} font-mono`}
        />
      </Field>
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
            value={ui.tone ?? ''}
            onChange={(event) => setUi({ tone: event.target.value || undefined })}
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
    </div>
  )
}
