export const TEST_WORKFLOW_PREFIXES = [
  'ATOM_',
  'ATTACHMENT_DEF_',
  'ATTACH_DEF_',
  'DOCUMENT_CIRCUIT_',
  'IMMUT_',
  'RACE_',
  'TEST_WORKFLOW_',
  'TEST_',
  'RT_V_',
] as const

export const OFFICIAL_WORKFLOW_KEYS = [
  'GIRAFE_ACTES',
  'E_SERVICE_DEMANDE',
  'PROJET_LETTRE',
  'ETAT_CIVIL',
  'DEMANDE_CONGE',
] as const

export function isTestWorkflowKey(key: string): boolean {
  if (!key) return false
  const upper = key.trim().toUpperCase()
  return TEST_WORKFLOW_PREFIXES.some((prefix) => upper.startsWith(prefix))
}

export function isOfficialWorkflowKey(key: string): boolean {
  if (!key) return false
  const upper = key.trim().toUpperCase()
  return (
    OFFICIAL_WORKFLOW_KEYS.includes(upper as (typeof OFFICIAL_WORKFLOW_KEYS)[number]) ||
    upper.startsWith('GIRAFE') ||
    upper.startsWith('E_SERVICE') ||
    upper.startsWith('ESERVICE') ||
    upper.startsWith('ETAT_CIVIL')
  )
}

export interface WorkflowFilterOptions {
  searchQuery?: string
  includeTests?: boolean
  selectedKey?: string | null
}

export function filterAndSortWorkflows<T extends { key: string; name: string; version?: number }>(
  workflows: T[],
  options: WorkflowFilterOptions = {},
): {
  official: T[]
  standard: T[]
  tests: T[]
  allFiltered: T[]
  totalCount: number
  testCount: number
} {
  const { searchQuery = '', includeTests = false, selectedKey = null } = options
  const searchLower = searchQuery.trim().toLowerCase()

  const totalCount = workflows.length
  let testCount = 0

  const official: T[] = []
  const standard: T[] = []
  const tests: T[] = []

  for (const wf of workflows) {
    const isTest = isTestWorkflowKey(wf.key)
    if (isTest) testCount++

    if (searchLower) {
      const match =
        wf.key.toLowerCase().includes(searchLower) ||
        (wf.name && wf.name.toLowerCase().includes(searchLower))
      if (!match) continue
    }

    if (isTest) {
      if (includeTests || (selectedKey && wf.key === selectedKey)) {
        tests.push(wf)
      }
      continue
    }

    if (isOfficialWorkflowKey(wf.key)) {
      official.push(wf)
    } else {
      standard.push(wf)
    }
  }

  const sortFn = (a: T, b: T) => a.key.localeCompare(b.key)
  official.sort(sortFn)
  standard.sort(sortFn)
  tests.sort(sortFn)

  const allFiltered = [...official, ...standard, ...tests]

  return {
    official,
    standard,
    tests,
    allFiltered,
    totalCount,
    testCount,
  }
}
