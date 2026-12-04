import { useState, useMemo, useEffect, type FormEvent } from 'react'
import { FlaskConical, RotateCcw, Send, Sparkles, ShieldAlert, FolderOpen } from 'lucide-react'
import { useQueryClient } from '@tanstack/react-query'
import { useDefinition, useDevTokens, useInstance, useInstances, useRequestForm, useRequestTypes, useSubmitRequest } from '../../api/hooks'
import { setDevToken, setSimulatedRole, apiGet } from '../../api/client'
import { formFields, initialValues, toFormData } from '../../lib/formSchema'
import { SchemaForm } from '../SchemaForm'
import { InstanceDetail } from '../InstanceDetail'
import { ErrorNote, Badge } from '../ui'
import { statusTone } from '../../lib/status'
import type { SubmissionView } from '../../api/types'

export function AdminTestSandbox() {
  const queryClient = useQueryClient()
  const devTokens = useDevTokens()

  const [selectedApp, setSelectedApp] = useState<string>('')
  const [selectedService, setSelectedService] = useState<string>('')
  const [simulatedRole, setSimulatedRoleState] = useState<string>('CITOYEN')

  const requestTypes = useRequestTypes(selectedApp || undefined, selectedService || undefined)
  const [selectedTypeKey, setSelectedTypeKey] = useState<string>('')
  const [editedValues, setEditedValues] = useState<Record<string, unknown> | null>(null)
  const [selectedInstanceId, setSelectedInstanceId] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const form = useRequestForm(selectedTypeKey || null)
  const submit = useSubmitRequest()

  const instance = useInstance(selectedInstanceId)
  const definition = useDefinition(instance.data?.definitionKey ?? '', Boolean(instance.data?.definitionKey))
  const inbox = useInstances('INBOX', Boolean(selectedInstanceId))
  const allInstances = useInstances('ALL', true)

  useEffect(() => {
    if (instance.data?.id && instance.data.id !== selectedInstanceId) {
      setSelectedInstanceId(instance.data.id)
    }
  }, [instance.data?.id, selectedInstanceId])

  const currentStep = useMemo(() => {
    if (!instance.data?.currentStepKey || !definition.data?.steps) return null
    return definition.data.steps.find((s) => s.key === instance.data.currentStepKey)
  }, [instance.data?.currentStepKey, definition.data?.steps])

  const isAuthorizedForCurrentStep = useMemo(() => {
    if (!currentStep || !currentStep.owners || currentStep.owners.length === 0) return true
    if (simulatedRole === 'ADMIN') return true
    return currentStep.owners.some((owner) => owner.toUpperCase() === simulatedRole.toUpperCase())
  }, [currentStep, simulatedRole])

  async function handleRoleChange(role: string) {
    setSimulatedRoleState(role)
    setSimulatedRole(role)
    setNotice(null)
    try {
      const tokenObj = devTokens.data?.find((t) => t.role === role)
      if (tokenObj?.token) {
        setDevToken(role, tokenObj.token)
      } else {
        const res = await apiGet<{ token?: string }>(`/api/dev/tokens/${role}`)
        if (res.token) {
          setDevToken(role, res.token)
        }
      }
    } catch {
      setDevToken(role, null)
      setNotice('Avertissement : impossible de basculer le jeton JWT, utilisation du rôle simulé par en-tête.')
    }
    // Re-synchroniser les données du dossier après changement de rôle
    void queryClient.invalidateQueries({ queryKey: ['instance'] })
    void queryClient.invalidateQueries({ queryKey: ['actions'] })
    void queryClient.invalidateQueries({ queryKey: ['history'] })
    void queryClient.invalidateQueries({ queryKey: ['instances'] })
  }

  function handleLoadExistingInstance(instanceId: string) {
    setSelectedInstanceId(instanceId)
    setNotice(`Dossier chargé : ${instanceId}`)
    // Rafraîchir toutes les données du dossier
    void queryClient.invalidateQueries({ queryKey: ['instance'] })
    void queryClient.invalidateQueries({ queryKey: ['actions'] })
    void queryClient.invalidateQueries({ queryKey: ['history'] })
    void queryClient.invalidateQueries({ queryKey: ['instances'] })
  }

  const fields = useMemo(
    () => formFields(form.data?.schema, form.data?.uiSchema ?? null),
    [form.data]
  )

  const values = editedValues ?? initialValues(form.data?.schema, null)

  function handleFieldChange(name: string, val: unknown) {
    setEditedValues((prev) => ({ ...(prev ?? values), [name]: val }))
  }

  function handlePrefill() {
    const populated: Record<string, unknown> = {}
    for (const field of fields) {
      if (field.widget === 'number') {
        populated[field.name] = 12345
      } else if (field.widget === 'checkbox') {
        populated[field.name] = true
      } else if (field.widget === 'date') {
        populated[field.name] = new Date().toISOString().split('T')[0]
      } else if (field.widget === 'email') {
        populated[field.name] = 'test.admin@mfp.gouv.sn'
      } else if (field.widget === 'select' && field.options.length > 0) {
        populated[field.name] = field.options[0].value
      } else if (field.widget === 'textarea') {
        populated[field.name] = 'Ceci est un motif ou texte de test généré automatiquement pour la simulation du workflow.'
      } else {
        populated[field.name] = `Test — ${field.label}`
      }
    }
    setEditedValues(populated)
    setNotice('Formulaire pré-rempli avec des données de test.')
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setNotice(null)
    if (!selectedTypeKey) return

    const data = toFormData(fields, values)
    submit.mutate(
      { typeKey: selectedTypeKey, formData: data },
      {
        onSuccess: (submission: SubmissionView) => {
          if (submission.instanceId) {
            setSelectedInstanceId(submission.instanceId)
            setNotice(`Demande soumise avec succès · Dossier ${submission.instanceId}`)
          } else {
            setNotice('Demande soumise, mais aucun identifiant d’instance n’a été renvoyé.')
          }
        },
      }
    )
  }

  function handleReset() {
    setSelectedTypeKey('')
    setEditedValues(null)
    setSelectedInstanceId(null)
    setNotice(null)
  }

  const types = requestTypes.data ?? []

  return (
    <div className="admin-panel max-w-5xl mx-auto p-6 space-y-6">
      <header className="flex items-center justify-between border-b border-line pb-4">
        <div>
          <div className="flex items-center gap-2 text-mfp-green text-xs font-bold uppercase tracking-wider">
            <FlaskConical size={16} /> Zone de test & Simulation de workflow
          </div>
          <h2 className="text-xl font-bold text-ink mt-1">Test en direct de bout en bout</h2>
          <p className="text-xs text-ink-muted mt-1">
            Déposez une demande avec le formulaire dynamique, puis exécutez les transitions du circuit jusqu'à la génération du document final.
          </p>
        </div>
        {selectedInstanceId && (
          <div className="flex gap-2">
            <button
              type="button"
              onClick={() => {
                setSelectedInstanceId(null)
                setNotice(null)
              }}
              className="flex items-center gap-1.5 rounded-md border border-line-strong px-3 py-1.5 text-xs font-medium text-ink hover:bg-surface-muted"
            >
              <FolderOpen size={14} /> Changer de dossier
            </button>
            <button
              type="button"
              onClick={handleReset}
              className="flex items-center gap-1.5 rounded-md border border-line-strong px-3 py-1.5 text-xs font-medium text-ink hover:bg-surface-muted"
            >
              <RotateCcw size={14} /> Nouvelle demande
            </button>
          </div>
        )}
      </header>

      {notice && (
        <div className="rounded-md border border-mfp-green bg-mfp-green/10 px-4 py-3 text-sm text-mfp-green">
          {notice}
        </div>
      )}

      {/* Sélecteur global de dossiers existants */}
      <div className="rounded-lg border border-line bg-surface p-5 space-y-3">
        <div className="flex items-center justify-between">
          <div>
            <h3 className="text-sm font-semibold text-ink">Charger un dossier existant</h3>
            <p className="text-xs text-ink-muted">Sélectionnez un dossier déjà créé pour le tester sans nouvelle soumission.</p>
          </div>
          <FolderOpen size={16} className="text-ink-muted" />
        </div>
        <div className="grid gap-2">
          <label className="text-xs font-medium text-ink-muted">
            Liste des dossiers
          </label>
          <select
            value={selectedInstanceId ?? ''}
            onChange={(e) => {
              if (e.target.value) {
                handleLoadExistingInstance(e.target.value)
              }
            }}
            className="rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
          >
            <option value="">— Sélectionner un dossier —</option>
            {(allInstances.data?.content ?? []).map((inst) => (
              <option key={inst.id} value={inst.id}>
                {inst.dossierNumber || inst.id.slice(0, 8)} - {inst.definitionKey} (Étape: {inst.currentStepKey}) - Initiateur: {inst.initiatorId?.slice(0, 20) || '—'}
              </option>
            ))}
          </select>
        </div>
        {allInstances.isLoading && <p className="text-xs text-ink-muted">Chargement des dossiers…</p>}
        <ErrorNote error={allInstances.error} />
      </div>

      {!selectedInstanceId && (
        <div className="border-t border-line pt-6">
          <div className="flex items-center gap-2 mb-4">
            <div className="h-px bg-line flex-1" />
            <span className="text-xs text-ink-muted uppercase tracking-wider">Ou créer une nouvelle demande</span>
            <div className="h-px bg-line flex-1" />
          </div>
        </div>
      )}

      {!selectedInstanceId ? (
        <div className="space-y-6">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 max-w-xl">
            <div className="grid gap-1.5">
              <label className="text-xs font-medium text-ink-muted">
                Application
              </label>
              <select
                value={selectedApp}
                onChange={(e) => {
                  setSelectedApp(e.target.value)
                  setSelectedTypeKey('')
                }}
                className="rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
              >
                <option value="">— Toutes les applications —</option>
                <option value="E_SERVICES">E-Services</option>
                <option value="Girafe">Girafe</option>
              </select>
            </div>

            <div className="grid gap-1.5">
              <label className="text-xs font-medium text-ink-muted">
                Service
              </label>
              <select
                value={selectedService}
                onChange={(e) => {
                  setSelectedService(e.target.value)
                  setSelectedTypeKey('')
                }}
                className="rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
              >
                <option value="">— Tous les services —</option>
                <option value="DGFP">DGFP</option>
                <option value="DGAP">DGAP</option>
                <option value="RH">RH</option>
              </select>
            </div>
          </div>

          <div className="grid gap-2 max-w-xl">
            <label className="text-xs font-medium text-ink-muted">
              Sélectionnez une démarche publiée
            </label>
            <select
              value={selectedTypeKey}
              onChange={(e) => {
                setSelectedTypeKey(e.target.value)
                setEditedValues(null)
                setNotice(null)
              }}
              className="rounded-md border border-line-strong bg-surface p-2 text-sm text-ink focus:border-mfp-green focus:outline-none"
            >
              <option value="">— Choisir une démarche —</option>
              {types.map((type) => (
                <option key={type.id} value={type.key}>
                  {type.label} ({type.key})
                </option>
              ))}
            </select>
          </div>

          {requestTypes.isLoading && <p className="text-sm text-ink-muted">Chargement des démarches…</p>}
          <ErrorNote error={requestTypes.error} />

          {selectedTypeKey && (
            <div className="border border-line rounded-lg p-5 bg-surface-muted/30 space-y-4">
              <div className="flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-semibold text-ink">Formulaire de demande ({selectedTypeKey})</h3>
                  <p className="text-xs text-ink-muted">Remplissez les champs ou utilisez le pré-remplissage de test.</p>
                </div>
                <button
                  type="button"
                  onClick={handlePrefill}
                  className="flex items-center gap-1.5 rounded-md border border-mfp-green bg-mfp-green/10 px-3 py-1.5 text-xs font-medium text-mfp-green hover:bg-mfp-green/20"
                >
                  <Sparkles size={14} /> Pré-remplir avec des données de test
                </button>
              </div>

              {form.isLoading && <p className="text-sm text-ink-muted">Chargement du formulaire dynamique…</p>}
              <ErrorNote error={form.error} />

              {form.data && (
                <form onSubmit={handleSubmit} className="space-y-4">
                  <SchemaForm
                    fields={fields}
                    values={values}
                    onChange={handleFieldChange}
                    disabled={submit.isPending}
                  />

                  <ErrorNote error={submit.error} />

                  <div className="pt-4 border-t border-line">
                    <button
                      type="submit"
                      disabled={submit.isPending}
                      className="flex items-center gap-1.5 rounded-md bg-mfp-green px-4 py-2 text-sm font-medium text-white hover:bg-mfp-green/90 disabled:opacity-50"
                    >
                      <Send size={15} />
                      {submit.isPending ? 'Soumission en cours…' : 'Soumettre la demande'}
                    </button>
                  </div>
                </form>
              )}
            </div>
          )}
        </div>
      ) : (
        <div className="space-y-6">
          <div className="rounded-lg border border-mfp-green bg-mfp-green/10 p-4 text-sm text-mfp-green flex items-center justify-between">
            <div>
              <b>Dossier instancié avec succès !</b> ID : <span className="font-mono">{selectedInstanceId}</span>
            </div>
            <button
              type="button"
              onClick={handleReset}
              className="rounded-md bg-mfp-green px-3 py-1 text-xs font-medium text-white hover:bg-mfp-green/90"
            >
              Tester une autre démarche
            </button>
          </div>

          <div className="rounded-lg border border-line bg-surface p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-sm font-semibold text-ink">Sélecteur de Rôle / Identité simulée</h3>
                <p className="text-xs text-ink-muted">Changez de rôle en 1 clic pour tester la validation multi-étapes.</p>
              </div>
              <span className="text-xs font-mono rounded bg-surface-muted px-2.5 py-1 text-mfp-green border border-line">
                Rôle simulé : {simulatedRole}
              </span>
            </div>

            <div className="flex flex-wrap gap-2">
              {[
                { role: 'CITOYEN', label: '👤 Citoyen' },
                { role: 'AGENT_TRAITEMENT', label: '🧑‍💼 Agent Instructeur' },
                { role: 'AGENT_BUREAU', label: '🏢 Agent de Bureau' },
                { role: 'CHEF_BUREAU', label: '👔 Chef de Bureau' },
                { role: 'CHEF_DIVISION', label: '👔 Chef de Division' },
                { role: 'DIRECTEUR', label: '🏛️ Directeur / DGFP' },
              ].map((item) => (
                <button
                  key={item.role}
                  type="button"
                  onClick={() => handleRoleChange(item.role)}
                  className={`rounded-md border px-3 py-1.5 text-xs font-medium transition-colors ${
                    simulatedRole === item.role
                      ? 'border-mfp-green bg-mfp-green/10 text-mfp-green'
                      : 'border-line-strong bg-surface text-ink hover:bg-surface-muted'
                  }`}
                >
                  {item.label}
                </button>
              ))}
            </div>

            {!isAuthorizedForCurrentStep && currentStep && currentStep.owners && (
              <div className="rounded-md border border-amber-500 bg-amber-50 p-3 text-sm text-amber-800 flex items-start gap-2">
                <ShieldAlert className="h-5 w-5 text-amber-600 shrink-0 mt-0.5" />
                <div>
                  <b>Accès restreint à l'étape courante</b>
                  <p className="mt-0.5 text-xs">
                    L'étape courante nécessite le rôle {currentStep.owners.join(', ')} (Rôle simulé actuel : {simulatedRole}). Accès non autorisé pour ce rôle.
                  </p>
                </div>
              </div>
            )}
          </div>

          <InstanceDetail id={selectedInstanceId} simulatedRole={simulatedRole} />

          <div className="rounded-lg border border-line bg-surface p-5 space-y-3">
            <h3 className="text-sm font-semibold text-ink">Bannette « À traiter » (INBOX) — {simulatedRole}</h3>
            <p className="text-xs text-ink-muted">Dossiers en attente de traitement pour le rôle actif.</p>
            {inbox.isLoading && <p className="text-xs text-ink-muted">Chargement de la bannette…</p>}
            <ErrorNote error={inbox.error} />
            <div className="space-y-2">
              {(inbox.data?.content ?? []).map((inst) => (
                <div key={inst.id} className="flex items-center justify-between rounded border border-line p-2.5 text-xs">
                  <div>
                    <span className="font-mono font-medium text-ink">{inst.id.slice(0, 8)}</span> · <span className="text-ink-muted">{inst.definitionKey}</span> (Étape : <b className="text-ink">{inst.currentStepKey}</b>)
                  </div>
                  <Badge tone={statusTone(inst.status)}>{inst.status}</Badge>
                </div>
              ))}
              {(inbox.data?.content ?? []).length === 0 && !inbox.isLoading && (
                <p className="text-xs text-ink-muted">Aucun dossier dans la bannette pour ce rôle.</p>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  )
}
