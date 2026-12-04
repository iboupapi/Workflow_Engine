import { Background, Controls, ReactFlow, type Edge, type Node } from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import { useMemo, type ReactNode } from 'react'
import type {
  WorkflowModel,
  WorkflowStepModel,
  WorkflowStepType,
  WorkflowTransitionModel,
} from './workflowCompiler'

type NodeData = { label: ReactNode; kind: 'step' | 'virtual' }

export type WorkflowSelection =
  | { kind: 'none' }
  | { kind: 'step'; key: string }
  | { kind: 'transition'; source: string; action: string }

const TYPE_TONE: Record<WorkflowStepType, string> = {
  START: 'border-mfp-green bg-mfp-green/10',
  TASK: 'border-line-strong bg-surface',
  END: 'border-mfp-blue bg-mfp-blue/10',
}

const TONE_STROKE: Record<string, string> = {
  success: '#00843f',
  danger: '#e01926',
  warning: '#ff9900',
  info: '#1e88f5',
  neutral: '#73736b',
}

function scopeBadge(scope: WorkflowStepModel['scope']): string | null {
  if (!scope) {
    return null
  }
  if (scope.mode === 'INHERITED') {
    return 'Périmètre hérité'
  }
  if (scope.mode === 'STATIC') {
    return [scope.direction, scope.bureau].filter(Boolean).join(' / ') || 'Périmètre statique'
  }
  return scope.directionExpression ? 'Périmètre dynamique' : 'Périmètre dynamique incomplet'
}

function StepLabel({
  step,
  selected,
  onSelect,
}: {
  step: WorkflowStepModel
  selected: boolean
  onSelect: () => void
}) {
  const badge = scopeBadge(step.scope)
  return (
    <div
      onClick={onSelect}
      className={`workflow-map-node min-w-44 cursor-pointer rounded-md border px-3 py-2 text-left transition-shadow ${
        TYPE_TONE[step.type]
      } ${selected ? 'ring-2 ring-mfp-green ring-offset-2' : ''}`}
    >
      <div className="flex items-center justify-between gap-2">
        <span className="font-mono text-xs text-ink-muted">{step.key || '(clé vide)'}</span>
        <span className="rounded bg-black/5 px-1 text-[9px] font-semibold tracking-wide uppercase">
          {step.type}
        </span>
      </div>
      <div className="text-xs text-ink">{step.name || '(sans libellé)'}</div>
      {step.owners.length > 0 && (
        <div className="mt-1 text-[10px] tracking-wide text-ink-muted uppercase">
          {step.owners.join(', ')}
        </div>
      )}
      {badge && (
        <div className="mt-1 truncate text-[10px] text-ink-muted" title={badge}>
          {badge}
        </div>
      )}
    </div>
  )
}

function VirtualLabel({ target }: { target: string }) {
  const labels: Record<string, string> = {
    INITIATEUR: "Retour à l'initiateur",
    ETAPE_PRECEDENTE: 'Étape précédente',
    RESPONSABLE_TRAITEMENT: 'Responsable du traitement',
  }
  return (
    <div className="workflow-map-virtual min-w-40 rounded-md border border-dashed border-line-strong bg-surface-muted px-3 py-2 text-left">
      <div className="font-mono text-[10px] text-ink-muted">{target}</div>
      <div className="text-xs text-ink">{labels[target] ?? 'Cible virtuelle'}</div>
    </div>
  )
}

function edgeLabel(transition: WorkflowTransitionModel): string {
  const base = transition.ui.label?.trim() || transition.action
  if (transition.ui.confirm?.trim()) {
    return `${base} (confirmation)`
  }
  return transition.condition.trim() ? `${base} ?` : base
}

function buildGraph(
  model: WorkflowModel,
  selection: WorkflowSelection,
  onSelectStep: (key: string) => void,
): { nodes: Node<NodeData>[]; edges: Edge[] } {
  const stepKeys = new Set(model.steps.map((step) => step.key))
  const outgoing = new Map<string, string[]>()
  for (const transition of model.transitions) {
    const targets = outgoing.get(transition.source) ?? []
    targets.push(transition.target)
    outgoing.set(transition.source, targets)
  }

  const depth = new Map<string, number>()
  const starts = model.steps.filter((step) => step.type === 'START').map((step) => step.key)
  const queue: string[] = [...starts]
  for (const key of starts) {
    depth.set(key, 0)
  }
  while (queue.length > 0) {
    const current = queue.shift() as string
    const currentDepth = depth.get(current) ?? 0
    for (const next of outgoing.get(current) ?? []) {
      if (!stepKeys.has(next) || depth.has(next)) {
        continue
      }
      depth.set(next, currentDepth + 1)
      queue.push(next)
    }
  }
  model.steps.forEach((step, index) => {
    if (!depth.has(step.key)) {
      depth.set(step.key, Math.max(0, index))
    }
  })

  const columns = new Map<number, string[]>()
  for (const step of model.steps) {
    const column = depth.get(step.key) ?? 0
    const keys = columns.get(column) ?? []
    keys.push(step.key)
    columns.set(column, keys)
  }

  const byKey = new Map(model.steps.map((step) => [step.key, step]))
  const nodes: Node<NodeData>[] = []
  let maxDepth = 0
  for (const [column, keys] of columns) {
    maxDepth = Math.max(maxDepth, column)
    keys.forEach((key, index) => {
      const step = byKey.get(key)
      if (step) {
        nodes.push({
          id: key,
          position: { x: column * 300, y: index * 150 },
          data: {
            kind: 'step',
            label: (
              <StepLabel
                step={step}
                selected={selection.kind === 'step' && selection.key === step.key}
                onSelect={() => onSelectStep(step.key)}
              />
            ),
          },
          style: { background: 'transparent', border: 'none', padding: 0, width: 'auto' },
        })
      }
    })
  }

  const virtualTargets: string[] = []
  for (const transition of model.transitions) {
    if (
      transition.target &&
      !stepKeys.has(transition.target) &&
      !virtualTargets.includes(transition.target)
    ) {
      virtualTargets.push(transition.target)
    }
  }
  virtualTargets.forEach((target, index) => {
    nodes.push({
      id: target,
      position: { x: (maxDepth + 1) * 300, y: index * 150 },
      data: { kind: 'virtual', label: <VirtualLabel target={target} /> },
      style: { background: 'transparent', border: 'none', padding: 0, width: 'auto' },
    })
  })

  const edges: Edge[] = model.transitions.map((transition, index) => {
    const inSelection =
      selection.kind === 'transition' &&
      selection.source === transition.source &&
      selection.action === transition.action
    const stroke = transition.ui.tone ? TONE_STROKE[transition.ui.tone] : undefined
    return {
      id: `transition-${index}`,
      source: transition.source,
      target: transition.target,
      label: edgeLabel(transition),
      animated: transition.setsHandler,
      style: {
        stroke,
        strokeWidth: inSelection ? 3 : 1.5,
        strokeDasharray: transition.target === 'RESPONSABLE_TRAITEMENT' ? '6 4' : undefined,
      },
      labelStyle: { fontSize: 12, fill: '#1d1d1b' },
      labelBgStyle: { fill: '#ffffed', fillOpacity: 0.9 },
      className: inSelection ? 'workflow-edge-selected' : undefined,
    }
  })

  return { nodes, edges }
}

/** Carte editable : clic sur une etape ou une fleche pour ouvrir l'inspecteur. */
export function WorkflowCanvas({
  model,
  selection,
  onSelect,
}: {
  model: WorkflowModel
  selection: WorkflowSelection
  onSelect: (selection: WorkflowSelection) => void
}) {
  const graph = useMemo(
    () =>
      buildGraph(model, selection, (key) => {
        onSelect({ kind: 'step', key })
      }),
    [model, selection, onSelect],
  )

  return (
    <div className="admin-workflow-canvas h-[640px] w-full overflow-hidden rounded-md border border-line bg-surface">
      <ReactFlow
        nodes={graph.nodes}
        edges={graph.edges}
        fitView
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable={false}
        proOptions={{ hideAttribution: true }}
        onNodeClick={(_event, node) => {
          if (node.data.kind === 'step') {
            onSelect({ kind: 'step', key: node.id })
          }
        }}
        onEdgeClick={(_event, edge) => {
          const index = Number(edge.id.replace('transition-', ''))
          const transition = model.transitions[index]
          if (transition) {
            onSelect({
              kind: 'transition',
              source: transition.source,
              action: transition.action,
            })
          }
        }}
        onPaneClick={() => onSelect({ kind: 'none' })}
      >
        <Background />
        <Controls showInteractive={false} />
      </ReactFlow>
    </div>
  )
}
