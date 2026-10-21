import type { JsonSchema, JsonSchemaProperty, UiSchema } from '../../../api/types'
import { humanize } from '../../../lib/formSchema'

/*
 * Compilateur bi-directionnel entre le modele edite par le Form Studio (liste de champs
 * ordonnee) et le couple JSON Schema 2020-12 / UI Schema publie par le serveur.
 *
 * La conversion est SANS PERTE pour les schemas simples : les mots-cles non edites
 * (`default`, `$schema`, `additionalProperties`, ...) sont conserves dans `propertyExtra`,
 * `rootExtra` et `uiExtra`, et reemis tels quels. Un mot-cle connu mais inapplicable au
 * type du champ (ex. `minimum` sur un texte) est signale comme « avance » : le mode visuel
 * refuse alors l'edition plutot que de le supprimer en silence.
 */

export type FieldKind =
  | 'text'
  | 'textarea'
  | 'number'
  | 'date'
  | 'select'
  | 'multiselect'
  | 'checkbox'
  | 'email'
  | 'file'

/** Libelles des types de champs, partages par la palette et l'inspecteur. */
export const FIELD_KIND_LABELS: Record<FieldKind, string> = {
  text: 'Texte court',
  textarea: 'Zone de texte',
  number: 'Nombre / Montant',
  date: 'Date',
  select: 'Menu déroulant',
  multiselect: 'Cases à cocher',
  checkbox: 'Case unique',
  email: 'Courriel',
  file: 'Pièce jointe',
}

/** Formats JSON Schema qui designent un depot de fichier (FRM-05). */
export const FILE_FORMATS = ['binary', 'file', 'attachment', 'data-url']

/** MIME proposes par defaut pour un champ piece jointe. */
export const ACCEPT_OPTIONS: { value: string; label: string }[] = [
  { value: 'application/pdf', label: 'PDF' },
  { value: 'image/png', label: 'PNG' },
  { value: 'image/jpeg', label: 'JPEG' },
  { value: 'image/gif', label: 'GIF' },
  { value: 'application/zip', label: 'ZIP' },
  { value: 'text/plain', label: 'Texte' },
]

/** Emplacement du libelle et de l'aide : on conserve celui choisi par le schema d'origine. */
export type TextSource = 'ui' | 'title' | 'default' | 'description' | 'none'

export interface BuilderField {
  name: string
  label: string
  labelSource: TextSource
  help: string
  helpSource: TextSource
  required: boolean
  kind: FieldKind
  integer: boolean
  options: string[]
  minimum: string
  maximum: string
  minLength: string
  maxLength: string
  pattern: string
  accept: string[]
  maxSizeKb: string
  /** Mots-cles JSON Schema non edites, reemis tels quels. */
  propertyExtra: Record<string, unknown>
  /** Cles UI Schema du champ non editees, reemises telles quelles. */
  uiExtra: Record<string, unknown>
}

export interface FormModel {
  title: string
  description: string
  fields: BuilderField[]
  /** Mots-cles racine non edites (`$schema`, `additionalProperties`, ...). */
  rootExtra: Record<string, unknown>
  /** Cles UI Schema globales hors champs (`ui:submitButtonOptions`, ...). */
  uiRootExtra: Record<string, unknown>
  /** Constructions que le mode visuel ne sait pas editer sans perte. */
  unsupported: string[]
}

export interface ModelIssue {
  /** Index du champ concerne, ou null pour le formulaire. */
  index: number | null
  message: string
}

const ROOT_KNOWN = ['type', 'title', 'description', 'properties', 'required']
const UI_KNOWN = ['label', 'help', 'widget']
const ADVANCED_KEYWORDS = [
  '$ref',
  'oneOf',
  'anyOf',
  'allOf',
  'not',
  'if',
  'then',
  'else',
  'dependentSchemas',
  'prefixItems',
  'contains',
]

/** Mots-cles reconnus : tous les autres sont conserves dans les `extra`. */
const CONSUMED_ALL = [
  'type',
  'title',
  'description',
  'format',
  'enum',
  'items',
  'minimum',
  'maximum',
  'minLength',
  'maxLength',
  'pattern',
  'x-accept',
  'x-max-size-bytes',
]

function consumedKeys(kind: FieldKind): string[] {
  switch (kind) {
    case 'text':
    case 'textarea':
      return ['type', 'title', 'description', 'minLength', 'maxLength', 'pattern']
    case 'email':
      return ['type', 'format', 'title', 'description', 'minLength', 'maxLength', 'pattern']
    case 'date':
      return ['type', 'format', 'title', 'description']
    case 'number':
      return ['type', 'title', 'description', 'minimum', 'maximum']
    case 'select':
      return ['type', 'title', 'description', 'enum']
    case 'multiselect':
      return ['type', 'title', 'description', 'items']
    case 'checkbox':
      return ['type', 'title', 'description']
    case 'file':
      return ['type', 'format', 'title', 'description', 'x-accept', 'x-max-size-bytes']
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function extras(source: Record<string, unknown>, known: string[]): Record<string, unknown> {
  const kept: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(source)) {
    if (!known.includes(key)) {
      kept[key] = value
    }
  }
  return kept
}

export function emptyFormModel(): FormModel {
  return {
    title: '',
    description: '',
    fields: [],
    rootExtra: {},
    uiRootExtra: {},
    unsupported: [],
  }
}

/**
 * Construit le modele editable a partir d'un schema publie. Les proprietes que le mode
 * visuel ne sait pas representer ne sont pas silencieusement converties : leur nom est
 * remonte dans `unsupported` et l'appelant desactive l'edition visuelle.
 */
export function readForm(
  schema: JsonSchema | null | undefined,
  uiSchema: UiSchema | null,
): FormModel {
  const model = emptyFormModel()
  if (!schema) {
    return model
  }
  const root = schema as Record<string, unknown>
  model.title = typeof root.title === 'string' ? root.title : ''
  model.description = typeof root.description === 'string' ? root.description : ''
  model.rootExtra = extras(root, ROOT_KNOWN)

  for (const keyword of ADVANCED_KEYWORDS) {
    if (keyword in root) {
      model.unsupported.push(`mot-clé « ${keyword} » à la racine`)
    }
  }

  const properties = schema.properties ?? {}
  const requiredList = Array.isArray(schema.required)
    ? schema.required.filter((name): name is string => typeof name === 'string')
    : []
  const required = new Set(requiredList)
  const declaredOrder = Array.isArray(uiSchema?.['ui:order'])
    ? (uiSchema['ui:order'] as unknown[]).filter((name): name is string => typeof name === 'string')
    : []
  const names = [
    ...declaredOrder.filter((name) => name in properties),
    ...Object.keys(properties).filter((name) => !declaredOrder.includes(name)),
  ]

  for (const name of names) {
    const property = properties[name] ?? {}
    const rawUi = uiSchema?.[name]
    if (rawUi !== undefined && !isRecord(rawUi)) {
      model.unsupported.push(`« ${name} » : UI Schema du champ inattendu (objet attendu)`)
      continue
    }
    const ui = isRecord(rawUi) ? rawUi : {}
    const problem = unsupportedProperty(property, ui)
    if (problem !== null) {
      model.unsupported.push(`« ${name} » : ${problem}`)
      continue
    }
    model.fields.push(describeField(name, property, required.has(name), ui))
  }

  if (uiSchema) {
    for (const [key, value] of Object.entries(uiSchema)) {
      if (key !== 'ui:order' && !(key in properties) && value !== undefined) {
        model.uiRootExtra[key] = value
      }
    }
  }

  const orphanRequired = requiredList.filter((name) => !(name in properties))
  if (orphanRequired.length > 0) {
    model.unsupported.push(`champs requis sans définition : ${orphanRequired.join(', ')}`)
  }
  return model
}

function unsupportedProperty(
  property: JsonSchemaProperty,
  ui: Record<string, unknown>,
): string | null {
  for (const keyword of ADVANCED_KEYWORDS) {
    if (keyword in property) {
      return `mot-clé « ${keyword} » non pris en charge`
    }
  }

  const widget = typeof ui.widget === 'string' ? ui.widget : undefined
  if (widget !== undefined && !['text', 'textarea', 'file'].includes(widget)) {
    return `widget « ${widget} » non pris en charge`
  }

  const type = property.type
  let kind: FieldKind | null = null
  if (type === 'string') {
    const format = typeof property.format === 'string' ? property.format : ''
    if (!['', 'date', 'email', 'textarea', ...FILE_FORMATS].includes(format)) {
      return `format « ${format} » non pris en charge`
    }
    if (Array.isArray(property.enum)) {
      if (property.enum.some((value) => typeof value !== 'string')) {
        return 'valeurs de liste non textuelles'
      }
      if (format !== '') {
        return 'liste de valeurs avec format'
      }
      kind = 'select'
    } else if (property.enum !== undefined) {
      return '« enum » doit être une liste'
    } else if (FILE_FORMATS.includes(format) || ui.widget === 'file') {
      kind = 'file'
    } else if (format === 'date') {
      kind = 'date'
    } else if (format === 'email') {
      kind = 'email'
    } else if (format === 'textarea' || ui.widget === 'textarea') {
      kind = 'textarea'
    } else {
      kind = 'text'
    }
  } else if (type === 'number' || type === 'integer') {
    if (property.enum !== undefined) {
      return 'liste de valeurs numériques non prise en charge'
    }
    kind = 'number'
  } else if (type === 'boolean') {
    if (property.enum !== undefined) {
      return 'liste de valeurs booléennes non prise en charge'
    }
    kind = 'checkbox'
  } else if (type === 'array') {
    kind = 'multiselect'
  } else if (type === 'object') {
    return 'objet imbriqué'
  } else {
    return `type « ${String(type ?? 'absent')} » non pris en charge`
  }

  if (kind === 'multiselect') {
    const items = property.items
    if (!isRecord(items) || items.type !== 'string' || !Array.isArray(items.enum)) {
      return 'tableau sans liste de valeurs textuelles (`items.enum`)'
    }
    if (Object.keys(items).some((key) => key !== 'type' && key !== 'enum')) {
      return 'tableau avec contraintes `items` non éditables'
    }
    if (items.enum.some((value) => typeof value !== 'string')) {
      return 'valeurs de liste non textuelles'
    }
  }

  if (kind !== null) {
    if (widget === 'textarea' && kind !== 'textarea') {
      return 'widget « textarea » incompatible avec ce type'
    }
    if (widget === 'file' && kind !== 'file') {
      return 'widget « file » incompatible avec ce type'
    }
    if (widget === 'text' && kind !== 'text') {
      return 'widget « text » incompatible avec ce type'
    }
    const inapplicable = Object.keys(property).filter(
      (key) => CONSUMED_ALL.includes(key) && !consumedKeys(kind).includes(key),
    )
    if (inapplicable.length > 0) {
      return `contraintes non éditables pour ce type : ${inapplicable.join(', ')}`
    }
  }
  return null
}

function describeField(
  name: string,
  property: JsonSchemaProperty,
  required: boolean,
  ui: Record<string, unknown>,
): BuilderField {
  const raw = property as Record<string, unknown>
  const format = typeof property.format === 'string' ? property.format : ''
  const enumValues = Array.isArray(property.enum)
    ? property.enum.filter((value): value is string => typeof value === 'string')
    : []
  const itemValues =
    property.type === 'array' && Array.isArray(property.items?.enum)
      ? property.items.enum.filter((value): value is string => typeof value === 'string')
      : []

  let kind: FieldKind = 'text'
  if (FILE_FORMATS.includes(format) || (property.type === 'string' && ui.widget === 'file')) {
    kind = 'file'
  } else if (property.type === 'boolean') {
    kind = 'checkbox'
  } else if (property.type === 'number' || property.type === 'integer') {
    kind = 'number'
  } else if (property.type === 'array') {
    kind = 'multiselect'
  } else if (Array.isArray(property.enum)) {
    kind = 'select'
  } else if (format === 'date') {
    kind = 'date'
  } else if (format === 'email') {
    kind = 'email'
  } else if (format === 'textarea' || ui.widget === 'textarea') {
    kind = 'textarea'
  }

  const rawLabel = typeof ui.label === 'string' ? ui.label : undefined
  const title = typeof property.title === 'string' ? property.title : undefined
  const rawHelp = typeof ui.help === 'string' ? ui.help : undefined
  const description = typeof property.description === 'string' ? property.description : undefined
  const propertyExtra = extras(raw, CONSUMED_ALL)
  // Le libelle et l'aide vivent soit dans le schema, soit dans l'UI Schema : celui qui
  // n'est pas edite est conserve tel quel pour ne rien perdre a la recompilation.
  if (rawLabel !== undefined && title !== undefined) {
    propertyExtra.title = title
  }
  if (rawHelp !== undefined && description !== undefined) {
    propertyExtra.description = description
  }

  return {
    name,
    label: rawLabel ?? title ?? humanize(name),
    labelSource: rawLabel !== undefined ? 'ui' : title !== undefined ? 'title' : 'default',
    help: rawHelp ?? description ?? '',
    helpSource: rawHelp !== undefined ? 'ui' : description !== undefined ? 'description' : 'none',
    required,
    kind,
    integer: property.type === 'integer',
    options: kind === 'multiselect' ? itemValues : enumValues,
    minimum: numberText(property.minimum),
    maximum: numberText(property.maximum),
    minLength: numberText(property.minLength),
    maxLength: numberText(property.maxLength),
    pattern: typeof property.pattern === 'string' ? property.pattern : '',
    accept: acceptOf(raw),
    maxSizeKb: maxSizeKbOf(raw),
    propertyExtra,
    uiExtra: extras(ui, UI_KNOWN),
  }
}

function numberText(value: unknown): string {
  return typeof value === 'number' && Number.isFinite(value) ? String(value) : ''
}

function acceptOf(property: Record<string, unknown>): string[] {
  const raw = property['x-accept']
  return Array.isArray(raw)
    ? raw.filter((value): value is string => typeof value === 'string' && value.trim() !== '')
    : []
}

function maxSizeKbOf(property: Record<string, unknown>): string {
  const raw = property['x-max-size-bytes']
  return typeof raw === 'number' && Number.isFinite(raw) && raw > 0
    ? String(Math.round(raw / 1024))
    : ''
}

const BASE_NAMES: Record<FieldKind, { name: string; label: string }> = {
  text: { name: 'champ', label: 'Champ' },
  textarea: { name: 'commentaire', label: 'Commentaire' },
  number: { name: 'montant', label: 'Montant' },
  date: { name: 'date', label: 'Date' },
  select: { name: 'choix', label: 'Choix' },
  multiselect: { name: 'options', label: 'Options' },
  checkbox: { name: 'confirmation', label: 'Confirmation' },
  email: { name: 'courriel', label: 'Courriel' },
  file: { name: 'pieceJointe', label: 'Pièce jointe' },
}

/** Nouveau champ, avec un nom unique dans le formulaire. */
export function newField(kind: FieldKind, existingNames: string[]): BuilderField {
  const base = BASE_NAMES[kind]
  let name = base.name
  let suffix = 2
  while (existingNames.includes(name)) {
    name = `${base.name}${suffix}`
    suffix += 1
  }
  const label = suffix === 2 ? base.label : `${base.label} ${suffix - 1}`
  return {
    name,
    label,
    labelSource: 'title',
    help: '',
    helpSource: 'none',
    required: false,
    kind,
    integer: false,
    options:
      kind === 'select' || kind === 'multiselect' ? ['Option 1', 'Option 2'] : [],
    minimum: '',
    maximum: '',
    minLength: '',
    maxLength: '',
    pattern: '',
    accept: kind === 'file' ? ['application/pdf'] : [],
    maxSizeKb: kind === 'file' ? '5120' : '',
    propertyExtra: {},
    uiExtra: {},
  }
}

function numeric(value: string): number | undefined {
  const text = value.trim()
  if (text === '') {
    return undefined
  }
  const parsed = Number(text)
  return Number.isFinite(parsed) ? parsed : undefined
}

function compileProperty(field: BuilderField): JsonSchemaProperty {
  const property: Record<string, unknown> = {}

  switch (field.kind) {
    case 'file':
      property.type = 'string'
      property.format = 'binary'
      break
    case 'date':
      property.type = 'string'
      property.format = 'date'
      break
    case 'email':
      property.type = 'string'
      property.format = 'email'
      addNumber(property, 'minLength', field.minLength)
      addNumber(property, 'maxLength', field.maxLength)
      addString(property, 'pattern', field.pattern)
      break
    case 'select':
      property.type = 'string'
      property.enum = cleanOptions(field.options)
      break
    case 'multiselect':
      property.type = 'array'
      property.items = { type: 'string', enum: cleanOptions(field.options) }
      break
    case 'checkbox':
      property.type = 'boolean'
      break
    case 'number':
      property.type = field.integer ? 'integer' : 'number'
      addNumber(property, 'minimum', field.minimum)
      addNumber(property, 'maximum', field.maximum)
      break
    case 'textarea':
    case 'text':
      property.type = 'string'
      addNumber(property, 'minLength', field.minLength)
      addNumber(property, 'maxLength', field.maxLength)
      addString(property, 'pattern', field.pattern)
      break
  }

  if (field.labelSource !== 'ui' && field.labelSource !== 'default' && field.label.trim() !== '') {
    property.title = field.label.trim()
  }
  if (field.helpSource === 'description' && field.help.trim() !== '') {
    property.description = field.help.trim()
  }
  if (field.kind === 'file') {
    const accept = cleanAccept(field.accept)
    if (accept.length > 0) {
      property['x-accept'] = accept
    }
    const size = numeric(field.maxSizeKb)
    if (size !== undefined && size > 0) {
      property['x-max-size-bytes'] = Math.round(size * 1024)
    }
  }

  return { ...property, ...field.propertyExtra } as JsonSchemaProperty
}

function compileUi(field: BuilderField): Record<string, unknown> {
  const ui: Record<string, unknown> = {}
  if (field.labelSource === 'ui' && field.label.trim() !== '') {
    ui.label = field.label.trim()
  }
  if (field.helpSource === 'ui' && field.help.trim() !== '') {
    ui.help = field.help.trim()
  }
  if (field.kind === 'textarea' || field.kind === 'file') {
    ui.widget = field.kind
  }
  return { ...ui, ...field.uiExtra }
}

function cleanOptions(options: string[]): string[] {
  return options.map((option) => option.trim()).filter((option) => option !== '')
}

function cleanAccept(accept: string[]): string[] {
  return [...new Set(accept.map((value) => value.trim()).filter((value) => value !== ''))]
}

function addNumber(target: Record<string, unknown>, key: string, raw: string): void {
  const value = numeric(raw)
  if (value !== undefined) {
    target[key] = value
  }
}

function addString(target: Record<string, unknown>, key: string, raw: string): void {
  if (raw.trim() !== '') {
    target[key] = raw
  }
}

/** Compile le modele en JSON Schema 2020-12 et UI Schema. */
export function compileForm(model: FormModel): { jsonSchema: JsonSchema; uiSchema: UiSchema } {
  const properties: Record<string, JsonSchemaProperty> = {}
  const required: string[] = []
  const ui: Record<string, unknown> = {}
  const order: string[] = []

  for (const field of model.fields) {
    const name = field.name.trim()
    properties[name] = compileProperty(field)
    order.push(name)
    if (field.required && field.kind !== 'file') {
      required.push(name)
    }
    const entry = compileUi(field)
    if (Object.keys(entry).length > 0) {
      ui[name] = entry
    }
  }

  ui['ui:order'] = order
  for (const [key, value] of Object.entries(model.uiRootExtra)) {
    if (!(key in ui)) {
      ui[key] = value
    }
  }

  const jsonSchema: Record<string, unknown> = { type: 'object' }
  if (model.title.trim() !== '') {
    jsonSchema.title = model.title.trim()
  }
  if (model.description.trim() !== '') {
    jsonSchema.description = model.description.trim()
  }
  Object.assign(jsonSchema, model.rootExtra)
  jsonSchema.properties = properties
  if (required.length > 0) {
    jsonSchema.required = required
  }

  return {
    jsonSchema: jsonSchema as JsonSchema,
    uiSchema: ui as UiSchema,
  }
}

/** Controles locaux, en echo des regles de publication du serveur (FRM-01/FRM-05). */
export function validateModel(model: FormModel): ModelIssue[] {
  const issues: ModelIssue[] = []
  if (model.fields.length === 0) {
    issues.push({ index: null, message: 'Ajoutez au moins un champ au formulaire.' })
  }

  const seen = new Set<string>()
  model.fields.forEach((field, index) => {
    const name = field.name.trim()
    if (name === '') {
      issues.push({ index, message: 'La clé technique est obligatoire.' })
    } else if (!/^[A-Za-z_][A-Za-z0-9_.-]*$/.test(name)) {
      issues.push({
        index,
        message:
          'La clé doit commencer par une lettre ou un souligné, puis ne contenir que lettres, chiffres, soulignés, tirets ou points.',
      })
    } else if (seen.has(name)) {
      issues.push({ index, message: `La clé « ${name} » est déjà utilisée.` })
    } else {
      seen.add(name)
    }

    if (field.kind === 'select' || field.kind === 'multiselect') {
      const options = cleanOptions(field.options)
      if (options.length === 0) {
        issues.push({ index, message: 'Ajoutez au moins une option.' })
      } else if (new Set(options).size !== options.length) {
        issues.push({ index, message: 'Les options doivent être uniques.' })
      }
    }

    if (field.kind === 'number') {
      const min = numeric(field.minimum)
      const max = numeric(field.maximum)
      if (field.minimum.trim() !== '' && min === undefined) {
        issues.push({ index, message: 'Le minimum doit être un nombre.' })
      }
      if (field.maximum.trim() !== '' && max === undefined) {
        issues.push({ index, message: 'Le maximum doit être un nombre.' })
      }
      if (min !== undefined && max !== undefined && min > max) {
        issues.push({ index, message: 'Le minimum dépasse le maximum.' })
      }
    }

    if (field.kind === 'text' || field.kind === 'textarea' || field.kind === 'email') {
      const min = numeric(field.minLength)
      const max = numeric(field.maxLength)
      if (field.minLength.trim() !== '' && (min === undefined || !Number.isInteger(min) || min < 0)) {
        issues.push({ index, message: 'La longueur minimale doit être un entier positif.' })
      }
      if (field.maxLength.trim() !== '' && (max === undefined || !Number.isInteger(max) || max < 0)) {
        issues.push({ index, message: 'La longueur maximale doit être un entier positif.' })
      }
      if (min !== undefined && max !== undefined && min > max) {
        issues.push({ index, message: 'La longueur minimale dépasse la maximale.' })
      }
      if (field.pattern.trim() !== '') {
        try {
          RegExp(field.pattern)
        } catch {
          issues.push({ index, message: 'L’expression régulière est invalide.' })
        }
      }
    }

    if (field.kind === 'file' && field.maxSizeKb.trim() !== '') {
      const size = numeric(field.maxSizeKb)
      if (size === undefined || size <= 0) {
        issues.push({ index, message: 'La taille maximale doit être un nombre de Ko positif.' })
      }
    }
  })

  return issues
}
