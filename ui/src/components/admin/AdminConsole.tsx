import { Activity, ArrowDownRight, ArrowUpRight, BadgeCheck, Boxes, ChevronRight, CircleHelp, Clock3, FilePlus2, FileText, FlaskConical, GitBranch, LayoutDashboard, LogOut, Menu, Plus, Search, ShieldCheck, Workflow, X } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiDelete, apiGet, apiPatch, apiPost, setToken } from '../../api/client'
import { useAdminRequestTypes, useDeployedWorkflows } from '../../api/hooks'
import { filterAndSortWorkflows } from '../../lib/workflowFilters'
import type { ImportedWorkflow, WorkflowInstance } from '../../api/types'
import { ErrorNote } from '../ui'
import { InstanceDetail } from '../InstanceDetail'
import { AdminRequestTypesView } from './AdminRequestTypesView'
import { AdminTestSandbox } from './AdminTestSandbox'
import { WorkflowBuilder } from './workflow-builder/WorkflowBuilder'

type Section = 'dashboard' | 'workflows' | 'catalogue' | 'audit' | 'sandbox'
type WorkflowTarget = { mode: 'create' } | { mode: 'edit'; key: string }
const NAV: { id: Section; label: string; icon: typeof LayoutDashboard; eyebrow: string }[] = [
  { id: 'dashboard', label: 'Tableau de bord', icon: LayoutDashboard, eyebrow: 'Vue générale' },
  { id: 'workflows', label: 'Workflows', icon: GitBranch, eyebrow: 'Conception & publication' },
  { id: 'catalogue', label: 'Catalogue', icon: Boxes, eyebrow: 'Démarches & formulaires' },
  { id: 'audit', label: 'Suivi & audit', icon: Activity, eyebrow: 'Instances & historique' },
  { id: 'sandbox', label: 'Zone de test', icon: FlaskConical, eyebrow: 'Test & simulation' },
]

export function AdminConsole({ onLogout }: { onLogout: () => void }) {
  const [section, setSection] = useState<Section>('dashboard')
  const [workflowTarget, setWorkflowTarget] = useState<WorkflowTarget | null>(null)
  const [mobileNav, setMobileNav] = useState(false)
  const [notice, setNotice] = useState<string | null>(null)
  const current = NAV.find((item) => item.id === section)!
  const workflows = useDeployedWorkflows()
  const types = useAdminRequestTypes()
  const dashboard = useQuery({ queryKey: ['admin-dashboard'], queryFn: () => apiGet<AdminDashboard>('/api/admin/dashboard') })

  if (workflowTarget) {
    return <WorkflowBuilder target={workflowTarget} onClose={() => setWorkflowTarget(null)} onImported={(result: ImportedWorkflow) => { setNotice(`Le workflow ${result.key} a été publié · version ${result.version}.`); setWorkflowTarget(null) }} />
  }

  return (
    <div className="admin-console">
      <div className="admin-masthead">
        <div className="admin-mark"><span className="admin-mark-symbol">MF</span><span className="admin-mark-copy"><strong>Ministère de la Fonction Publique</strong><small>et de la Transformation du Secteur Public</small></span></div>
        <div className="admin-account"><span className="admin-environment"><i /> Environnement de travail</span><span className="admin-avatar">AD</span><span className="admin-account-copy"><strong>Administration</strong><small>Console de pilotage</small></span><button className="admin-logout" onClick={() => { setToken(null); onLogout() }}><LogOut size={15} /> Se déconnecter</button></div>
      </div>
      <div className="admin-shell">
        <aside className={`admin-rail ${mobileNav ? 'is-open' : ''}`} aria-label="Navigation administration">
          <div className="rail-caption">ESPACE ADMINISTRATEUR</div>
          <nav>{NAV.map(({ id, label, icon: Icon }) => <button key={id} className={`rail-link ${section === id ? 'active' : ''}`} onClick={() => { setSection(id); setMobileNav(false) }}><Icon size={17} /><span>{label}</span>{section === id && <ChevronRight size={15} />}</button>)}</nav>
          <div className="rail-bottom"><div className="rail-secure"><ShieldCheck size={17} /><span><b>Accès sécurisé</b><small>Rôle administrateur vérifié</small></span></div><div className="rail-footer">MOTEUR DE WORKFLOW<br /><span>Version console · 1.0</span></div></div>
        </aside>
        {mobileNav && <button className="rail-scrim" aria-label="Fermer le menu" onClick={() => setMobileNav(false)} />}
        <main className="admin-main">
          <div className="admin-pagehead"><button className="mobile-menu" aria-label="Ouvrir le menu" onClick={() => setMobileNav(true)}><Menu size={19} /></button><div><div className="page-eyebrow">{current.eyebrow}</div><h1>{section === 'dashboard' ? 'Pilotage des démarches' : current.label}</h1><p>{section === 'dashboard' ? 'Suivez l’activité du moteur et accédez rapidement aux espaces de configuration.' : section === 'workflows' ? 'Modélisez les circuits, vérifiez leur structure et publiez une nouvelle version.' : section === 'catalogue' ? 'Gérez les démarches disponibles et leur parcours de publication.' : section === 'audit' ? 'Retrouvez les dossiers en circulation et consultez leur journal de traitement.' : 'Testez en direct le dépôt de n’importe quelle démarche et exécutez son circuit de workflow de bout en bout.'}</p></div>{section === 'dashboard' && <button className="admin-primary page-action" onClick={() => { setWorkflowTarget({ mode: 'create' }); setSection('workflows') }}><Plus size={16} /> Créer un workflow</button>}</div>
          {notice && <div className="admin-notice"><BadgeCheck size={17} />{notice}<button onClick={() => setNotice(null)} aria-label="Fermer"><X size={15} /></button></div>}
          {section === 'dashboard' && <Dashboard workflows={workflows.data ?? []} types={types.data ?? []} dashboard={dashboard.data} loading={workflows.isLoading || types.isLoading || dashboard.isLoading} error={dashboard.error} onCreate={() => { setWorkflowTarget({ mode: 'create' }); setSection('workflows') }} onGo={setSection} />}
          {section === 'workflows' && <WorkflowLibrary onCreate={() => setWorkflowTarget({ mode: 'create' })} onEdit={(key) => setWorkflowTarget({ mode: 'edit', key })} />}
          {section === 'catalogue' && <CatalogWorkspace />}
          {section === 'audit' && <AuditConsole />}
          {section === 'sandbox' && <AdminTestSandbox />}
        </main>
      </div>
    </div>
  )
}

type AdminDashboard = { publishedWorkflowCount: number; activeInstanceCount: number; revisionCount: number; transitionSuccessRate: number | null; transitionSuccessRateNote: string | null }
type Category = { id: string; code: string; label: string; description: string | null }
type RequiredDocument = { id: string; code: string; label: string; required: boolean; mimeTypes: string[]; maxSizeBytes: number | null }

function Dashboard({ workflows, types, dashboard, loading, error, onCreate, onGo }: { workflows: { key: string; name: string; version: number }[]; types: { id: string; key: string; label: string; status: string; publishedAt: string | null }[]; dashboard?: AdminDashboard; loading: boolean; error: unknown; onCreate: () => void; onGo: (section: Section) => void }) {
  const stats = [
    { label: 'Workflows publiés', value: loading ? '—' : dashboard?.publishedWorkflowCount ?? workflows.length, meta: 'Circuits disponibles', icon: GitBranch, color: 'green' },
    { label: 'Instances actives', value: loading ? '—' : dashboard?.activeInstanceCount ?? '—', meta: 'Dossiers en cours de traitement', icon: Activity, color: 'blue' },
    { label: 'Révisions de dossiers', value: loading ? '—' : dashboard?.revisionCount ?? '—', meta: `${types.filter((type) => type.status === 'DRAFT').length} démarche(s) en brouillon`, icon: FileText, color: 'yellow' },
    { label: 'Transitions réussies', value: loading ? '—' : dashboard?.transitionSuccessRate == null ? 'N/D' : `${dashboard.transitionSuccessRate.toFixed(1)} %`, meta: dashboard?.transitionSuccessRateNote ?? 'Taux fourni par le moteur', icon: BadgeCheck, color: 'dark' },
  ]
  const recent = [...types].sort((a, b) => (b.publishedAt ?? '').localeCompare(a.publishedAt ?? '')).slice(0, 5)
  return <div className="dashboard-content">
    <section className="metric-grid">{stats.map(({ label, value, meta, icon: Icon, color }) => <article className="metric-card" key={label}><div className={`metric-icon ${color}`}><Icon size={18} /></div><div className="metric-label">{label}</div><div className="metric-value">{value}</div><div className="metric-meta">{meta}</div></article>)}</section>
    <div className="dashboard-columns"><section className="admin-panel activity-panel"><header className="panel-heading"><div><div className="panel-kicker">ACTIVITÉ RÉCENTE</div><h2>Dernières démarches</h2></div><button className="admin-link" onClick={() => onGo('catalogue')}>Voir le catalogue <ArrowUpRight size={15} /></button></header>{loading ? <div className="admin-loading"><span /> Chargement des données…</div> : recent.length === 0 ? <div className="admin-empty"><FileText size={22} /><b>Aucune démarche enregistrée</b><span>Les publications récentes apparaîtront ici.</span></div> : <div className="recent-list">{recent.map((item) => <button key={item.id} className="recent-row" onClick={() => onGo('catalogue')}><span className="recent-doc"><FileText size={17} /></span><span className="recent-details"><b>{item.label}</b><small>{item.key} · {item.publishedAt ? `Publié le ${new Date(item.publishedAt).toLocaleDateString('fr-FR')}` : 'Brouillon'}</small></span><span className={`status-pill ${item.status.toLowerCase()}`}>{item.status === 'PUBLISHED' ? 'Publié' : item.status === 'DRAFT' ? 'Brouillon' : 'Retiré'}</span><ChevronRight size={16} className="row-chevron" /></button>)}</div>}</section>
      <section className="admin-panel quick-panel"><header className="panel-heading"><div><div className="panel-kicker">ACCÈS RAPIDE</div><h2>À portée de main</h2></div><CircleHelp size={18} className="muted-icon" /></header><button className="quick-action" onClick={onCreate}><span className="quick-symbol green"><Workflow size={18} /></span><span><b>Concevoir un circuit</b><small>Créer un workflow sans écrire de YAML</small></span><ArrowDownRight size={16} /></button><button className="quick-action" onClick={() => onGo('catalogue')}><span className="quick-symbol yellow"><FilePlus2 size={18} /></span><span><b>Configurer une démarche</b><small>Formulaire, pièces et circuit associé</small></span><ArrowDownRight size={16} /></button><button className="quick-action" onClick={() => onGo('audit')}><span className="quick-symbol blue"><Search size={18} /></span><span><b>Rechercher un dossier</b><small>Suivre une instance et son historique</small></span><ArrowDownRight size={16} /></button><div className="security-note"><ShieldCheck size={16} /><span>Les publications sont journalisées et réservées aux administrateurs habilités.</span></div></section></div>
    {error != null ? <div className="dashboard-api-error"><ErrorNote error={error} /></div> : null}
    <section className="dashboard-footnote"><Clock3 size={16} /><span>{dashboard?.transitionSuccessRateNote ?? 'Les indicateurs sont fournis par les endpoints d’administration du moteur.'}</span></section>
  </div>
}

function WorkflowLibrary({ onCreate, onEdit }: { onCreate: () => void; onEdit: (key: string) => void }) {
  const workflows = useDeployedWorkflows()
  const [search, setSearch] = useState('')
  const [showTests, setShowTests] = useState(false)

  const { allFiltered: rows, testCount } = useMemo(
    () =>
      filterAndSortWorkflows(workflows.data ?? [], {
        searchQuery: search,
        includeTests: showTests,
      }),
    [workflows.data, search, showTests],
  )

  return (
    <div className="library-content">
      <section className="workflow-banner">
        <div className="banner-copy">
          <span className="banner-tag"><span /> STUDIO WORKFLOW</span>
          <h2>Chaque démarche suit un circuit maîtrisé.</h2>
          <p>Assemblez les étapes, définissez les rôles responsables et paramétrez les transitions. La validation du moteur contrôle le YAML avant publication.</p>
          <button className="admin-primary" onClick={onCreate}><Plus size={16} /> Nouveau workflow</button>
        </div>
        <div className="banner-map" aria-hidden="true">
          <span className="map-node start">START</span><i />
          <span className="map-node task">TASK</span><i />
          <span className="map-node end">END</span>
        </div>
      </section>

      <section className="admin-panel workflow-table-panel">
        <header className="panel-heading">
          <div>
            <div className="panel-kicker">BIBLIOTHÈQUE</div>
            <h2>Circuits déployés <span className="count-badge">{rows.length}</span></h2>
          </div>
          <span className="api-source">
            Dernière version par clé {!showTests && testCount > 0 ? `· ${testCount} tests masqués` : ''}
          </span>
        </header>

        <div className="table-toolbar">
          <label className="admin-search">
            <Search size={16} />
            <input
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder="Rechercher par clé ou nom…"
            />
          </label>
          {testCount > 0 && (
            <label className="flex items-center gap-1.5 text-xs text-ink-muted hover:text-ink cursor-pointer select-none ml-2">
              <input
                type="checkbox"
                checked={showTests}
                onChange={(e) => setShowTests(e.target.checked)}
                className="rounded"
              />
              <span>Afficher les tests ({testCount})</span>
            </label>
          )}
          <span className="published-mark"><i /> CIRCUITS PUBLIÉS</span>
        </div>

        {workflows.isLoading ? (
          <div className="admin-loading"><span /> Chargement des workflows…</div>
        ) : workflows.error ? (
          <div className="panel-body"><ErrorNote error={workflows.error} /></div>
        ) : rows.length === 0 ? (
          <div className="admin-empty">
            <GitBranch size={23} />
            <b>{search ? 'Aucun circuit trouvé' : 'La bibliothèque est vide'}</b>
            <span>{search ? 'Essayez une autre clé ou un autre libellé.' : 'Créez votre premier workflow depuis le studio.'}</span>
            {!search && <button className="admin-secondary" onClick={onCreate}><Plus size={15} /> Créer un circuit</button>}
          </div>
        ) : (
          <div className="workflow-list">
            {rows.map((item) => (
              <article key={item.key} className="workflow-row">
                <span className="workflow-row-icon"><GitBranch size={18} /></span>
                <span className="workflow-row-main">
                  <b>{item.name}</b>
                  <small><code>{item.key}</code> <span>·</span> Version {item.version}</small>
                </span>
                <span className="published-mark"><i /> DÉPLOYÉ</span>
                <button className="row-edit" onClick={() => onEdit(item.key)}>
                  Ouvrir le studio <ChevronRight size={15} />
                </button>
              </article>
            ))}
          </div>
        )}
      </section>
    </div>
  )
}

function CatalogWorkspace() {
  const queryClient = useQueryClient()
  const types = useAdminRequestTypes()
  const categories = useQuery({ queryKey: ['admin-categories'], queryFn: () => apiGet<Category[]>('/api/admin/categories') })
  const [selectedType, setSelectedType] = useState('')
  const [categoryCode, setCategoryCode] = useState('')
  const [categoryLabel, setCategoryLabel] = useState('')
  const [categoryDescription, setCategoryDescription] = useState('')
  const [editingCategory, setEditingCategory] = useState<Category | null>(null)
  const [docCode, setDocCode] = useState('')
  const [docLabel, setDocLabel] = useState('')
  const [docMime, setDocMime] = useState('application/pdf')
  const [docMax, setDocMax] = useState('10485760')
  const [docRequired, setDocRequired] = useState(true)
  const [catalogMessage, setCatalogMessage] = useState<string | null>(null)
  const documentPath = selectedType ? `/api/admin/request-types/${selectedType}/required-documents` : ''
  const documents = useQuery({ queryKey: ['admin-required-documents', selectedType], enabled: Boolean(selectedType), queryFn: () => apiGet<RequiredDocument[]>(documentPath) })
  const addCategory = useMutation({ mutationFn: () => apiPost<Category>('/api/admin/categories', { code: categoryCode.trim().toUpperCase(), label: categoryLabel.trim(), description: categoryDescription.trim() || null }), onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ['admin-categories'] }); setCategoryCode(''); setCategoryLabel(''); setCategoryDescription(''); setCatalogMessage('La catégorie a été enregistrée.') } })
  const addDocument = useMutation({ mutationFn: () => apiPost<RequiredDocument>(documentPath, { code: docCode.trim().toUpperCase(), label: docLabel.trim(), required: docRequired, mimeTypes: docMime.split(',').map((mime) => mime.trim()).filter(Boolean), maxSizeBytes: Number(docMax) }), onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ['admin-required-documents', selectedType] }); setDocCode(''); setDocLabel(''); setCatalogMessage('La pièce demandée a été ajoutée.') } })
  const updateCategory = useMutation({ mutationFn: (category: Category) => apiPatch<Category>(`/api/admin/categories/${category.id}`, category), onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ['admin-categories'] }); setCatalogMessage('La catégorie a été mise à jour.'); setEditingCategory(null) } })
  const updateDocument = useMutation({ mutationFn: (document: RequiredDocument) => apiPatch<RequiredDocument>(`${documentPath}/${document.id}`, document), onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ['admin-required-documents', selectedType] }) } })
  const deleteDocument = useMutation({ mutationFn: (id: string) => apiDelete<void>(`${documentPath}/${id}`), onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ['admin-required-documents', selectedType] }); setCatalogMessage('La pièce demandée a été supprimée.') } })
  const typeOptions = types.data ?? []
  return <div className="catalog-workspace">
    {catalogMessage && <div className="admin-notice"><BadgeCheck size={17} />{catalogMessage}<button onClick={() => setCatalogMessage(null)} aria-label="Fermer"><X size={15} /></button></div>}
    {editingCategory && <div className="admin-dialog-backdrop" onMouseDown={(event) => { if (event.target === event.currentTarget && !updateCategory.isPending) setEditingCategory(null) }}><section className="admin-dialog" role="dialog" aria-modal="true" aria-labelledby="edit-category-title"><header><div><div className="panel-kicker">CLASSIFICATION</div><h2 id="edit-category-title">Modifier la catégorie</h2></div><button type="button" className="dialog-close" onClick={() => setEditingCategory(null)} disabled={updateCategory.isPending} aria-label="Fermer"><X size={18} /></button></header><form onSubmit={(event) => { event.preventDefault(); updateCategory.mutate(editingCategory) }}><label>Code<input required value={editingCategory.code} onChange={(event) => setEditingCategory({ ...editingCategory, code: event.target.value.toUpperCase().replace(/\s+/g, '_') })} /></label><label>Libellé<input required value={editingCategory.label} onChange={(event) => setEditingCategory({ ...editingCategory, label: event.target.value })} /></label><label>Description<input value={editingCategory.description ?? ''} onChange={(event) => setEditingCategory({ ...editingCategory, description: event.target.value || null })} /></label>{updateCategory.error && <ErrorNote error={updateCategory.error} />}<footer><button type="button" className="admin-secondary" onClick={() => setEditingCategory(null)} disabled={updateCategory.isPending}>Annuler</button><button type="submit" className="admin-primary" disabled={updateCategory.isPending}>{updateCategory.isPending ? 'Enregistrement…' : 'Enregistrer'}</button></footer></form></section></div>}
    <section className="admin-panel category-panel"><header className="panel-heading"><div><div className="panel-kicker">CLASSIFICATION</div><h2>Catégories de démarches</h2></div><span className="count-badge">{categories.data?.length ?? '—'}</span></header><div className="category-layout"><div className="category-list">{categories.isLoading ? <div className="admin-loading"><span /> Chargement des catégories…</div> : categories.error ? <div className="panel-body"><ErrorNote error={categories.error} /></div> : (categories.data ?? []).length === 0 ? <div className="catalog-empty">Aucune catégorie créée pour le moment.</div> : (categories.data ?? []).map((category) => <div className="category-row" key={category.id}><span><b>{category.label}</b><small>{category.code}{category.description ? ` · ${category.description}` : ''}</small></span><button className="admin-link" onClick={() => setEditingCategory(category)}>Modifier</button></div>)}</div><form className="catalog-form" onSubmit={(event) => { event.preventDefault(); addCategory.mutate() }}><div className="form-kicker">NOUVELLE CATÉGORIE</div><label>Code<input required value={categoryCode} onChange={(event) => setCategoryCode(event.target.value)} placeholder="ETAT_CIVIL" /></label><label>Libellé<input required value={categoryLabel} onChange={(event) => setCategoryLabel(event.target.value)} placeholder="État civil" /></label><label>Description<input value={categoryDescription} onChange={(event) => setCategoryDescription(event.target.value)} placeholder="Démarches relatives à l’état civil" /></label>{addCategory.error && <ErrorNote error={addCategory.error} />}<button className="admin-primary" disabled={addCategory.isPending}><Plus size={14} /> {addCategory.isPending ? 'Enregistrement…' : 'Ajouter la catégorie'}</button></form></div></section>
    <AdminRequestTypesView />
    <section className="admin-panel documents-panel"><header className="panel-heading"><div><div className="panel-kicker">CONTRÔLE DES PIÈCES</div><h2>Pièces requises par démarche</h2></div><FileText size={18} className="muted-icon" /></header><div className="documents-content"><label className="catalog-select-label">Démarche<select value={selectedType} onChange={(event) => setSelectedType(event.target.value)}><option value="">Choisir une démarche…</option>{typeOptions.map((type) => <option key={type.id} value={type.id}>{type.label} · {type.key}</option>)}</select></label>{selectedType && <><div className="document-list">{documents.isLoading ? <div className="admin-loading"><span /> Chargement des pièces…</div> : documents.error ? <ErrorNote error={documents.error} /> : (documents.data ?? []).length === 0 ? <p className="catalog-empty">Aucune pièce n’est configurée pour cette démarche.</p> : (documents.data ?? []).map((document) => <div className="document-row" key={document.id}><div className="document-row-main"><label>Libellé<input defaultValue={document.label} onBlur={(event) => event.currentTarget.value !== document.label && updateDocument.mutate({ ...document, label: event.currentTarget.value })} /></label><label>Types MIME<input defaultValue={(document.mimeTypes ?? []).join(', ')} onBlur={(event) => updateDocument.mutate({ ...document, mimeTypes: event.currentTarget.value.split(',').map((mime) => mime.trim()).filter(Boolean) })} /></label><label>Taille max (octets)<input type="number" defaultValue={document.maxSizeBytes ?? ''} onBlur={(event) => updateDocument.mutate({ ...document, maxSizeBytes: event.currentTarget.value ? Number(event.currentTarget.value) : null })} /></label><small>Code : {document.code}</small></div><label className="required-toggle"><input type="checkbox" checked={document.required} onChange={(event) => updateDocument.mutate({ ...document, required: event.target.checked })} /> Obligatoire</label><button className="delete-document" onClick={() => deleteDocument.mutate(document.id)} aria-label={`Supprimer ${document.label}`} title="Supprimer"><X size={15} /></button></div>)}</div><form className="document-form" onSubmit={(event) => { event.preventDefault(); addDocument.mutate() }}><label>Code<input required value={docCode} onChange={(event) => setDocCode(event.target.value)} placeholder="PIECE_IDENTITE" /></label><label>Libellé<input required value={docLabel} onChange={(event) => setDocLabel(event.target.value)} placeholder="Copie de la pièce d’identité" /></label><label>Types MIME<input value={docMime} onChange={(event) => setDocMime(event.target.value)} placeholder="application/pdf, image/jpeg" /></label><label>Taille maximale (octets)<input type="number" min="1" value={docMax} onChange={(event) => setDocMax(event.target.value)} /></label><label className="required-toggle"><input type="checkbox" checked={docRequired} onChange={(event) => setDocRequired(event.target.checked)} /> Pièce obligatoire</label>{addDocument.error && <ErrorNote error={addDocument.error} />}<button className="admin-primary" disabled={addDocument.isPending}><Plus size={14} /> Ajouter une pièce</button></form></>}</div></section>
  </div>
}

function AuditConsole() {
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('')
  const [selected, setSelected] = useState<string | null>(null)
  const query = useQuery({ queryKey: ['admin-audit-instances'], queryFn: () => apiGet<{ content: WorkflowInstance[]; totalElements: number }>('/api/instances?view=ALL&size=100') })
  const rows = useMemo(() => (query.data?.content ?? []).filter((item) => `${item.id} ${item.definitionKey} ${item.currentStepKey} ${item.initiatorId}`.toLowerCase().includes(search.toLowerCase()) && (!status || item.status === status)), [query.data, search, status])
  return <div className="audit-layout"><section className="admin-panel audit-panel"><header className="panel-heading"><div><div className="panel-kicker">REGISTRE DES DOSSIERS</div><h2>Instances du moteur</h2></div><span className="count-badge">{query.data?.totalElements ?? '—'}</span></header><div className="audit-toolbar"><label className="admin-search"><Search size={16} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="ID, workflow, étape, initiateur…" /></label><select className="filter-select" value={status} onChange={(event) => setStatus(event.target.value)}><option value="">Tous les statuts</option><option value="ACTIVE">Actif</option><option value="COMPLETED">Terminé</option><option value="REJECTED_FINAL">Rejeté</option><option value="CANCELLED">Annulé</option></select></div>{query.isLoading ? <div className="admin-loading"><span /> Recherche des instances…</div> : query.error ? <div className="panel-body"><ErrorNote error={query.error} /></div> : rows.length === 0 ? <div className="admin-empty"><Search size={22} /><b>Aucun dossier correspondant</b><span>Modifiez votre recherche ou le filtre de statut.</span></div> : <div className="instance-list">{rows.map((item) => <button key={item.id} className={`instance-row ${selected === item.id ? 'selected' : ''}`} onClick={() => setSelected(item.id)}><span className="instance-status"><i className={item.status.toLowerCase()} /></span><span className="instance-main"><b>{item.definitionKey}</b><small>{item.currentStepKey} · {item.initiatorId || 'Initiateur inconnu'}</small></span><span className="instance-date">{item.createdAt ? new Date(item.createdAt).toLocaleDateString('fr-FR') : '—'}</span><span className={`status-pill ${item.status.toLowerCase()}`}>{item.status === 'ACTIVE' ? 'Actif' : item.status === 'COMPLETED' ? 'Terminé' : item.status === 'REJECTED_FINAL' ? 'Rejeté' : 'Annulé'}</span><ChevronRight size={15} /></button>)}</div>}</section>
    <section className="admin-panel history-panel"><header className="panel-heading"><div><div className="panel-kicker">CONSULTATION DU DOSSIER</div><h2>{selected ? 'Documents & historique' : 'Sélectionnez une instance'}</h2></div><Activity size={17} className="muted-icon" /></header>{!selected ? <div className="history-placeholder"><span className="history-placeholder-icon"><Activity size={23} /></span><b>Fiche dossier en lecture seule</b><p>Choisissez une instance pour consulter la fiche, les pièces jointes, le document final et les motifs d’avis, sans exécuter de transition.</p></div> : <div className="panel-body"><InstanceDetail id={selected} readOnly /></div>}</section>
  </div>
}
