import { ArrowDown, ArrowUp, GripVertical, Plus, Trash2 } from 'lucide-react'
import { useState, type DragEvent } from 'react'
import { humanize } from '../../../lib/formSchema'
import { FieldPalette, FIELD_KIND_MIME } from './FieldPalette'
import { FieldPropertyEditor } from './FieldPropertyEditor'
import {
  FIELD_KIND_LABELS,
  newField,
  type BuilderField,
  type FieldKind,
  type FormModel,
  type ModelIssue,
} from './schemaCompiler'

const FIELDS_MIME = 'application/x-form-field-index'

/**
 * Constructeur visuel de formulaire : palette, composition reordonnable (glisser-deposer
 * ou fleches) et inspecteur du champ selectionne. Composant purement controle : toute
 * modification remonte par `onChange`, l'appelant compile et alimente l'apercu.
 */
export function FormBuilder({
  model,
  issues,
  disabled = false,
  onChange,
}: {
  model: FormModel
  issues: ModelIssue[]
  disabled?: boolean
  onChange: (model: FormModel) => void
}) {
  const [selected, setSelected] = useState<number | null>(null)
  const [dragging, setDragging] = useState<number | null>(null)
  const activeIndex =
    selected !== null && selected >= 0 && selected < model.fields.length ? selected : null
  const activeField: BuilderField | null =
    activeIndex !== null ? (model.fields[activeIndex] ?? null) : null

  function add(kind: FieldKind, at?: number): void {
    const field = newField(
      kind,
      model.fields.map((candidate) => candidate.name),
    )
    const fields = [...model.fields]
    const index = at === undefined ? fields.length : Math.min(at, fields.length)
    fields.splice(index, 0, field)
    onChange({ ...model, fields })
    setSelected(index)
  }

  function update(index: number, patch: Partial<BuilderField>): void {
    onChange({
      ...model,
      fields: model.fields.map((field, position) =>
        position === index ? { ...field, ...patch } : field,
      ),
    })
  }

  function rename(index: number, name: string): void {
    const field = model.fields[index]
    if (!field) {
      return
    }
    const autoLabel = field.labelSource !== 'ui' && field.label === humanize(field.name)
    update(index, {
      name,
      ...(autoLabel ? { label: humanize(name), labelSource: 'title' } : {}),
    })
  }

  function move(from: number, to: number): void {
    if (from === to || to < 0 || to >= model.fields.length) {
      return
    }
    const fields = [...model.fields]
    const [moved] = fields.splice(from, 1)
    if (!moved) {
      return
    }
    fields.splice(to, 0, moved)
    onChange({ ...model, fields })
    setSelected(to)
  }

  function remove(index: number): void {
    const fields = model.fields.filter((_, position) => position !== index)
    onChange({ ...model, fields })
    setSelected(fields.length === 0 ? null : Math.min(index, fields.length - 1))
  }

  function dropOn(index: number, event: DragEvent): void {
    event.preventDefault()
    const kind = event.dataTransfer.getData(FIELD_KIND_MIME)
    if (kind !== '') {
      add(kind as FieldKind, index)
    } else {
      const source = Number(event.dataTransfer.getData(FIELDS_MIME))
      if (Number.isInteger(source)) {
        move(source, index)
      }
    }
    setDragging(null)
  }

  const rootIssues = issues.filter((issue) => issue.index === null)

  return (
    <div className="grid gap-4">
      <label className="grid gap-1 text-sm">
        <span className="text-xs text-ink-muted">Titre du formulaire (facultatif)</span>
        <input
          type="text"
          value={model.title}
          disabled={disabled}
          onChange={(event) => onChange({ ...model, title: event.target.value })}
          placeholder="Demande de congé"
          className="rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none disabled:opacity-60"
        />
      </label>

      <div className="grid gap-3 lg:grid-cols-[170px_minmax(0,1fr)_270px]">
        <div className="rounded-md border border-line bg-surface-muted/40 p-3">
          <FieldPalette onAdd={(kind) => add(kind)} disabled={disabled} />
        </div>

        <div className="grid content-start gap-2 rounded-md border border-line p-3">
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold tracking-wide text-ink-muted uppercase">
              Composition
            </p>
            <span className="text-xs text-ink-muted">
              {model.fields.length} champ{model.fields.length > 1 ? 's' : ''}
            </span>
          </div>

          {model.fields.length === 0 && (
            <div
              onDragOver={(event) => event.preventDefault()}
              onDrop={(event) => {
                event.preventDefault()
                const kind = event.dataTransfer.getData(FIELD_KIND_MIME)
                if (kind !== '') {
                  add(kind as FieldKind)
                }
              }}
              className="grid place-items-center gap-2 rounded-md border border-dashed border-line-strong px-4 py-10 text-center"
            >
              <Plus className="h-5 w-5 text-ink-muted" />
              <p className="text-sm text-ink-muted">
                Ajoutez un premier champ depuis la palette.
              </p>
            </div>
          )}

          {model.fields.map((field, index) => {
            const active = index === activeIndex
            const invalid = issues.some((issue) => issue.index === index)
            return (
              <div
                key={index}
                draggable={!disabled}
                onClick={() => setSelected(index)}
                onDragStart={(event) => {
                  setDragging(index)
                  event.dataTransfer.setData(FIELDS_MIME, String(index))
                  event.dataTransfer.effectAllowed = 'move'
                }}
                onDragEnd={() => setDragging(null)}
                onDragOver={(event) => event.preventDefault()}
                onDrop={(event) => dropOn(index, event)}
                className={`flex cursor-pointer items-start gap-2 rounded-md border px-2.5 py-2 text-sm ${
                  active ? 'border-mfp-green bg-mfp-green/5' : 'border-line bg-surface'
                } ${dragging === index ? 'opacity-50' : ''}`}
              >
                <GripVertical className="mt-0.5 h-4 w-4 shrink-0 text-ink-muted" />
                <div className="min-w-0 flex-1">
                  <p className="flex flex-wrap items-baseline gap-2 font-medium text-ink">
                    {field.label.trim() !== '' ? field.label : '(sans libellé)'}
                    {field.required && (
                      <span className="text-[11px] font-normal text-mfp-red">obligatoire</span>
                    )}
                    {invalid && (
                      <span className="text-[11px] font-normal text-mfp-red">à corriger</span>
                    )}
                  </p>
                  <p className="truncate font-mono text-[11px] text-ink-muted">
                    {field.name} · {FIELD_KIND_LABELS[field.kind]}
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-1">
                  <button
                    type="button"
                    aria-label={`Monter ${field.label}`}
                    title="Monter"
                    disabled={disabled || index === 0}
                    onClick={(event) => {
                      event.stopPropagation()
                      move(index, index - 1)
                    }}
                    className="rounded p-1 text-ink-muted hover:bg-surface-muted hover:text-ink disabled:opacity-30"
                  >
                    <ArrowUp className="h-3.5 w-3.5" />
                  </button>
                  <button
                    type="button"
                    aria-label={`Descendre ${field.label}`}
                    title="Descendre"
                    disabled={disabled || index === model.fields.length - 1}
                    onClick={(event) => {
                      event.stopPropagation()
                      move(index, index + 1)
                    }}
                    className="rounded p-1 text-ink-muted hover:bg-surface-muted hover:text-ink disabled:opacity-30"
                  >
                    <ArrowDown className="h-3.5 w-3.5" />
                  </button>
                  <button
                    type="button"
                    aria-label={`Supprimer ${field.label}`}
                    title="Supprimer"
                    disabled={disabled}
                    onClick={(event) => {
                      event.stopPropagation()
                      remove(index)
                    }}
                    className="rounded p-1 text-ink-muted hover:bg-mfp-red/10 hover:text-mfp-red disabled:opacity-30"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            )
          })}

          {rootIssues.length > 0 && (
            <ul className="grid gap-1 rounded-md border border-mfp-red bg-mfp-red/5 px-2.5 py-2 text-xs text-mfp-red">
              {rootIssues.map((issue) => (
                <li key={issue.message}>{issue.message}</li>
              ))}
            </ul>
          )}
        </div>

        <div className="rounded-md border border-line bg-surface p-3">
          {activeField !== null && activeIndex !== null ? (
            <FieldPropertyEditor
              field={activeField}
              index={activeIndex}
              issues={issues}
              disabled={disabled}
              onChange={(patch) => update(activeIndex, patch)}
              onNameChange={(name) => rename(activeIndex, name)}
            />
          ) : (
            <p className="text-sm text-ink-muted">
              Sélectionnez un champ pour modifier son libellé, sa clé et ses contraintes.
            </p>
          )}
        </div>
      </div>
    </div>
  )
}
