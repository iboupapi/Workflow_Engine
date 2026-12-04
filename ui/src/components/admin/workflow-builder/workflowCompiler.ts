import type { DefinitionView } from '../../../api/types'

/** Nature d'une étape, miroir de l'énumération du moteur. */
export type WorkflowStepType = 'START' | 'TASK' | 'END'

/** Modes de périmètre acceptés par le bloc `scope:` du YAML. */
export type ScopeMode = 'INHERITED' | 'STATIC' | 'PAYLOAD_DYNAMIC'

export interface StepScope {
  mode: ScopeMode
  direction?: string
  bureau?: string
  directionExpression?: string
  bureauExpression?: string
}

export interface TransitionComment {
  required: boolean
  choices: string[]
}

export interface TransitionUi {
  label?: string
  tone?: string
  confirm?: string
  comment?: TransitionComment
  imputation?: boolean
}

export interface WorkflowStepModel {
  key: string
  name: string
  type: WorkflowStepType
  owners: string[]
  requiredData: string[]
  /** null = aucun bloc `scope:` (comportement hérité). */
  scope: StepScope | null
}

export interface WorkflowTransitionModel {
  source: string
  action: string
  target: string
  condition: string
  setsHandler: boolean
  effects: WorkflowEffect[]
  ui: TransitionUi
}

export type WorkflowEffect = string | { type: string; params?: Record<string, unknown>; [key: string]: unknown }

export const WORKFLOW_EFFECTS = [
  'ASSIGN_NUMBER',
  'GENERATE_DOCUMENT',
  'SET_HANDLER',
  'RECORD_REJECT',
  'RECORD_COMMISSION',
  'CREER_ENFANT',
  'CLOTURE_PARENT',
  'FAIL_EFFECT',
] as const

export interface WorkflowVariableModel {
  key: string
  type: string
  required: boolean
}

export interface WorkflowEntryPointModel {
  role: string
  startStepKey: string
  condition: string
}

export interface ActiveInstanceLimit {
  role: string
  maxPerType?: number
  maxPerInitiator?: number
}

export interface WorkflowSettingsModel {
  maxActiveInstancesPerInitiator?: number
  maxActiveInstancesPerType?: number
  resumeStrategyDefault?: string
  activeInstanceLimits: ActiveInstanceLimit[]
  /** Clés de settings non connues du Studio, réémises telles quelles. */
  extra: Record<string, unknown>
}

export interface WorkflowModel {
  key: string
  name: string
  settings: WorkflowSettingsModel
  document: Record<string, unknown>
  entryPoints: WorkflowEntryPointModel[]
  variables: WorkflowVariableModel[]
  steps: WorkflowStepModel[]
  transitions: WorkflowTransitionModel[]
}

export interface WorkflowValidation {
  errors: string[]
  warnings: string[]
}

export const INSTITUTIONAL_ROLES = [
  'CITOYEN',
  'AGENT_TRAITEMENT',
  'CHEF_BUREAU',
  'DIRECTEUR',
  'NUMEROTEUR',
  'DGFP',
] as const

export type InstitutionalRole = (typeof INSTITUTIONAL_ROLES)[number]

export const INSTITUTIONAL_ROLE_LABELS: Record<string, string> = {
  CITOYEN: 'Citoyen / Usager',
  AGENT_TRAITEMENT: 'Agent de traitement',
  CHEF_BUREAU: 'Chef de bureau',
  DIRECTEUR: 'Directeur',
  NUMEROTEUR: 'Numéroteur',
  DGFP: 'Direction Générale (DGFP)',
}

export function isValidVariableKeyFormat(key: string): boolean {
  const trimmed = key.trim()
  if (!trimmed) return false
  const isSnakeCase = /^[a-z][a-z0-9]*(_[a-z0-9]+)*$/.test(trimmed)
  const isCamelCase = /^[a-z][a-zA-Z0-9]*$/.test(trimmed)
  return isSnakeCase || isCamelCase
}

export const VIRTUAL_TARGETS = [
  'INITIATEUR',
  'ETAPE_PRECEDENTE',
  'RESPONSABLE_TRAITEMENT',
] as const

export const WORKFLOW_TONES = [
  { value: 'success', label: 'Vert' },
  { value: 'danger', label: 'Rouge' },
  { value: 'warning', label: 'Orange' },
  { value: 'info', label: 'Bleu' },
  { value: 'neutral', label: 'Neutre' },
] as const

export const VARIABLE_TYPES = ['string', 'number', 'boolean', 'date'] as const

const KNOWN_SETTINGS = new Set([
  'maxActiveInstancesPerInitiator',
  'maxActiveInstancesPerType',
  'resumeStrategyDefault',
  'activeInstanceLimits',
])

const TONE_VALUES = new Set<string>(WORKFLOW_TONES.map((tone) => tone.value))
const VARIABLE_TYPE_VALUES = new Set<string>(VARIABLE_TYPES)
const ADMIN_ROLE = 'ADMIN'

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function numberOrUndefined(value: unknown): number | undefined {
  const parsed = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(parsed) ? parsed : undefined
}

function stringList(value: unknown): string[] {
  return Array.isArray(value)
    ? value.filter((item): item is string => typeof item === 'string')
    : []
}

function readScope(raw: Record<string, unknown> | null | undefined): StepScope | null {
  if (!raw) {
    return null
  }
  const mode = text(raw.mode).trim().toUpperCase()
  if (mode !== 'INHERITED' && mode !== 'STATIC' && mode !== 'PAYLOAD_DYNAMIC') {
    return { mode: 'INHERITED' }
  }
  return {
    mode,
    direction: text(raw.direction).trim() || undefined,
    bureau: text(raw.bureau).trim() || undefined,
    directionExpression: text(raw.direction_expression).trim() || undefined,
    bureauExpression: text(raw.bureau_expression).trim() || undefined,
  }
}

function readComment(raw: unknown): TransitionComment | undefined {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    return undefined
  }
  const record = raw as Record<string, unknown>
  const choices = stringList(record.choices)
  const required = record.required === true
  if (!required && choices.length === 0) {
    return undefined
  }
  return { required, choices }
}

function readUi(raw: Record<string, unknown> | undefined): TransitionUi {
  const ui = raw ?? {}
  return {
    label: text(ui.label).trim() || undefined,
    tone: text(ui.tone).trim() || undefined,
    confirm: text(ui.confirm).trim() || undefined,
    comment: readComment(ui.comment),
    imputation: ui.imputation === true ? true : undefined,
  }
}

/** Modèle éditable construit depuis la carte structurelle renvoyée par le serveur. */
export function fromDefinition(view: DefinitionView): WorkflowModel {
  const settings = view.settings ?? {}
  const limits = Array.isArray(settings.activeInstanceLimits)
    ? settings.activeInstanceLimits.flatMap((item) => {
        if (!item || typeof item !== 'object' || Array.isArray(item)) {
          return []
        }
        const record = item as Record<string, unknown>
        const role = text(record.role).trim()
        if (role === '') {
          return []
        }
        return [
          {
            role,
            maxPerType: numberOrUndefined(record.maxPerType),
            maxPerInitiator: numberOrUndefined(record.maxPerInitiator),
          },
        ]
      })
    : []
  const extra: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(settings)) {
    if (!KNOWN_SETTINGS.has(key) && value !== undefined && value !== null) {
      extra[key] = value
    }
  }
  return {
    key: view.key,
    name: view.name ?? '',
    document: view.document ?? {},
    settings: {
      maxActiveInstancesPerInitiator: numberOrUndefined(
        settings.maxActiveInstancesPerInitiator,
      ),
      maxActiveInstancesPerType: numberOrUndefined(settings.maxActiveInstancesPerType),
      resumeStrategyDefault: text(settings.resumeStrategyDefault).trim() || undefined,
      activeInstanceLimits: limits,
      extra,
    },
    entryPoints: view.entryPoints.map((entry) => ({
      role: entry.role,
      startStepKey: entry.startStepKey,
      condition: entry.condition ?? '',
    })),
    variables: view.variables.map((variable) => ({
      key: variable.key,
      type: variable.type ?? 'string',
      required: variable.required ?? false,
    })),
    steps: view.steps.map((step) => ({
      key: step.key,
      name: step.name ?? '',
      type: step.type,
      owners: step.owners ?? [],
      requiredData: step.requiredData ?? [],
      scope: readScope(step.scope),
    })),
    transitions: view.transitions.map((transition) => ({
      source: transition.source,
      action: transition.action,
      target: transition.target,
      condition: transition.condition ?? '',
      setsHandler: transition.setsHandler,
      effects: (transition.effects ?? []) as WorkflowEffect[],
      ui: readUi(transition.ui),
    })),
  }
}

/** Squelette minimal valide : un dépôt, une instruction, une clôture. */
export function emptyWorkflowModel(): WorkflowModel {
  return {
    key: '',
    name: '',
    document: {},
    settings: { activeInstanceLimits: [], extra: {} },
    entryPoints: [{ role: 'CITOYEN', startStepKey: 'DEPOT_USAGER', condition: '' }],
    variables: [],
    steps: [
      {
        key: 'DEPOT_USAGER',
        name: 'Dépôt de la demande',
        type: 'START',
        owners: ['CITOYEN'],
        requiredData: [],
        scope: null,
      },
      {
        key: 'INSTRUCTION',
        name: 'Instruction',
        type: 'TASK',
        owners: ['AGENT_TRAITEMENT'],
        requiredData: [],
        scope: null,
      },
      {
        key: 'CLOTURE',
        name: 'Clôture',
        type: 'END',
        owners: ['DGFP'],
        requiredData: [],
        scope: null,
      },
    ],
    transitions: [
      {
        source: 'DEPOT_USAGER',
        action: 'SOUMETTRE',
        target: 'INSTRUCTION',
        condition: '',
        setsHandler: false,
        effects: [],
        ui: {},
      },
      {
        source: 'INSTRUCTION',
        action: 'VALIDER',
        target: 'CLOTURE',
        condition: '',
        setsHandler: false,
        effects: [],
        ui: {},
      },
    ],
  }
}

function scalar(value: string): string {
  return JSON.stringify(value)
}

function inline(value: unknown): string {
  if (typeof value === 'string') {
    return scalar(value)
  }
  if (typeof value === 'number' || typeof value === 'boolean' || value === null) {
    return String(value)
  }
  return JSON.stringify(value)
}

function emitStringList(lines: string[], indent: string, key: string, values: string[]): void {
  if (values.length === 0) {
    return
  }
  lines.push(`${indent}${key}:`)
  for (const value of values) {
    lines.push(`${indent}  - ${scalar(value)}`)
  }
}

function emitScope(lines: string[], indent: string, scope: StepScope | null): void {
  if (!scope) {
    return
  }
  lines.push(`${indent}scope:`)
  lines.push(`${indent}  mode: ${scalar(scope.mode)}`)
  if (scope.mode === 'STATIC') {
    if (scope.direction?.trim()) {
      lines.push(`${indent}  direction: ${scalar(scope.direction.trim())}`)
    }
    if (scope.bureau?.trim()) {
      lines.push(`${indent}  bureau: ${scalar(scope.bureau.trim())}`)
    }
  }
  if (scope.mode === 'PAYLOAD_DYNAMIC') {
    if (scope.directionExpression?.trim()) {
      lines.push(
        `${indent}  direction_expression: ${scalar(scope.directionExpression.trim())}`,
      )
    }
    if (scope.bureauExpression?.trim()) {
      lines.push(`${indent}  bureau_expression: ${scalar(scope.bureauExpression.trim())}`)
    }
  }
}

function emitUi(lines: string[], indent: string, ui: TransitionUi): void {
  const comment = ui.comment
  const hasComment =
    comment !== undefined &&
    (comment.required || comment.choices.some((choice) => choice.trim() !== ''))
  if (
    !ui.label?.trim() &&
    !ui.tone?.trim() &&
    !ui.confirm?.trim() &&
    !hasComment &&
    !ui.imputation
  ) {
    return
  }
  lines.push(`${indent}ui:`)
  if (ui.label?.trim()) {
    lines.push(`${indent}  label: ${scalar(ui.label.trim())}`)
  }
  if (ui.tone?.trim()) {
    lines.push(`${indent}  tone: ${scalar(ui.tone.trim().toLowerCase())}`)
  }
  if (ui.confirm?.trim()) {
    lines.push(`${indent}  confirm: ${scalar(ui.confirm.trim())}`)
  }
  if (hasComment) {
    lines.push(`${indent}  comment:`)
    lines.push(`${indent}    required: ${comment.required ? 'true' : 'false'}`)
    const choices = comment.choices.map((choice) => choice.trim()).filter((choice) => choice)
    if (choices.length > 0) {
      lines.push(`${indent}    choices:`)
      for (const choice of choices) {
        lines.push(`${indent}      - ${scalar(choice)}`)
      }
    }
  }
  if (ui.imputation) {
    lines.push(`${indent}  imputation: true`)
  }
}

/** Compile le modèle en YAML accepté par `/api/admin/workflows/import`. */
export function compileWorkflow(model: WorkflowModel): string {
  const lines: string[] = []
  lines.push('definition:')
  lines.push(`  key: ${scalar(model.key.trim())}`)
  lines.push(`  name: ${scalar(model.name.trim())}`)
  lines.push('  version: 1')

  if (Object.keys(model.document).length > 0) {
    lines.push(`document: ${inline(model.document)}`)
  }

  const settings = model.settings
  const hasSettings =
    settings.maxActiveInstancesPerInitiator !== undefined ||
    settings.maxActiveInstancesPerType !== undefined ||
    Boolean(settings.resumeStrategyDefault?.trim()) ||
    settings.activeInstanceLimits.length > 0 ||
    Object.keys(settings.extra).length > 0
  if (hasSettings) {
    lines.push('settings:')
    if (settings.maxActiveInstancesPerInitiator !== undefined) {
      lines.push(
        `  maxActiveInstancesPerInitiator: ${settings.maxActiveInstancesPerInitiator}`,
      )
    }
    if (settings.maxActiveInstancesPerType !== undefined) {
      lines.push(`  maxActiveInstancesPerType: ${settings.maxActiveInstancesPerType}`)
    }
    if (settings.resumeStrategyDefault?.trim()) {
      lines.push(`  resumeStrategyDefault: ${scalar(settings.resumeStrategyDefault.trim())}`)
    }
    if (settings.activeInstanceLimits.length > 0) {
      lines.push('  activeInstanceLimits:')
      for (const limit of settings.activeInstanceLimits) {
        lines.push(`    - role: ${scalar(limit.role.trim())}`)
        if (limit.maxPerType !== undefined) {
          lines.push(`      maxPerType: ${limit.maxPerType}`)
        }
        if (limit.maxPerInitiator !== undefined) {
          lines.push(`      maxPerInitiator: ${limit.maxPerInitiator}`)
        }
      }
    }
    for (const [key, value] of Object.entries(settings.extra)) {
      lines.push(`  ${key}: ${inline(value)}`)
    }
  }

  if (model.entryPoints.length > 0) {
    lines.push('entryPoints:')
    for (const entry of model.entryPoints) {
      lines.push(`  - role: ${scalar(entry.role.trim())}`)
      lines.push(`    startStepKey: ${scalar(entry.startStepKey.trim())}`)
      if (entry.condition.trim()) {
        lines.push(`    condition: ${scalar(entry.condition.trim())}`)
      }
    }
  }

  if (model.variables.length === 0) {
    lines.push('variables: []')
  } else {
    lines.push('variables:')
    for (const variable of model.variables) {
      lines.push(`  - key: ${scalar(variable.key.trim())}`)
      lines.push(`    type: ${scalar(variable.type.trim().toLowerCase() || 'string')}`)
      lines.push(`    required: ${variable.required ? 'true' : 'false'}`)
    }
  }

  if (model.steps.length === 0) {
    lines.push('steps: []')
  } else {
    lines.push('steps:')
    for (const step of model.steps) {
      lines.push(`  - key: ${scalar(step.key.trim())}`)
      lines.push(`    name: ${scalar(step.name.trim())}`)
      lines.push(`    type: ${scalar(step.type)}`)
      emitStringList(
        lines,
        '    ',
        'owners',
        step.owners.map((owner) => owner.trim()).filter((owner) => owner !== ''),
      )
      emitStringList(
        lines,
        '    ',
        'requiredDataOnValidate',
        step.requiredData.map((key) => key.trim()).filter((key) => key !== ''),
      )
      emitScope(lines, '    ', step.scope)
    }
  }

  if (model.transitions.length === 0) {
    lines.push('transitions: []')
  } else {
    lines.push('transitions:')
    for (const transition of model.transitions) {
      lines.push(`  - source: ${scalar(transition.source.trim())}`)
      lines.push(`    action: ${scalar(transition.action.trim())}`)
      lines.push(`    target: ${scalar(transition.target.trim())}`)
      if (transition.condition.trim()) {
        lines.push(`    condition: ${scalar(transition.condition.trim())}`)
      }
      if (transition.setsHandler) {
        lines.push('    setsHandler: true')
      }
      if (transition.effects.length > 0) {
        lines.push('    effects:')
        for (const effect of transition.effects) {
          if (typeof effect === 'string') {
            lines.push(`      - ${scalar(effect)}`)
          } else {
            lines.push(`      - type: ${scalar(effect.type)}`)
            const params = effect.params ?? Object.fromEntries(Object.entries(effect).filter(([key]) => key !== 'type'))
            if (Object.keys(params).length > 0) {
              lines.push('        params:')
              for (const [key, value] of Object.entries(params)) {
                lines.push(`          ${key}: ${inline(value)}`)
              }
            }
          }
        }
      }
      emitUi(lines, '    ', transition.ui)
    }
  }

  return `${lines.join('\n')}\n`
}

/** Contrôles locaux : ils doublent les refus serveur pour éviter un aller-retour inutile. */
export function validateWorkflow(model: WorkflowModel): WorkflowValidation {
  const errors: string[] = []
  const warnings: string[] = []
  if (!model.key.trim()) {
    errors.push('La clé du circuit est obligatoire.')
  }
  if (!model.name.trim()) {
    errors.push('Le libellé du circuit est obligatoire.')
  }

  const keys = new Set<string>()
  const variables = new Set(model.variables.map((variable) => variable.key.trim()))
  for (const step of model.steps) {
    const key = step.key.trim()
    if (!key) {
      errors.push('Une étape a une clé vide.')
      continue
    }
    if (keys.has(key)) {
      errors.push(`Clé d'étape dupliquée : ${key}.`)
    }
    keys.add(key)
    if (step.owners.some((owner) => owner.trim().toUpperCase() === ADMIN_ROLE)) {
      errors.push(`Le rôle ${ADMIN_ROLE} ne peut pas être responsable de l'étape ${key}.`)
    }
    if (step.owners.every((owner) => owner.trim() === '')) {
      warnings.push(`L'étape ${key} n'a aucun rôle responsable : elle sera invisible.`)
    }
    for (const data of step.requiredData) {
      const trimmed = data.trim()
      if (trimmed && !isValidVariableKeyFormat(trimmed)) {
        errors.push(
          `L'étape ${key} exige la donnée '${trimmed}', dont le format n'est ni en snake_case ni en camelCase.`,
        )
      }
      if (trimmed && !variables.has(trimmed)) {
        warnings.push(
          `L'étape ${key} exige la donnée '${trimmed}', absente des variables déclarées.`,
        )
      }
    }
    const scope = step.scope
    if (scope) {
      if (scope.mode === 'STATIC' && !scope.direction?.trim()) {
        errors.push(`Étape ${key} : la direction est obligatoire en mode STATIQUE.`)
      }
      if (scope.mode === 'PAYLOAD_DYNAMIC' && !scope.directionExpression?.trim()) {
        errors.push(
          `Étape ${key} : l'expression de direction est obligatoire en mode DYNAMIQUE.`,
        )
      }
      if (
        scope.mode === 'INHERITED' &&
        (scope.direction?.trim() ||
          scope.bureau?.trim() ||
          scope.directionExpression?.trim() ||
          scope.bureauExpression?.trim())
      ) {
        errors.push(`Étape ${key} : le mode HÉRITÉ n'accepte aucun champ de périmètre.`)
      }
    }
  }
  if (!model.steps.some((step) => step.type === 'START')) {
    errors.push('Le circuit doit contenir au moins une étape START.')
  }
  if (!model.steps.some((step) => step.type === 'END')) {
    errors.push('Le circuit doit contenir au moins une étape END.')
  }
  if (model.transitions.length === 0) {
    errors.push('Le circuit doit contenir au moins une transition.')
  }

  const virtualTargets = new Set<string>(VIRTUAL_TARGETS)
  const uiByAction = new Map<string, string>()
  let usesHandlerTarget = false
  let hasSetsHandler = false
  for (const transition of model.transitions) {
    const source = transition.source.trim()
    const action = transition.action.trim()
    const target = transition.target.trim()
    if (!keys.has(source)) {
      errors.push(`Transition ${source} -${action}-> ${target} : étape source inconnue.`)
    }
    if (!keys.has(target) && !virtualTargets.has(target)) {
      errors.push(`Transition ${source} -${action}-> ${target} : étape cible inconnue.`)
    }
    if (!action) {
      errors.push(`Transition ${source} : action vide.`)
    }
    if (target === 'RESPONSABLE_TRAITEMENT') {
      usesHandlerTarget = true
    }
    if (transition.setsHandler) {
      hasSetsHandler = true
    }
    const ui = transition.ui
    if (ui.label && ui.label.trim().length > 80) {
      errors.push(`Transition ${source} -${action} : libellé trop long (80 caractères max).`)
    }
    if (ui.confirm && ui.confirm.trim().length > 200) {
      errors.push(
        `Transition ${source} -${action} : confirmation trop longue (200 caractères max).`,
      )
    }
    if (ui.tone && !TONE_VALUES.has(ui.tone.trim().toLowerCase())) {
      errors.push(`Transition ${source} -${action} : tonalité inconnue '${ui.tone}'.`)
    }
    if (ui.imputation && action !== 'IMPUTER') {
      errors.push(
        `Transition ${source} -${action} : la modale d'imputation est réservée à l'action IMPUTER.`,
      )
    }
    if (action === 'IMPUTER' && !ui.imputation) {
      warnings.push(
        `Transition ${source} - IMPUTER : la modale d'imputation n'est pas activée (ui.imputation).`,
      )
    }
    if (ui.comment) {
      const choices = ui.comment.choices.map((choice) => choice.trim()).filter((choice) => choice)
      if (ui.comment.required && choices.length === 0 && ui.comment.choices.length > 0) {
        errors.push(`Transition ${source} -${action} : les motifs sont vides.`)
      }
      if (new Set(choices).size !== choices.length) {
        errors.push(`Transition ${source} -${action} : motifs en double.`)
      }
    }
    const groupKey = `${source}\u0000${action}`
    const uiSignature = JSON.stringify(ui)
    const previous = uiByAction.get(groupKey)
    if (previous !== undefined && previous !== uiSignature) {
      errors.push(
        `Transition ${source} -${action} : les routes d'un même bouton doivent partager la même présentation.`,
      )
    }
    uiByAction.set(groupKey, uiSignature)
  }
  if (usesHandlerTarget && !hasSetsHandler) {
    errors.push(
      "La cible RESPONSABLE_TRAITEMENT est utilisée mais aucune transition n'est marquée setsHandler.",
    )
  }

  const outgoing = new Set(model.transitions.map((transition) => transition.source.trim()))
  for (const step of model.steps) {
    if (step.type !== 'END' && !outgoing.has(step.key.trim())) {
      warnings.push(`L'étape ${step.key} n'a aucune transition sortante.`)
    }
  }

  const variableKeys = new Set<string>()
  for (const variable of model.variables) {
    const key = variable.key.trim()
    if (!key) {
      errors.push('Une variable a une clé vide.')
      continue
    }
    if (variableKeys.has(key)) {
      errors.push(`Variable déclarée en double : ${key}.`)
    }
    variableKeys.add(key)
    if (!VARIABLE_TYPE_VALUES.has(variable.type.trim().toLowerCase())) {
      errors.push(`Variable ${key} : type inconnu '${variable.type}'.`)
    }
  }

  for (const entry of model.entryPoints) {
    if (!entry.role.trim()) {
      errors.push("Un point d'entrée a un rôle vide.")
    }
    if (!keys.has(entry.startStepKey.trim())) {
      errors.push(`Point d'entrée ${entry.role} : étape de départ inconnue.`)
    }
  }

  return { errors, warnings }
}

/** Extrait la clé de variable d'une expression canonique `#variables['clé']`. */
export function variableKeyFromExpression(expression: string): string | null {
  const match = /^#?variables\s*\[\s*'([^']+)'\s*\]$/.exec(expression.trim())
  return match ? match[1] : null
}

export function expressionForVariable(key: string): string {
  return `#variables['${key}']`
}

/** Suffixe une clé pour rester unique dans le modèle. */
export function uniqueStepKey(base: string, model: WorkflowModel): string {
  const existing = new Set(model.steps.map((step) => step.key))
  if (!existing.has(base)) {
    return base
  }
  let suffix = 2
  while (existing.has(`${base}_${suffix}`)) {
    suffix += 1
  }
  return `${base}_${suffix}`
}
