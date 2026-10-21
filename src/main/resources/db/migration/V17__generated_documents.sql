-- ==============================================================================
-- V17 - FRM-06 : document final du dossier (PDF genere par le moteur).
-- Le contenu vit hors base (storage_key) comme pour les pieces jointes ; la ligne
-- ne porte que les metadonnees scellees et le NUMERO officiel.
--   document_sequence   compteur par (perimetre emetteur, annee) : l'increment est
--                       atomique (INSERT ... ON CONFLICT ... RETURNING), donc deux
--                       clotures simultanees ne peuvent pas recevoir le meme numero.
--   generated_document  un document par dossier ; numero et empreinte uniques.
-- Immutabilite : aucun UPDATE ni DELETE applicatif (triggers + privileges).
-- Numero : ACT-<annee>-<perimetre>-<sequence sur 4 chiffres> (ex. ACT-2026-DGFP-0042).
-- Idempotente et rejouable sans effet de bord.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS document_sequence (
    number_scope varchar(32) NOT NULL,
    seq_year integer NOT NULL,
    last_value integer NOT NULL,
    CONSTRAINT document_sequence_pkey PRIMARY KEY (number_scope, seq_year),
    CONSTRAINT ck_document_sequence_last_value CHECK (last_value > 0)
);

CREATE TABLE IF NOT EXISTS generated_document (
    id uuid NOT NULL,
    instance_id uuid NOT NULL,
    document_number varchar(64) NOT NULL,
    filename varchar(255) NOT NULL,
    mime_type varchar(128) NOT NULL,
    size_bytes bigint NOT NULL,
    sha256_hash varchar(64) NOT NULL,
    storage_key varchar(1024) NOT NULL,
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT generated_document_pkey PRIMARY KEY (id),
    CONSTRAINT uk_generated_document_number UNIQUE (document_number),
    CONSTRAINT uk_generated_document_storage_key UNIQUE (storage_key),
    CONSTRAINT fk_generated_document_instance FOREIGN KEY (instance_id)
        REFERENCES workflow_instance (id),
    CONSTRAINT ck_generated_document_size CHECK (size_bytes > 0),
    CONSTRAINT ck_generated_document_sha256 CHECK (sha256_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_generated_document_number CHECK (
        document_number ~ '^ACT-[0-9]{4}-[A-Z0-9]{2,16}-[0-9]{4,}$'
    )
);

-- Un seul document final par dossier (la cloture n'a lieu qu'une fois).
CREATE UNIQUE INDEX IF NOT EXISTS uk_generated_document_instance
    ON generated_document (instance_id);

CREATE INDEX IF NOT EXISTS idx_generated_document_created
    ON generated_document (created_at);

-- Moindres privileges : le runtime cree des documents et incremente le compteur,
-- jamais modifier ni supprimer un document emis.
GRANT SELECT, INSERT ON generated_document TO workflow_app;
GRANT SELECT, INSERT, UPDATE ON document_sequence TO workflow_app;

CREATE OR REPLACE FUNCTION enforce_generated_document_seal() RETURNS trigger AS $$
BEGIN
    IF current_user = 'workflow_owner' THEN
        RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
    END IF;
    RAISE EXCEPTION 'Document final % : un document emis est immuable.', OLD.id;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_generated_document_seal ON generated_document;
CREATE TRIGGER trg_generated_document_seal
    BEFORE UPDATE OR DELETE ON generated_document
    FOR EACH ROW EXECUTE FUNCTION enforce_generated_document_seal();
