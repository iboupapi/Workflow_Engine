-- ==============================================================================
-- V25 - Catalogue complet des démarches et numérotation du dossier au dépôt (Sprint 7).
--   - request_category : catégories de demandes
--   - request_type : ajout de category_id, processing_delay_days, assigned_service_id, notes
--   - required_document : pièces requises par version de formulaire
--   - workflow_instance : ajout de dossier_number et due_date
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS request_category (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code varchar(64) NOT NULL UNIQUE,
    label varchar(255) NOT NULL,
    description text,
    created_at timestamp with time zone NOT NULL DEFAULT clock_timestamp()
);

ALTER TABLE request_type
    ADD COLUMN IF NOT EXISTS category_id uuid,
    ADD COLUMN IF NOT EXISTS processing_delay_days integer,
    ADD COLUMN IF NOT EXISTS assigned_service_id varchar(64),
    ADD COLUMN IF NOT EXISTS notes text;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_request_type_category'
    ) THEN
        ALTER TABLE request_type
            ADD CONSTRAINT fk_request_type_category
            FOREIGN KEY (category_id) REFERENCES request_category (id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_request_type_category
    ON request_type (category_id);

CREATE TABLE IF NOT EXISTS required_document (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    request_type_version_id uuid NOT NULL,
    code varchar(64) NOT NULL,
    label varchar(255) NOT NULL,
    required boolean NOT NULL DEFAULT true,
    mime_types varchar(255),
    max_size_bytes bigint,
    CONSTRAINT uk_request_version_doc_code UNIQUE (request_type_version_id, code)
);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_required_document_version'
    ) THEN
        ALTER TABLE required_document
            ADD CONSTRAINT fk_required_document_version
            FOREIGN KEY (request_type_version_id) REFERENCES request_type_version (id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_required_document_version
    ON required_document (request_type_version_id);

ALTER TABLE workflow_instance
    ADD COLUMN IF NOT EXISTS dossier_number varchar(64),
    ADD COLUMN IF NOT EXISTS due_date timestamp with time zone;

CREATE INDEX IF NOT EXISTS idx_workflow_instance_dossier_number
    ON workflow_instance (dossier_number);

COMMENT ON COLUMN workflow_instance.dossier_number IS
    'Numéro de dossier officiel attribué lors du dépôt (SOUMIS)';
COMMENT ON COLUMN workflow_instance.due_date IS
    'Date d''échéance calculée du dossier à partir du délai de traitement';

GRANT SELECT, INSERT, UPDATE, DELETE ON request_category TO workflow_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON required_document TO workflow_app;
GRANT SELECT, INSERT, UPDATE ON workflow_instance TO workflow_app;
