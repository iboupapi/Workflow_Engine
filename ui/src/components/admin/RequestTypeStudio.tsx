import {
  ArrowLeft,
  ArrowRight,
  Check,
  FileText,
  GitBranch,
  Pencil,
  Rocket,
  Search,
  Upload,
  X,
} from 'lucide-react'
import { useMemo, useState } from 'react'
import { filterAndSortWorkflows } from '../../lib/workflowFilters'
import {
  useAdminRequestType,
  useCreateFormSchema,
  useCreateRequestType,
  useDefinition,
  useDeployedWorkflows,
  usePublishRequestType,
  useUpdateRequestType,
  useUploadDocumentTemplate,
} from '../../api/hooks'
import type {
  AdminRequestTypeView,
  DocumentMapping,
  DocumentTemplateView,
} from '../../api/types'
import {
  parseSchemaText,
  previewFields,
  SCHEMA_PLACEHOLDER,
  UI_SCHEMA_PLACEHOLDER,
} from '../../lib/adminSchema'
import { initialValues } from '../../lib/formSchema'
import { requestTypeLabel, requestTypeTone } from '../../lib/status'
import { SchemaForm } from '../SchemaForm'
import { Badge, ErrorNote, Panel } from '../ui'
import { FormBuilder } from './form-builder/FormBuilder'
import {
  compileForm,
  emptyFormModel,
  readForm,
  validateModel,
  type FormModel,
} from './form-builder/schemaCompiler'
import { WorkflowBuilder } from './workflow-builder/WorkflowBuilder'

const INPUT =
  'rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none disabled:opacity-60'
const BUTTON =
  'flex items-center gap-1.5 rounded-md border border-line-strong px-3 py-1.5 text-sm text-ink hover:bg-surface-muted disabled:opacity-50'

interface Metadata {
  key: string
  label: string
  category: string
  direction: string
  bureau: string
  processingDelayDays: string
  assignedServiceId: string
  notes: string
}

const SYSTEM_KEYS = [
  'number',
  'date',
  'instanceId',
  'initiator',
  'requestType',
  'direction',
  'bureau',
  'workflow',
  'country',
  'ministry',
] as const

const DEFAULT_NUMBER_PATTERN = 'ACT-{YYYY}-{DIRECTION}-{SEQ:4}'

function defaultDocumentMapping(
  template: DocumentTemplateView | null,
  fields: { name: string }[],
): DocumentMapping {
  const names = new Set(fields.map((field) => field.name))
  const mapping: DocumentMapping = {}
  for (const placeholder of template?.placeholders ?? []) {
    if (names.has(placeholder)) {
      mapping[placeholder] = `form:${placeholder}`
    } else if ((SYSTEM_KEYS as readonly string[]).includes(placeholder)) {
      mapping[placeholder] = `system:${placeholder}`
    }
  }
  return mapping
}

function CircuitSelector({
  circuits,
  selectedCircuit,
  onSelect,
}: {
  circuits: { key: string; name: string; version: number }[]
  selectedCircuit: string
  onSelect: (key: string) => void
}) {
  const [search, setSearch] = useState('')
  const [showTests, setShowTests] = useState(false)

  const { official, standard, tests, allFiltered, testCount } = useMemo(
    () =>
      filterAndSortWorkflows(circuits, {
        searchQuery: search,
        includeTests: showTests,
        selectedKey: selectedCircuit,
      }),
    [circuits, search, showTests, selectedCircuit],
  )

  const selectedWf = circuits.find((c) => c.key === selectedCircuit)

  return (
    <div className="grid gap-3 rounded-lg border border-line bg-surface p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <label className="text-sm font-semibold text-ink">
            Circuit qui traitera les demandes
          </label>
          <p className="text-xs text-ink-muted">
            Sélectionnez le workflow qui exécutera les étapes et transitions de cette démarche.
          </p>
        </div>
        {selectedCircuit && (
          <span className="inline-flex items-center gap-1.5 rounded-full bg-mfp-green/10 px-2.5 py-0.5 text-xs font-mono font-medium text-mfp-green border border-mfp-green/20">
            <Check className="h-3.5 w-3.5" />
            Sélectionné : {selectedCircuit} {selectedWf ? `(v${selectedWf.version})` : ''}
          </span>
        )}
      </div>

      {official.length > 0 && !search && (
        <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
          <span className="text-[11px] text-ink-muted font-medium">Circuits officiels recommandés :</span>
          {official.map((wf) => {
            const isSelected = selectedCircuit === wf.key
            return (
              <button
                key={wf.key}
                type="button"
                onClick={() => onSelect(wf.key)}
                className={`flex items-center gap-1.5 rounded-md border px-2.5 py-1 text-xs font-mono transition-colors ${
                  isSelected
                    ? 'border-mfp-green bg-mfp-green text-white font-medium shadow-xs'
                    : 'border-line bg-surface-muted hover:border-mfp-green/50 hover:bg-mfp-green/5 text-ink'
                }`}
              >
                <span>⭐ {wf.key}</span>
                <span className={isSelected ? 'text-white/80' : 'text-ink-muted'}>
                  v{wf.version}
                </span>
              </button>
            )
          })}
        </div>
      )}

      <div className="grid gap-2 sm:grid-cols-[1fr_auto] items-center">
        <div className="relative">
          <Search className="absolute left-2.5 top-2.5 h-4 w-4 text-ink-muted pointer-events-none" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Rechercher par clé ou libellé (ex: GIRAFE, E_SERVICE, ACTES)…"
            className={`${INPUT} pl-8 pr-7 py-1.5 text-xs w-full`}
          />
          {search && (
            <button
              type="button"
              onClick={() => setSearch('')}
              className="absolute right-2 top-2 text-ink-muted hover:text-ink p-0.5"
              title="Effacer la recherche"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          )}
        </div>

        {testCount > 0 && (
          <label className="flex items-center gap-1.5 text-xs text-ink-muted hover:text-ink cursor-pointer select-none">
            <input
              type="checkbox"
              checked={showTests}
              onChange={(e) => setShowTests(e.target.checked)}
              className="rounded border-line-strong text-mfp-green focus:ring-mfp-green"
            />
            <span>Afficher les circuits de test ({testCount})</span>
          </label>
        )}
      </div>

      <div className="grid gap-1">
        <select
          value={selectedCircuit}
          onChange={(event) => onSelect(event.target.value)}
          className={`${INPUT} font-mono text-xs`}
        >
          <option value="">— Sélectionner un circuit dans la liste —</option>

          {official.length > 0 && (
            <optgroup label="⭐ Circuits métier officiels / prioritaires">
              {official.map((wf) => (
                <option key={wf.key} value={wf.key}>
                  {wf.key} v{wf.version} — {wf.name}
                </option>
              ))}
            </optgroup>
          )}

          {standard.length > 0 && (
            <optgroup label="📋 Autres circuits métier">
              {standard.map((wf) => (
                <option key={wf.key} value={wf.key}>
                  {wf.key} v{wf.version} — {wf.name}
                </option>
              ))}
            </optgroup>
          )}

          {tests.length > 0 && (
            <optgroup label="🧪 Circuits de test et intégration">
              {tests.map((wf) => (
                <option key={wf.key} value={wf.key}>
                  [TEST] {wf.key} v{wf.version} — {wf.name}
                </option>
              ))}
            </optgroup>
          )}

          {allFiltered.length === 0 && (
            <option value="" disabled>
              Aucun circuit ne correspond à votre recherche "{search}"
            </option>
          )}
        </select>

        <div className="flex items-center justify-between text-[11px] text-ink-muted px-0.5">
          <span>
            {allFiltered.length} circuit{allFiltered.length > 1 ? 's' : ''} disponible{allFiltered.length > 1 ? 's' : ''}
            {!showTests && testCount > 0 && ` (${testCount} circuits de test masqués)`}
          </span>
          {search && (
            <button
              type="button"
              onClick={() => setSearch('')}
              className="underline hover:text-ink"
            >
              Réinitialiser la recherche
            </button>
          )}
        </div>
      </div>
    </div>
  )
}

/**
 * Studio unifie d'un type de demande, en quatre etapes : metadonnees et perimetre,
 * formulaire, circuit, puis document final. Un seul parcours remplace la dichotomie
 * E-Service / Girafe : le type choisi determine le formulaire, le circuit et le modele.
 *
 * Rien n'est publie avant le dernier ecran, et rien n'est invente : le referentiel est
 * immuable (declencheur V13), donc publier cree toujours une NOUVELLE version. Reprendre un
 * type existant ne modifie donc rien : cela prepare la version suivante, et les dossiers
 * deja ouverts restent interpretables avec la version qui les a vus naitre (FRM-04).
 */
export function RequestTypeStudio({
  typeId,
  onClose,
  onPublished,
}: {
  /** Type a reprendre, ou null pour un nouveau type de demande. */
  typeId: string | null
  onClose: () => void
  onPublished: (view: AdminRequestTypeView) => void
}) {
  const detail = useAdminRequestType(typeId)
  const circuits = useDeployedWorkflows()
  const createType = useCreateRequestType()
  const updateType = useUpdateRequestType()
  const createSchema = useCreateFormSchema()
  const publishVersion = usePublishRequestType()
  const uploadTemplate = useUploadDocumentTemplate()

  const [step, setStep] = useState(1)
  const [createdId, setCreatedId] = useState<string | null>(null)
  const [metadata, setMetadata] = useState<Metadata | null>(null)
  const [circuit, setCircuit] = useState<string | null>(null)
  const [mapping, setMapping] = useState<Record<string, string> | null>(null)
  const [jsonText, setJsonText] = useState<string | null>(null)
  const [uiText, setUiText] = useState<string | null>(null)
  const [previewEdited, setPreviewEdited] = useState<Record<string, unknown> | null>(null)
  const [error, setError] = useState<unknown>(null)
  const [result, setResult] = useState<AdminRequestTypeView | null>(null)
  const [pending, setPending] = useState(false)
  const [mode, setMode] = useState<'visual' | 'code'>('visual')
  const [builderModel, setBuilderModel] = useState<FormModel | null>(null)
  const [modeError, setModeError] = useState<string | null>(null)
  const [builderTarget, setBuilderTarget] = useState<
    { mode: 'create' } | { mode: 'edit'; key: string } | null
  >(null)
  const [builderNotice, setBuilderNotice] = useState<string | null>(null)
  const [documentTemplate, setDocumentTemplate] = useState<DocumentTemplateView | null>(null)
  const [documentPattern, setDocumentPattern] = useState<string | null>(null)
  const [documentMappingDraft, setDocumentMappingDraft] = useState<DocumentMapping | null>(null)

  const existing = detail.data ?? null
  const activeId = createdId ?? typeId

  /*
   * Aucun effet de synchronisation : tant que l'agent n'a rien saisi, chaque valeur est
   * derivee du type repris (chargement serveur) ; la premiere frappe fige l'etat edite.
   */
  const shownMetadata: Metadata =
    metadata ??
    (existing
      ? {
          key: existing.key,
          label: existing.label,
          category: existing.category ?? '',
          direction: existing.direction ?? '',
          bureau: existing.bureau ?? '',
          processingDelayDays: existing.processingDelayDays?.toString() ?? '',
          assignedServiceId: existing.assignedServiceId ?? '',
          notes: existing.notes ?? '',
        }
      : { key: '', label: '', category: '', direction: '', bureau: '', processingDelayDays: '', assignedServiceId: '', notes: '' })

  const shownCircuit = circuit ?? existing?.definitionKey ?? ''
  const variables = useDefinition(shownCircuit, shownCircuit !== '').data?.variables ?? []
  const effectiveMapping: Record<string, string> =
    mapping ??
    (existing && existing.definitionKey === shownCircuit ? (existing.fieldMapping ?? {}) : {})

  const shownJson =
    jsonText ?? (existing?.jsonSchema ? JSON.stringify(existing.jsonSchema, null, 2) : '')
  const shownUi = uiText ?? (existing?.uiSchema ? JSON.stringify(existing.uiSchema, null, 2) : '')

  const parsed = useMemo(() => parseSchemaText(shownJson, shownUi), [shownJson, shownUi])
  const fields = useMemo(() => previewFields(parsed), [parsed])
  const previewValues = previewEdited ?? initialValues(parsed.schema ?? undefined, null)

  const shownDocumentTemplate = documentTemplate ?? existing?.documentTemplate ?? null
  const shownDocumentPattern = documentPattern ?? existing?.documentNumberPattern ?? ''
  const documentMappingBase = useMemo(() => {
    const defaults = defaultDocumentMapping(shownDocumentTemplate, fields)
    const saved = existing?.documentMapping
    if (saved && shownDocumentTemplate) {
      for (const [placeholder, value] of Object.entries(saved)) {
        if (typeof value === 'string' && defaults[placeholder] !== undefined) {
          defaults[placeholder] = value
        }
      }
    }
    return defaults
  }, [shownDocumentTemplate, fields, existing])
  const effectiveDocumentMapping = documentMappingDraft ?? documentMappingBase

  /*
   * Modele du constructeur visuel. Tant que l'agent n'a rien modifie, il est derive du
   * texte courant (schema repris) ; la premiere modification fige l'etat edite. Le mode
   * Code reste la source de verite du texte : y revenir reconstruit le modele.
   */
  const initialModel = useMemo(() => readForm(parsed.schema, parsed.uiSchema), [parsed])
  const model = builderModel ?? initialModel
  const modelIssues = useMemo(() => validateModel(model), [model])
  const visualBlocked = model.unsupported.length > 0

  function applyModel(next: FormModel): void {
    const compiled = compileForm(next)
    setBuilderModel(next)
    setJsonText(JSON.stringify(compiled.jsonSchema, null, 2))
    setUiText(JSON.stringify(compiled.uiSchema, null, 2))
    setModeError(null)
  }

  function switchToVisual(): void {
    setModeError(null)
    if (shownJson.trim() === '') {
      setBuilderModel(emptyFormModel())
      setMode('visual')
      return
    }
    const candidate = parseSchemaText(shownJson, shownUi)
    if (candidate.error !== null || candidate.schema === null) {
      setModeError(candidate.error ?? 'Le JSON Schema n’est pas exploitable.')
      return
    }
    const next = readForm(candidate.schema, candidate.uiSchema)
    if (next.unsupported.length > 0) {
      setModeError(
        `Ce schéma contient des constructions que le mode visuel ne sait pas éditer sans perte : ${next.unsupported.join(' ; ')}. Restez en mode Code.`,
      )
      return
    }
    setBuilderModel(next)
    setMode('visual')
  }

  async function saveMetadata(): Promise<void> {
    setError(null)
    setPending(true)
    try {
      let id = activeId
      if (!id) {
        const created = await createType.mutateAsync({
          typeKey: shownMetadata.key.trim(),
          label: shownMetadata.label.trim(),
          category: shownMetadata.category.trim(),
          processingDelayDays: shownMetadata.processingDelayDays.trim() === '' ? null : Number(shownMetadata.processingDelayDays),
          assignedServiceId: shownMetadata.assignedServiceId.trim() || null,
          notes: shownMetadata.notes.trim() || null,
        })
        id = created.id
        setCreatedId(id)
      }
      await updateType.mutateAsync({
        requestTypeId: id,
        input: {
          label: shownMetadata.label.trim(),
          category: shownMetadata.category.trim(),
          direction: shownMetadata.direction.trim(),
          bureau: shownMetadata.bureau.trim(),
          processingDelayDays: shownMetadata.processingDelayDays.trim() === '' ? null : Number(shownMetadata.processingDelayDays),
          assignedServiceId: shownMetadata.assignedServiceId.trim() || null,
          notes: shownMetadata.notes.trim() || null,
        },
      })
      setStep(2)
    } catch (cause) {
      setError(cause)
    } finally {
      setPending(false)
    }
  }

  async function uploadDocument(file: File | undefined): Promise<void> {
    if (!file) {
      return
    }
    setError(null)
    try {
      const uploaded = await uploadTemplate.mutateAsync(file)
      setDocumentTemplate(uploaded)
      setDocumentMappingDraft(null)
    } catch (cause) {
      setError(cause)
    }
  }

  async function publish(): Promise<void> {
    setError(null)
    if (!activeId) {
      setError(new Error('Créez d’abord le brouillon du type de demande.'))
      return
    }
    if (mode === 'visual' && !visualBlocked && modelIssues.length > 0) {
      const detail = modelIssues
        .map((issue) =>
          issue.index === null
            ? issue.message
            : `${model.fields[issue.index]?.label.trim() || 'Champ'} : ${issue.message}`,
        )
        .join(' ; ')
      setError(new Error(`Corrigez le formulaire avant de publier : ${detail}`))
      return
    }
    if (parsed.error !== null || parsed.schema === null) {
      setError(new Error(parsed.error ?? 'Le JSON Schema n’est pas exploitable.'))
      return
    }
    if (shownCircuit === '') {
      setError(new Error('Choisissez le circuit qui traitera les demandes.'))
      return
    }
    setPending(true)
    try {
      const schema = await createSchema.mutateAsync({
        schemaJson: parsed.schema,
        uiSchema: parsed.uiSchema,
      })
      const documentMapping = Object.fromEntries(
        Object.entries(effectiveDocumentMapping).filter(
          ([placeholder, target]) =>
            target.trim() !== '' &&
            (shownDocumentTemplate?.placeholders ?? []).includes(placeholder),
        ),
      )
      const view = await publishVersion.mutateAsync({
        requestTypeId: activeId,
        formSchemaId: schema.id,
        workflowDefinitionKey: shownCircuit,
        // Une liaison vide n'est pas transmise : le moteur n'enregistre alors aucune
        // correspondance entre champs du formulaire et variables du circuit.
        fieldMapping: Object.keys(effectiveMapping).length > 0 ? effectiveMapping : undefined,
        ...(shownDocumentTemplate
          ? { documentTemplateId: shownDocumentTemplate.id }
          : {}),
        ...(shownDocumentPattern.trim() !== ''
          ? { documentNumberPattern: shownDocumentPattern.trim() }
          : {}),
        ...(Object.keys(documentMapping).length > 0 ? { documentMapping } : {}),
      })
      setResult(view)
      onPublished(view)
    } catch (cause) {
      setError(cause)
    } finally {
      setPending(false)
    }
  }

  if (result) {
    return (
      <Panel
        title="Type de demande publié"
        actions={
          <button type="button" onClick={onClose} className={BUTTON}>
            <ArrowLeft className="h-4 w-4" /> Retour à la liste
          </button>
        }
      >
        <p className="text-sm text-ink">
          <span className="font-mono">{result.key}</span> est désormais proposé aux usagers,
          dans sa version {result.version}.
        </p>
        <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          <dt className="text-ink-muted">Circuit</dt>
          <dd className="font-mono text-xs text-ink">{result.definitionKey ?? '—'}</dd>
          <dt className="text-ink-muted">Publiée le</dt>
          <dd className="text-ink">
            {result.publishedAt ? new Date(result.publishedAt).toLocaleString('fr-FR') : '—'}
          </dd>
          <dt className="text-ink-muted">Statut</dt>
          <dd>
            <Badge tone={requestTypeTone(result.status)}>{requestTypeLabel(result.status)}</Badge>
          </dd>
        </dl>
      </Panel>
    )
  }

  if (builderTarget) {
    return (
      <Panel title="Workflow Studio">
        <WorkflowBuilder
          target={builderTarget}
          onClose={() => setBuilderTarget(null)}
          onImported={(imported) => {
            setCircuit(imported.key)
            setMapping({})
            setBuilderNotice(
              `Circuit ${imported.key} importé en version ${imported.version}. Il est sélectionné pour ce type de demande.`,
            )
            setBuilderTarget(null)
          }}
        />
      </Panel>
    )
  }

  const busy =
    pending ||
    createType.isPending ||
    updateType.isPending ||
    createSchema.isPending ||
    publishVersion.isPending ||
    uploadTemplate.isPending

  return (
    <Panel
      title={existing ? `Nouvelle version de ${existing.key}` : 'Nouveau type de demande'}
      actions={
        <button type="button" onClick={onClose} className={BUTTON}>
          <ArrowLeft className="h-4 w-4" /> Retour à la liste
        </button>
      }
    >
      {typeId !== null && (
        <>
          {detail.isLoading && <p className="text-sm text-ink-muted">Chargement du type…</p>}
          <ErrorNote error={detail.error} />
        </>
      )}

      <ol className="mb-5 flex flex-wrap gap-2 text-xs">
        {['Métadonnées & périmètre', 'Form Studio', 'Workflow Studio', 'Document Studio'].map(
          (label, index) => {
            const number = index + 1
            const active = step === number
            const done = step > number
            return (
              <li
                key={label}
                className={`flex items-center gap-1.5 rounded-full border px-3 py-1 ${
                  active
                    ? 'border-mfp-green bg-mfp-green/10 font-medium text-mfp-green'
                    : done
                      ? 'border-line-strong bg-surface-muted text-ink'
                      : 'border-line text-ink-muted'
                }`}
              >
                {done ? <Check className="h-3.5 w-3.5" /> : <span>{number}</span>}
                {label}
              </li>
            )
          },
        )}
      </ol>

      {step === 1 && (
        <div className="grid max-w-xl gap-4">
          {existing ? (
            <p className="rounded-md border border-line bg-surface-muted px-3 py-2 text-xs text-ink-muted">
              La clé <span className="font-mono">{existing.key}</span> est l’identité stable du
              type : elle ne change pas d’une version à l’autre. Le libellé, la catégorie et le
              périmètre par défaut restent modifiables ; les versions déjà publiées, elles, sont
              immuables.
            </p>
          ) : (
            <p className="text-xs text-ink-muted">
              Le type de demande est d’abord créé en brouillon : il n’apparaît dans le catalogue
              des usagers qu’une fois une version publiée.
            </p>
          )}

          <label className="grid gap-1 text-sm">
            <span className="text-ink-muted">Clé (majuscules, chiffres et soulignés)</span>
            <input
              type="text"
              value={shownMetadata.key}
              disabled={existing !== null || busy}
              placeholder="DEMANDE_MEDAILLE"
              onChange={(event) =>
                setMetadata({ ...shownMetadata, key: event.target.value.toUpperCase() })
              }
              className={`${INPUT} font-mono`}
            />
          </label>

          <label className="grid gap-1 text-sm">
            <span className="text-ink-muted">Libellé présenté à l’usager</span>
            <input
              type="text"
              value={shownMetadata.label}
              disabled={busy}
              onChange={(event) => setMetadata({ ...shownMetadata, label: event.target.value })}
              className={INPUT}
            />
          </label>

          <label className="grid gap-1 text-sm">
            <span className="text-ink-muted">Catégorie (facultative)</span>
            <input
              type="text"
              value={shownMetadata.category}
              disabled={busy}
              onChange={(event) => setMetadata({ ...shownMetadata, category: event.target.value })}
              className={INPUT}
            />
          </label>

          <div className="grid gap-4 sm:grid-cols-2">
            <label className="grid gap-1 text-sm">
              <span className="text-ink-muted">Direction émettrice (facultative)</span>
              <input
                type="text"
                value={shownMetadata.direction}
                disabled={busy}
                placeholder="DGFP"
                onChange={(event) =>
                  setMetadata({ ...shownMetadata, direction: event.target.value.toUpperCase() })
                }
                className={`${INPUT} font-mono`}
              />
            </label>

            <label className="grid gap-1 text-sm">
              <span className="text-ink-muted">Bureau émetteur (facultatif)</span>
              <input
                type="text"
                value={shownMetadata.bureau}
                disabled={busy}
                placeholder="BUREAU_SOLDE"
                onChange={(event) =>
                  setMetadata({ ...shownMetadata, bureau: event.target.value.toUpperCase() })
                }
                className={`${INPUT} font-mono`}
              />
            </label>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <label className="grid gap-1 text-sm">
              <span className="text-ink-muted">Délai de traitement (jours)</span>
              <input
                type="number"
                min={0}
                step={1}
                value={shownMetadata.processingDelayDays}
                disabled={busy}
                placeholder="Ex. 15"
                onChange={(event) => setMetadata({ ...shownMetadata, processingDelayDays: event.target.value })}
                className={INPUT}
              />
            </label>
            <label className="grid gap-1 text-sm">
              <span className="text-ink-muted">Service responsable</span>
              <input
                type="text"
                value={shownMetadata.assignedServiceId}
                disabled={busy}
                placeholder="Ex. DGFP / Bureau des actes"
                onChange={(event) => setMetadata({ ...shownMetadata, assignedServiceId: event.target.value })}
                className={INPUT}
              />
            </label>
          </div>

          <label className="grid gap-1 text-sm">
            <span className="text-ink-muted">Notes d’information présentées à l’usager</span>
            <textarea
              rows={3}
              value={shownMetadata.notes}
              disabled={busy}
              placeholder="Précisions utiles sur les conditions ou le traitement de la démarche…"
              onChange={(event) => setMetadata({ ...shownMetadata, notes: event.target.value })}
              className={INPUT}
            />
          </label>

          <p className="text-xs text-ink-muted">
            Ce périmètre est appliqué aux nouvelles demandes : il alimente le cloisonnement des
            dossiers et les placeholders <span className="font-mono">{'${direction}'}</span> /{' '}
            <span className="font-mono">{'${bureau}'}</span> du document final.
          </p>

          <ErrorNote error={error} />

          <div className="flex gap-2 border-t border-line pt-4">
            <button
              type="button"
              disabled={busy || shownMetadata.key.trim() === '' || shownMetadata.label.trim() === ''}
              onClick={() => void saveMetadata()}
              className="flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
            >
              {existing ? 'Enregistrer et continuer' : 'Créer le brouillon et continuer'}
              <ArrowRight className="h-4 w-4" />
            </button>
          </div>
        </div>
      )}

      {step === 3 && (
        <div className="grid max-w-4xl gap-4">
          <CircuitSelector
            circuits={circuits.data ?? []}
            selectedCircuit={shownCircuit}
            onSelect={(chosen) => {
              setCircuit(chosen)
              // Changer de circuit invalide les liaisons : les variables ne sont pas les
              // mêmes d'une définition à l'autre.
              setMapping({})
            }}
          />

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => setBuilderTarget({ mode: 'create' })}
              className={BUTTON}
            >
              <GitBranch className="h-4 w-4" /> Créer un circuit
            </button>
            {shownCircuit !== '' && (
              <button
                type="button"
                onClick={() => setBuilderTarget({ mode: 'edit', key: shownCircuit })}
                className={BUTTON}
              >
                <Pencil className="h-4 w-4" /> Modifier ce circuit
              </button>
            )}
            <span className="text-xs text-ink-muted">
              Le studio visuel compile le circuit en YAML et crée une nouvelle version à
              l’import.
            </span>
          </div>

          {builderNotice && (
            <p className="rounded-md border border-mfp-green bg-mfp-green/10 px-3 py-2 text-xs text-mfp-green">
              {builderNotice}
            </p>
          )}

          <ErrorNote error={circuits.error} />

          {shownCircuit === '' && (
            <p className="text-xs text-ink-muted">
              Choisissez un circuit pour préparer la liaison des champs du formulaire.
            </p>
          )}

          {shownCircuit !== '' && (
            <div className="grid gap-2">
              <p className="text-xs text-ink-muted">
                Liaison des champs (REQ-02) : elle indique au moteur quel champ du formulaire
                alimente quelle variable déclarée par le circuit. Facultative — un formulaire
                peut n’alimenter aucune variable.
              </p>
              {variables.length === 0 ? (
                <p className="rounded-md border border-mfp-yellow bg-mfp-yellow/25 px-3 py-2 text-xs text-ink">
                  Ce circuit ne déclare aucune variable : aucune liaison n’est possible. Publier
                  un formulaire avec des liaisons serait refusé.
                </p>
              ) : (
                <ul className="divide-y divide-line rounded-md border border-line">
                  {fields.length === 0 && (
                    <li className="px-3 py-2 text-xs text-ink-muted">
                      Les champs du formulaire apparaîtront ici dès que le JSON Schema sera
                      exploitable (étape 3).
                    </li>
                  )}
                  {fields.map((field) => (
                    <li
                      key={field.name}
                      className="flex flex-wrap items-center justify-between gap-3 px-3 py-2 text-sm"
                    >
                      <span className="flex items-baseline gap-2">
                        <span className="font-mono text-xs text-ink">{field.name}</span>
                        <span className="text-ink-muted">{field.label}</span>
                      </span>
                      <select
                        value={effectiveMapping[field.name] ?? ''}
                        onChange={(event) => {
                          const target = event.target.value
                          const next = { ...effectiveMapping }
                          if (target === '') {
                            delete next[field.name]
                          } else {
                            next[field.name] = target
                          }
                          setMapping(next)
                        }}
                        className={`${INPUT} font-mono text-xs`}
                      >
                        <option value="">— non lié —</option>
                        {variables.map((variable) => (
                          <option key={variable.key} value={variable.key}>
                            {variable.key} ({variable.type ?? 'type libre'})
                          </option>
                        ))}
                      </select>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <ErrorNote error={error} />

          <div className="flex gap-2 border-t border-line pt-4">
            <button type="button" onClick={() => setStep(2)} disabled={busy} className={BUTTON}>
              <ArrowLeft className="h-4 w-4" /> Précédent
            </button>
            <button
              type="button"
              disabled={shownCircuit === '' || busy}
              onClick={() => setStep(4)}
              className="flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
            >
              Continuer <ArrowRight className="h-4 w-4" />
            </button>
          </div>
        </div>
      )}

      {step === 2 && (
        <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_360px]">
          <div className="grid content-start gap-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-1 rounded-md border border-line-strong p-0.5">
                <button
                  type="button"
                  aria-pressed={mode === 'visual'}
                  onClick={switchToVisual}
                  className={
                    mode === 'visual'
                      ? 'rounded bg-mfp-green px-2.5 py-1 text-xs font-medium text-white'
                      : 'rounded px-2.5 py-1 text-xs text-ink hover:bg-surface-muted'
                  }
                >
                  Visuel
                </button>
                <button
                  type="button"
                  aria-pressed={mode === 'code'}
                  onClick={() => {
                    setMode('code')
                    setModeError(null)
                  }}
                  className={
                    mode === 'code'
                      ? 'rounded bg-mfp-green px-2.5 py-1 text-xs font-medium text-white'
                      : 'rounded px-2.5 py-1 text-xs text-ink hover:bg-surface-muted'
                  }
                >
                  Code
                </button>
              </div>
              <p className="text-xs text-ink-muted">
                Le mode visuel compile le JSON Schema 2020-12 ; le mode Code édite le texte
                source.
              </p>
            </div>

            <ErrorNote error={modeError !== null ? new Error(modeError) : null} />

            {mode === 'visual' ? (
              visualBlocked ? (
                <div className="grid gap-2 rounded-md border border-mfp-yellow bg-mfp-yellow/25 px-3 py-2 text-xs text-ink">
                  <p className="font-medium">Schéma avancé : édition visuelle désactivée.</p>
                  <p>
                    Constructions non prises en charge : {model.unsupported.join(' ; ')}. Le
                    mode visuel ne peut pas les modifier sans perte ; utilisez le mode Code.
                  </p>
                  <button
                    type="button"
                    onClick={() => {
                      setMode('code')
                      setModeError(null)
                    }}
                    className="w-fit rounded-md border border-line-strong bg-surface px-2 py-1 text-xs text-ink hover:bg-surface-muted"
                  >
                    Passer en mode Code
                  </button>
                </div>
              ) : (
                <FormBuilder
                  model={model}
                  issues={modelIssues}
                  disabled={busy}
                  onChange={applyModel}
                />
              )
            ) : (
              <>
                <label className="grid gap-1 text-sm">
                  <span className="text-ink-muted">JSON Schema 2020-12 du formulaire</span>
                  <textarea
                    value={shownJson}
                    disabled={busy}
                    rows={14}
                    spellCheck={false}
                    placeholder={SCHEMA_PLACEHOLDER}
                    onChange={(event) => setJsonText(event.target.value)}
                    className={`${INPUT} font-mono text-xs`}
                  />
                </label>

                <label className="grid gap-1 text-sm">
                  <span className="text-ink-muted">UI Schema (ordre et libellés, facultatif)</span>
                  <textarea
                    value={shownUi}
                    disabled={busy}
                    rows={4}
                    spellCheck={false}
                    placeholder={UI_SCHEMA_PLACEHOLDER}
                    onChange={(event) => setUiText(event.target.value)}
                    className={`${INPUT} font-mono text-xs`}
                  />
                </label>

                <ErrorNote error={parsed.error ? new Error(parsed.error) : null} />
              </>
            )}

            <ErrorNote error={error} />

            <div className="grid gap-2 border-t border-line pt-4">
              <div className="flex flex-wrap gap-2">
                <button type="button" onClick={() => setStep(1)} disabled={busy} className={BUTTON}>
                  <ArrowLeft className="h-4 w-4" /> Précédent
                </button>
                <button
                  type="button"
                  disabled={
                    busy ||
                    parsed.error !== null ||
                    (mode === 'visual' && !visualBlocked && modelIssues.length > 0)
                  }
                  onClick={() => setStep(3)}
                  className="flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
                >
                  Continuer <ArrowRight className="h-4 w-4" />
                </button>
              </div>
              {mode === 'visual' && !visualBlocked && modelIssues.length > 0 && (
                <p className="text-xs text-mfp-red">
                  Corrigez les champs signalés avant de continuer.
                </p>
              )}
            </div>
          </div>

          <div className="grid content-start gap-2">
            <span className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
              Aperçu — ce que verra l’usager
            </span>
            <div className="rounded-lg border border-line bg-surface p-4">
              {parsed.error !== null ? (
                <p className="text-sm text-ink-muted">
                  L’aperçu apparaîtra dès que le formulaire comportera au moins un champ
                  exploitable.
                </p>
              ) : (
                <SchemaForm
                  fields={fields}
                  values={previewValues}
                  disabled
                  onChange={(name, value) =>
                    setPreviewEdited({ ...previewValues, [name]: value })
                  }
                />
              )}
            </div>
            <p className="text-xs text-ink-muted">
              Même rendu que le formulaire réel : l’aperçu est produit par le composant qui sert
              la saisie des usagers, pas par une maquette à part.
            </p>
          </div>
        </div>
      )}

      {step === 4 && (
        <div className="grid max-w-4xl gap-5">
          <section className="grid gap-3 rounded-lg border border-line bg-surface-muted/40 p-4">
            <div>
              <h3 className="text-sm font-semibold text-ink">Modèle du document final</h3>
              <p className="mt-1 text-xs text-ink-muted">
                Déposez un fichier Word <span className="font-mono">.docx</span> contenant des
                placeholders <span className="font-mono">{'${nom_du_champ}'}</span>. Le fichier est
                conservé tel quel, sans modification ; le moteur le transforme en PDF à la clôture
                du dossier. Sans modèle, un PDF standard est produit.
              </p>
            </div>

            <label className="grid gap-1 text-sm">
              <span className="flex items-center gap-1.5 text-ink-muted">
                <Upload className="h-4 w-4" /> Fichier DOCX (10 Mo maximum)
              </span>
              <input
                type="file"
                accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                disabled={busy}
                onChange={(event) => void uploadDocument(event.target.files?.[0])}
                className="text-sm text-ink file:mr-3 file:rounded-md file:border file:border-line-strong file:bg-surface file:px-3 file:py-1.5 file:text-xs file:text-ink hover:file:bg-surface-muted"
              />
            </label>

            {shownDocumentTemplate && (
              <div className="grid gap-2 rounded-md border border-line bg-surface p-3 text-sm">
                <span className="flex items-center gap-2 font-medium text-ink">
                  <FileText className="h-4 w-4 text-mfp-green" />
                  {shownDocumentTemplate.filename}
                </span>
                <p className="font-mono text-[11px] text-ink-muted">
                  {Math.round(shownDocumentTemplate.sizeBytes / 1024)} Ko · SHA-256{' '}
                  {shownDocumentTemplate.sha256Hash.slice(0, 12)}…
                </p>
                {shownDocumentTemplate.placeholders.length === 0 ? (
                  <p className="text-xs text-ink-muted">Aucun placeholder détecté dans ce modèle.</p>
                ) : (
                  <p className="text-xs text-ink-muted">
                    {shownDocumentTemplate.placeholders.length} placeholder
                    {shownDocumentTemplate.placeholders.length > 1 ? 's' : ''} détecté
                    {shownDocumentTemplate.placeholders.length > 1 ? 's' : ''}.
                  </p>
                )}
              </div>
            )}
          </section>

          <label className="grid gap-1 text-sm">
            <span className="text-ink-muted">Format du numéro officiel</span>
            <input
              type="text"
              value={shownDocumentPattern}
              disabled={busy}
              placeholder={DEFAULT_NUMBER_PATTERN}
              onChange={(event) => setDocumentPattern(event.target.value)}
              className={`${INPUT} font-mono`}
            />
            <span className="text-xs text-ink-muted">
              Jetons disponibles : <span className="font-mono">{'{YYYY}'}</span>,{' '}
              <span className="font-mono">{'{DIRECTION}'}</span>,{' '}
              <span className="font-mono">{'{BUREAU}'}</span> et{' '}
              <span className="font-mono">{'{SEQ:4}'}</span> (obligatoire). La séquence reste
              unique par direction et par année.
            </span>
          </label>

          {shownDocumentTemplate && shownDocumentTemplate.placeholders.length > 0 && (
            <div className="grid gap-2">
              <div>
                <h3 className="text-sm font-semibold text-ink">Correspondance des placeholders</h3>
                <p className="mt-1 text-xs text-ink-muted">
                  Chaque placeholder est alimenté par un champ du formulaire ou une valeur système.
                  Une correspondance vide laisse le placeholder non résolu.
                </p>
              </div>
              <ul className="divide-y divide-line rounded-md border border-line bg-surface">
                {shownDocumentTemplate.placeholders.map((placeholder) => {
                  const target = effectiveDocumentMapping[placeholder] ?? ''
                  const known =
                    target === '' ||
                    target.startsWith('form:') ||
                    target.startsWith('system:')
                  return (
                    <li
                      key={placeholder}
                      className="flex flex-wrap items-center justify-between gap-3 px-3 py-2 text-sm"
                    >
                      <span className="font-mono text-xs text-ink">{'${' + placeholder + '}'}</span>
                      <select
                        value={target}
                        disabled={busy}
                        onChange={(event) =>
                          setDocumentMappingDraft({
                            ...effectiveDocumentMapping,
                            [placeholder]: event.target.value,
                          })
                        }
                        className={`${INPUT} max-w-md text-xs`}
                      >
                        <option value="">— non renseigné —</option>
                        {!known && <option value={target}>Littéral : {target}</option>}
                        <optgroup label="Champs du formulaire">
                          {fields.map((field) => (
                            <option key={field.name} value={`form:${field.name}`}>
                              {field.name} — {field.label}
                            </option>
                          ))}
                        </optgroup>
                        <optgroup label="Valeurs système">
                          {SYSTEM_KEYS.map((key) => (
                            <option key={key} value={`system:${key}`}>
                              {key}
                            </option>
                          ))}
                        </optgroup>
                      </select>
                    </li>
                  )
                })}
              </ul>
            </div>
          )}

          <ErrorNote error={error} />

          <div className="grid gap-2 border-t border-line pt-4">
            <div className="flex flex-wrap gap-2">
              <button type="button" onClick={() => setStep(3)} disabled={busy} className={BUTTON}>
                <ArrowLeft className="h-4 w-4" /> Précédent
              </button>
              <button
                type="button"
                disabled={
                  busy ||
                  parsed.error !== null ||
                  (mode === 'visual' && !visualBlocked && modelIssues.length > 0)
                }
                onClick={() => void publish()}
                className="flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
              >
                <Rocket className="h-4 w-4" />
                {pending ? 'Publication…' : existing ? 'Publier la nouvelle version' : 'Publier'}
              </button>
            </div>
            {existing && (
              <p className="text-xs text-ink-muted">
                Publier créera la version {(existing.version ?? 0) + 1} ; la version{' '}
                {existing.version ?? '—'} reste inchangée et continue d’interpréter les dossiers
                déjà ouverts.
              </p>
            )}
          </div>
        </div>
      )}
    </Panel>
  )
}
