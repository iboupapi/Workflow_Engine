\set ON_ERROR_STOP on

BEGIN;

CREATE TEMP TABLE purge_defs ON COMMIT DROP AS
SELECT id, definition_key
FROM workflow_definition
WHERE definition_key LIKE 'ATOM\_%' ESCAPE '\'
   OR definition_key LIKE 'ATTACHMENT\_DEF\_%' ESCAPE '\'
   OR definition_key LIKE 'DOCUMENT\_CIRCUIT\_%' ESCAPE '\'
   OR definition_key LIKE 'IMMUT\_%' ESCAPE '\'
   OR definition_key LIKE 'RACE\_%' ESCAPE '\';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM workflow_definition d
        JOIN purge_defs p ON p.id = d.id
        WHERE d.definition_key IN ('E_SERVICE_DEMANDE', 'GIRAFE_ACTES')
    ) THEN
        RAISE EXCEPTION 'Garde-fou : une définition de production figure dans le périmètre de purge.';
    END IF;
END $$;

CREATE TEMP TABLE purge_instances ON COMMIT DROP AS
SELECT wi.id
FROM workflow_instance wi
WHERE wi.definition_id IN (SELECT id FROM purge_defs);

CREATE TEMP TABLE purge_rtv ON COMMIT DROP AS
SELECT rtv.id, rtv.request_type_id, rtv.form_schema_id
FROM request_type_version rtv
WHERE rtv.definition_id IN (SELECT id FROM purge_defs);

CREATE TEMP TABLE purge_forms ON COMMIT DROP AS
SELECT DISTINCT form_schema_id AS id FROM purge_rtv;

CREATE TEMP TABLE purge_submissions ON COMMIT DROP AS
SELECT rs.id
FROM request_submission rs
WHERE rs.instance_id IN (SELECT id FROM purge_instances)
UNION
SELECT rs.id
FROM request_submission rs
WHERE rs.request_type_version_id IN (SELECT id FROM purge_rtv);

CREATE TEMP TABLE purge_request_types ON COMMIT DROP AS
SELECT DISTINCT request_type_id AS id FROM purge_rtv;

CREATE TEMP TABLE purge_steps ON COMMIT DROP AS
SELECT ws.id
FROM workflow_step ws
WHERE ws.definition_id IN (SELECT id FROM purge_defs);

\echo '--- Périmètre de purge ---'
SELECT
    (SELECT count(*) FROM purge_defs) AS definitions,
    (SELECT count(DISTINCT definition_key) FROM purge_defs) AS cles,
    (SELECT count(*) FROM purge_instances) AS instances,
    (SELECT count(*) FROM purge_steps) AS etapes,
    (SELECT count(*) FROM purge_rtv) AS versions_type,
    (SELECT count(*) FROM purge_submissions) AS soumissions;

DELETE FROM request_attachment
WHERE submission_id IN (SELECT id FROM purge_submissions);

DELETE FROM request_submission_revision
WHERE submission_id IN (SELECT id FROM purge_submissions);

DELETE FROM generated_document
WHERE instance_id IN (SELECT id FROM purge_instances);

DELETE FROM request_submission
WHERE id IN (SELECT id FROM purge_submissions);

DELETE FROM workflow_history
WHERE instance_id IN (SELECT id FROM purge_instances);

DELETE FROM workflow_instance
WHERE id IN (SELECT id FROM purge_instances);

DELETE FROM request_type_version
WHERE id IN (SELECT id FROM purge_rtv);

DELETE FROM request_type rt
WHERE rt.id IN (SELECT id FROM purge_request_types)
  AND NOT EXISTS (
      SELECT 1 FROM request_type_version rtv WHERE rtv.request_type_id = rt.id
  );

DELETE FROM form_schema fs
WHERE fs.id IN (SELECT id FROM purge_forms)
  AND NOT EXISTS (
      SELECT 1 FROM request_type_version rtv WHERE rtv.form_schema_id = fs.id
  );

DELETE FROM workflow_transition
WHERE source_step_id IN (SELECT id FROM purge_steps);

DELETE FROM workflow_step
WHERE id IN (SELECT id FROM purge_steps);

DELETE FROM workflow_import_audit
WHERE definition_key IN (SELECT definition_key FROM purge_defs);

DELETE FROM workflow_definition
WHERE id IN (SELECT id FROM purge_defs);

\echo '--- État après purge ---'
SELECT
    (SELECT count(*) FROM workflow_definition) AS definitions_restantes,
    (SELECT count(DISTINCT definition_key) FROM workflow_definition) AS cles_restantes,
    (SELECT count(*) FROM request_type) AS types_restants,
    (SELECT count(*) FROM form_schema) AS formulaires_restants;

SELECT definition_key, count(*) AS versions
FROM workflow_definition
GROUP BY definition_key
ORDER BY definition_key;

COMMIT;
