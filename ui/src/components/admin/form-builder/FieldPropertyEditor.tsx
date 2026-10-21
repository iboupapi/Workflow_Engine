import {
  ACCEPT_OPTIONS,
  FIELD_KIND_LABELS,
  type BuilderField,
  type FieldKind,
  type ModelIssue,
} from './schemaCompiler'

const INPUT =
  'rounded-md border border-line-strong bg-surface p-1.5 text-sm text-ink focus:border-mfp-green focus:outline-none disabled:opacity-60'

const KINDS = Object.keys(FIELD_KIND_LABELS) as FieldKind[]

/** Valeurs par defaut posees lors d'un changement de type, pour rester utilisable. */
function kindPatch(field: BuilderField, kind: FieldKind): Partial<BuilderField> {
  const patch: Partial<BuilderField> = { kind }
  if (kind === 'file') {
    patch.required = false
    if (field.accept.filter((value) => value.trim() !== '').length === 0) {
      patch.accept = ['application/pdf']
    }
    if (field.maxSizeKb.trim() === '') {
      patch.maxSizeKb = '5120'
    }
  }
  if (
    (kind === 'select' || kind === 'multiselect') &&
    field.options.filter((value) => value.trim() !== '').length === 0
  ) {
    patch.options = ['Option 1', 'Option 2']
  }
  return patch
}

/**
 * Inspecteur du champ selectionne : libelle, cle technique, aide, contraintes et, selon
 * le type, options ou restrictions de depot. Les messages viennent de `validateModel`,
 * pour que l'edition et la publication partagent exactement les memes regles.
 */
export function FieldPropertyEditor({
  field,
  index,
  issues,
  disabled = false,
  onChange,
  onNameChange,
}: {
  field: BuilderField
  index: number
  issues: ModelIssue[]
  disabled?: boolean
  onChange: (patch: Partial<BuilderField>) => void
  onNameChange: (name: string) => void
}) {
  const fieldIssues = issues.filter((issue) => issue.index === index)
  const isStringLike = field.kind === 'text' || field.kind === 'textarea' || field.kind === 'email'

  return (
    <div className="grid content-start gap-3">
      <div>
        <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
          Configuration du champ
        </p>
        <p className="mt-0.5 text-xs text-ink-muted">{FIELD_KIND_LABELS[field.kind]}</p>
      </div>

      <label className="grid gap-1 text-sm">
        <span className="text-xs text-ink-muted">Libellé présenté à l’usager</span>
        <input
          type="text"
          value={field.label}
          disabled={disabled}
          onChange={(event) =>
            onChange({
              label: event.target.value,
              labelSource: field.labelSource === 'ui' ? 'ui' : 'title',
            })
          }
          className={INPUT}
        />
      </label>

      <label className="grid gap-1 text-sm">
        <span className="text-xs text-ink-muted">Clé technique</span>
        <input
          type="text"
          value={field.name}
          disabled={disabled}
          spellCheck={false}
          onChange={(event) => onNameChange(event.target.value)}
          className={`${INPUT} font-mono text-xs`}
        />
        <span className="text-[11px] text-ink-muted">
          Lettre (ou souligné) initiale, puis lettres, chiffres, soulignés, tirets ou points.
          Sert à lier le champ aux variables du circuit.
        </span>
      </label>

      <label className="grid gap-1 text-sm">
        <span className="text-xs text-ink-muted">Aide / description (facultative)</span>
        <textarea
          rows={2}
          value={field.help}
          disabled={disabled}
          onChange={(event) =>
            onChange({
              help: event.target.value,
              helpSource: field.helpSource === 'ui' ? 'ui' : 'description',
            })
          }
          className={INPUT}
        />
      </label>

      <label className="grid gap-1 text-sm">
        <span className="text-xs text-ink-muted">Type de champ</span>
        <select
          value={field.kind}
          disabled={disabled}
          onChange={(event) => onChange(kindPatch(field, event.target.value as FieldKind))}
          className={INPUT}
        >
          {KINDS.map((kind) => (
            <option key={kind} value={kind}>
              {FIELD_KIND_LABELS[kind]}
            </option>
          ))}
        </select>
      </label>

      <label className="flex items-start gap-2 text-sm">
        <input
          type="checkbox"
          checked={field.required}
          disabled={disabled || field.kind === 'file'}
          onChange={(event) => onChange({ required: event.target.checked })}
          className="mt-0.5 h-4 w-4 accent-mfp-green"
        />
        <span>
          <span className="text-ink">Champ obligatoire</span>
          {field.kind === 'file' && (
            <span className="mt-0.5 block text-[11px] text-ink-muted">
              Une pièce jointe ne peut pas être déclarée obligatoire dans le schéma (FRM-05) :
              le contrôle se fait dans le formulaire.
            </span>
          )}
        </span>
      </label>

      {(field.kind === 'select' || field.kind === 'multiselect') && (
        <label className="grid gap-1 text-sm">
          <span className="text-xs text-ink-muted">Options (une par ligne)</span>
          <textarea
            rows={4}
            value={field.options.join('\n')}
            disabled={disabled}
            onChange={(event) => onChange({ options: event.target.value.split('\n') })}
            className={INPUT}
          />
        </label>
      )}

      {field.kind === 'number' && (
        <>
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={field.integer}
              disabled={disabled}
              onChange={(event) => onChange({ integer: event.target.checked })}
              className="h-4 w-4 accent-mfp-green"
            />
            <span className="text-ink">Nombre entier uniquement</span>
          </label>
          <div className="grid grid-cols-2 gap-2">
            <label className="grid gap-1 text-sm">
              <span className="text-xs text-ink-muted">Minimum</span>
              <input
                type="number"
                value={field.minimum}
                disabled={disabled}
                onChange={(event) => onChange({ minimum: event.target.value })}
                className={INPUT}
              />
            </label>
            <label className="grid gap-1 text-sm">
              <span className="text-xs text-ink-muted">Maximum</span>
              <input
                type="number"
                value={field.maximum}
                disabled={disabled}
                onChange={(event) => onChange({ maximum: event.target.value })}
                className={INPUT}
              />
            </label>
          </div>
        </>
      )}

      {isStringLike && (
        <>
          <div className="grid grid-cols-2 gap-2">
            <label className="grid gap-1 text-sm">
              <span className="text-xs text-ink-muted">Longueur min.</span>
              <input
                type="number"
                value={field.minLength}
                disabled={disabled}
                onChange={(event) => onChange({ minLength: event.target.value })}
                className={INPUT}
              />
            </label>
            <label className="grid gap-1 text-sm">
              <span className="text-xs text-ink-muted">Longueur max.</span>
              <input
                type="number"
                value={field.maxLength}
                disabled={disabled}
                onChange={(event) => onChange({ maxLength: event.target.value })}
                className={INPUT}
              />
            </label>
          </div>
          <label className="grid gap-1 text-sm">
            <span className="text-xs text-ink-muted">Expression régulière (facultative)</span>
            <input
              type="text"
              value={field.pattern}
              disabled={disabled}
              spellCheck={false}
              placeholder="^[0-9]{5}$"
              onChange={(event) => onChange({ pattern: event.target.value })}
              className={`${INPUT} font-mono text-xs`}
            />
          </label>
        </>
      )}

      {field.kind === 'file' && (
        <fieldset className="grid gap-2">
          <legend className="text-xs text-ink-muted">Types de fichiers acceptés</legend>
          <div className="grid grid-cols-2 gap-1">
            {ACCEPT_OPTIONS.map((option) => (
              <label key={option.value} className="flex items-center gap-1.5 text-xs text-ink">
                <input
                  type="checkbox"
                  checked={field.accept.includes(option.value)}
                  disabled={disabled}
                  onChange={(event) =>
                    onChange({
                      accept: event.target.checked
                        ? [...field.accept, option.value]
                        : field.accept.filter((value) => value !== option.value),
                    })
                  }
                  className="h-3.5 w-3.5 accent-mfp-green"
                />
                {option.label}
              </label>
            ))}
          </div>
          <label className="grid gap-1 text-sm">
            <span className="text-xs text-ink-muted">Taille maximale (Ko)</span>
            <input
              type="number"
              value={field.maxSizeKb}
              disabled={disabled}
              onChange={(event) => onChange({ maxSizeKb: event.target.value })}
              className={INPUT}
            />
          </label>
          <p className="text-[11px] text-ink-muted">
            Le serveur applique en plus sa propre liste de types et sa taille maximale ; ces
            restrictions s’ajoutent au contrôle de l’interface.
          </p>
        </fieldset>
      )}

      {fieldIssues.length > 0 && (
        <ul className="grid gap-1 rounded-md border border-mfp-red bg-mfp-red/5 px-2.5 py-2 text-xs text-mfp-red">
          {fieldIssues.map((issue) => (
            <li key={issue.message}>{issue.message}</li>
          ))}
        </ul>
      )}
    </div>
  )
}
