-- ==============================================================================
-- V16 - FRM-04 : historique des revisions d'une demande.
-- Une demande soumise est immuable (V14) : la saisie initiale ne s'ecrase jamais.
-- Chaque nouvelle saisie du demandeur est AJOUTEE ici, numerotee a partir de 1
-- (version 1 = soumission initiale), avec son auteur, son motif et son horodatage.
-- Le dossier du circuit, lui, continue de travailler sur la derniere revision :
-- les variables de decision sont re-alimentees par la liaison champs -> variables.
--   version      entier >= 1, unique par demande (append-only)
--   form_data    copie integrale de la saisie a cette version (comparaison possible)
--   reason       motif de la revision (facultatif, ex. "correction demandee")
-- Le compte applicatif peut lire et inserer, jamais modifier ni supprimer : une
-- revision est une piece du dossier, pas un brouillon.
-- Idempotente (IF NOT EXISTS / IF EXISTS) et rejouable sans effet de bord.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS request_submission_revision (
    id uuid NOT NULL,
    submission_id uuid NOT NULL,
    version integer NOT NULL,
    form_data jsonb NOT NULL,
    submitted_by varchar(512) NOT NULL,
    reason varchar(1024),
    created_at timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT request_submission_revision_pkey PRIMARY KEY (id),
    CONSTRAINT uk_revision_submission_version UNIQUE (submission_id, version),
    CONSTRAINT fk_revision_submission FOREIGN KEY (submission_id)
        REFERENCES request_submission (id),
    CONSTRAINT ck_revision_version CHECK (version >= 1),
    CONSTRAINT ck_revision_form_data CHECK (jsonb_typeof(form_data) = 'object'),
    CONSTRAINT ck_revision_author CHECK (length(btrim(submitted_by)) > 0)
);

-- PostgreSQL n'indexe pas les colonnes de cles etrangeres (cf. V4) : l'historique
-- d'une demande est lu par ce chemin, dans l'ordre des versions.
CREATE INDEX IF NOT EXISTS idx_revision_submission
    ON request_submission_revision (submission_id, version);

-- Moindres privileges : SELECT/INSERT herites des privileges par defaut (V2) ; le
-- UPDATE et le DELETE ne sont jamais accordes.
GRANT SELECT, INSERT ON request_submission_revision TO workflow_app;

-- Version 1 des demandes deja soumises (donnees anterieures a FRM-04) : la saisie
-- d'origine devient la premiere revision, sans en creer une seconde au rejeu.
INSERT INTO request_submission_revision
    (id, submission_id, version, form_data, submitted_by, reason, created_at)
SELECT gen_random_uuid(), s.id, 1, s.form_data, coalesce(s.submitted_by, 'inconnu'),
       'Soumission initiale', coalesce(s.submitted_at, s.created_at)
FROM request_submission s
WHERE s.status = 'SUBMITTED'
  AND NOT EXISTS (
      SELECT 1 FROM request_submission_revision r WHERE r.submission_id = s.id
  );

-- Scellement : une revision ne se reecrit pas. Le proprietaire garde la main pour
-- une purge d'exploitation (RGPD), comme pour les pieces jointes (V15).
CREATE OR REPLACE FUNCTION enforce_revision_append_only() RETURNS trigger AS $$
BEGIN
    IF current_user = 'workflow_owner' THEN
        RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
    END IF;
    RAISE EXCEPTION 'Revision % : une revision de demande est immuable (append-only).', OLD.id;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_revision_append_only ON request_submission_revision;
CREATE TRIGGER trg_revision_append_only
    BEFORE UPDATE OR DELETE ON request_submission_revision
    FOR EACH ROW EXECUTE FUNCTION enforce_revision_append_only();
