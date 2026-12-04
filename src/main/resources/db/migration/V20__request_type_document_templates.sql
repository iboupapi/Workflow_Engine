-- ==============================================================================
-- V20 - Studio des demandes : perimetre du type, modele DOCX et numerotation.
--   request_type          direction/bureau emetteurs par defaut (alimentent le
--                         perimetre du dossier a la soumission)
--   document_template     modele DOCX depose par l'administration (contenu en base,
--                         immuable, placeholders detectes a l'upload)
--   request_type_version  rattachement facultatif du modele et de la numerotation
--                         a la version publiee (une nouvelle version peut changer
--                         de modele sans alterer les dossiers deja clos)
-- Le numero reste incremente atomiquement par (perimetre, annee) : le format
-- d'affichage peut varier, la sequence est commune.
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

ALTER TABLE request_type
    ADD COLUMN IF NOT EXISTS direction varchar(64),
    ADD COLUMN IF NOT EXISTS bureau varchar(64);

CREATE TABLE IF NOT EXISTS document_template (
    id uuid NOT NULL,
    filename varchar(255) NOT NULL,
    mime_type varchar(128) NOT NULL,
    size_bytes bigint NOT NULL,
    sha256_hash varchar(64) NOT NULL,
    content bytea NOT NULL,
    placeholders jsonb NOT NULL DEFAULT '[]'::jsonb,
    uploaded_at timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT document_template_pkey PRIMARY KEY (id),
    CONSTRAINT ck_document_template_size CHECK (size_bytes > 0),
    CONSTRAINT ck_document_template_sha256 CHECK (sha256_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_document_template_mime CHECK (mime_type IN (
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    ))
);

ALTER TABLE request_type_version
    ADD COLUMN IF NOT EXISTS document_template_id uuid,
    ADD COLUMN IF NOT EXISTS document_number_pattern varchar(128),
    ADD COLUMN IF NOT EXISTS document_mapping jsonb;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_rtv_document_template'
    ) THEN
        ALTER TABLE request_type_version
            ADD CONSTRAINT fk_rtv_document_template
            FOREIGN KEY (document_template_id) REFERENCES document_template (id);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_rtv_document_template
    ON request_type_version (document_template_id);

-- Le contenu d'un modele n'est jamais modifie ni supprime par le runtime.
DROP TRIGGER IF EXISTS trg_immutable ON document_template;
CREATE TRIGGER trg_immutable
    BEFORE UPDATE OR DELETE ON document_template
    FOR EACH ROW EXECUTE FUNCTION forbid_protected_mutation();

-- Le format peut contenir des separateurs (ACTE/2026/DGFP/0001) : la contrainte
-- vérifie la forme generale, le service applique le format exact.
ALTER TABLE generated_document
    DROP CONSTRAINT IF EXISTS ck_generated_document_number;
ALTER TABLE generated_document
    ADD CONSTRAINT ck_generated_document_number CHECK (
        document_number ~ '^[A-Z0-9]+([-/][A-Z0-9]+)*$'
        AND length(document_number) <= 64
    );
