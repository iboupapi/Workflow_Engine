# Schéma du format YAML natif du moteur de workflow - Version 2

Référence transmise à l'équipe de recette pour la conversion des fichiers
`eservice-workflow.yaml` et `girafe-workflow.yaml`. Ce format est le **seul**
accepté par `POST /api/admin/workflows/import` : aucun adaptateur multi-syntaxe
n'est maintenu (décision assumée : deux syntaxes doubleraient la surface à tester).

Exemple complet : `src/main/resources/workflows/girafe-workflow.yaml`.

## Changements Version 2

- **Bloc `document`** (nouveau) : Configuration du document final rattachée au circuit (BF-30)
- **Bloc `effects`** (nouveau) : Opérations ordonnées sur transitions (BF-07, BF-08)
- **Cible `CREER_ENFANT`** (nouvelle) : Création de workflow enfant pour projet de lettre (BF-20-BF-26)
- **Effet `ASSIGN_NUMBER`** (nouveau) : Numérotation automatique (BF-28)
- **Effet `GENERATE_DOCUMENT`** (nouveau) : Génération document (BF-29)
- **Bloc `stamp`** (nouveau) : Cachet configurable (BF-33)
- **Bloc `verification`** (nouveau) : Vérification publique par QR code (Sprint 8)

## Bloc `definition`

||| Champ     | Type    | Obligatoire | Règle                                                     |
|||-----------|---------|-------------|-----------------------------------------------------------|
||| `key`     | string  | oui         | Clé fonctionnelle unique (ex. `GIRAFE_ACTES`)             |
||| `name`    | string  | non         | Libellé lisible                                           |
||| `version` | integer | non         | **Purement informatif, ignoré** : la version est attribuée par la base (max + 1) |

## Bloc `settings` (facultatif, sans valeur = garde désactivée)

||| Champ                             | Type    | Effet moteur                                                     |
|||-----------------------------------|---------|------------------------------------------------------------------|
||| `maxActiveInstancesPerInitiator`   | integer | Plafond de dossiers ACTIVE par initiateur et par version (`> 0` pour activer, sinon 409 au-delà) |
||| `maxActiveInstancesPerType`        | integer | Plafond de dossiers ACTIVE par initiateur **et par type d'acte** (variable `natureActe`) : `> 0` autorise un seul dossier en cours par nature ; combinable avec le plafond par initiateur |
||| `activeInstanceLimits`             | liste   | **MOT-05** — plafond de dossiers actifs par **rôle initiateur** ET par type d'acte, appliqué sous verrou. Liste d'entrées `{ role, maxPerType, maxPerInitiator }` : la règle ne s'applique qu'aux initiateurs portant `role` (ex. seul `AGENT_BUREAU`, les chefs ne sont pas plafonnés). Cumulé au plus restrictif avec les deux plafonds ci-dessus |
||| `resumeStrategyDefault`           | string  | `FROM_REJECTING_STEP` (défaut si absent) : après rejet, la re-validation saute directement à l'étape émettrice ; `FROM_START` : reprise linéaire normale |

## Bloc `entryPoints` (facultatif, liste vide = démarrage sur la première étape `START`)

||| Champ          | Type   | Règle                                                              |
|||----------------|--------|---------------------------------------------------------------------|
||| `role`         | string | Rôle métier autorisé à initier depuis ce point : le demandeur doit le porter (sinon 403). Voir `condition` |
||| `startStepKey` | string | Étape de départ (alias accepté : `step`) : `START` toujours autorisée ; `TASK` uniquement si déclarée ici, sinon 400 ; `END` toujours refusée |
||| `condition`    | string | (facultatif) Condition SpEL d'éligibilité (même liste blanche que les transitions, ex. le cas retraite). Évaluée à `/start` pour le rôle du point d'entrée ; condition non satisfaite = 403 |

## Bloc `variables` (**obligatoire**, peut être vide)

Clés de dossier autorisées dans les conditions SpEL. Toute autre clé en condition
est refusée à l'import (400). Une liste vide signifie « aucune condition autorisée ».
Étendre la liste avant d'utiliser une nouvelle clé.

## Bloc `document` (facultatif, niveau racine)

Configuration du document final généré à la clôture (étape END). Remplace le rattachement
du document au type de demande (request_type_version) pour Girafe et autres circuits
qui génèrent leur propre document.

||| Champ                 | Type    | Règle                                                                                                   |
|||-----------------------|---------|----------------------------------------------------------------------------------------------------------|
||| `templateId`          | string  | Identifiant du modèle DOCX déposé via `POST /api/admin/document-templates` (facultatif : modèle par défaut utilisé) |
||| `numberPattern`       | string  | Masque de numérotation du document (facultatif : `ACT-{YYYY}-{DIRECTION}-{SEQ:4}` par défaut). Variables : `{YYYY}` (année), `{DIRECTION}` (direction du dossier), `{BUREAU}` (bureau du dossier), `{SEQ:N}` (séquence sur N chiffres) |
||| `numberScope`         | string  | Périmètre de numérotation (facultatif : direction du dossier par défaut). Si spécifié, remplace la direction pour la séquence (ex. `DGFP` pour tous les actes d'une direction) |
||| `fieldMapping`        | objet   | (facultatif) Correspondance placeholders du modèle → données du dossier. Format : `{ "placeholder": "source" }` où source peut être `form:champFormulaire`, `system:valeurSysteme`, ou une valeur littérale |
||| `stamp`               | objet   | (facultatif) Cachet à apposer sur le document, voir ci-dessous                                   |
||| `verification`        | objet   | (facultatif) Vérification publique par QR code, voir ci-dessous (Sprint 8)                      |

### Bloc `stamp` du document (facultatif)

Cachet apposé sur le document final généré. Activable par configuration.

||| Champ        | Type   | Règle                                                                                               |
|||--------------|--------|------------------------------------------------------------------------------------------------------|
||| `enabled`     | bool   | `true` pour activer le cachet (désactivé par défaut)                                            |
||| `imageKey`    | string | Clé de stockage de l'image du cachet (facultatif : image par défaut)                              |
||| `position`    | string | Position sur la page : `top-left`, `top-right`, `bottom-left`, `bottom-right` (facultatif : `bottom-right` par défaut) |
||| `stepKey`     | string | Étape qui appose le cachet (facultatif : étape END par défaut)                                 |

### Bloc `verification` du document (facultatif, Sprint 8)

Vérification publique par QR code. Un code unique est généré et encodé dans un QR code
incrустé sur le document. Le QR code contient l'URL publique de vérification.

||| Champ        | Type   | Règle                                                                                               |
|||--------------|--------|------------------------------------------------------------------------------------------------------|
||| `enabled`     | bool   | `true` pour activer la vérification par QR code (désactivé par défaut)                           |
||| `position`    | string | Position sur la page : `top-left`, `top-right`, `bottom-left`, `bottom-right` (facultatif : `bottom-right` par défaut) |

Exemple de configuration de document :

```yaml
document:
  templateId: "uuid-du-modele-docx"
  numberPattern: "ACTE-{YYYY}-{DIRECTION}-{SEQ:4}"
  numberScope: "DGFP"
  fieldMapping:
    numero: "system:number"
    date: "system:date"
    demandeur: "form:nomDemandeur"
  stamp:
    enabled: true
    position: "bottom-right"
    stepKey: "SGG"
  verification:
    enabled: true
    position: "bottom-right"
```

## Bloc `steps` (au moins une étape `START` et une étape `END`)

||| Champ                  | Type         | Règle                                                        |
|||------------------------|--------------|--------------------------------------------------------------|
||| `key`                  | string       | Unique dans la définition                                    |
||| `name`                 | string       | Libellé lisible (facultatif)                                 |
||| `type`                 | enum         | `START`, `TASK` ou `END`                                     |
||| `requiredDataOnValidate` | list[string] | Données obligatoires à toute action positive sur l'étape (absente, nulle ou blanche = 400 ; jamais contrôlé sur `REJETER`) |
||| `owners`               | list[string] | Rôles responsables de l'étape : boîte de réception **et** droit d'agir (`/start`, `/transition`). Absent = étape sans action possible (refus par défaut). Le rôle réservé `ADMIN` y est **interdit** (un administrateur n'est pas validateur) ; mappings métier à confirmer au §14 |
||| `scope`                | objet        | (facultatif) Périmètre de traitement de l'étape, voir ci-dessous. **Appliqué à la bannette INBOX et au droit d'agir** |

### Bloc `scope` d'une étape (facultatif)

Décrit la direction/bureau destinataire de l'étape. Le bloc est reconnu, validé,
persisté (`workflow_step.scope_config`), inclus dans l'empreinte d'import, restitué
par `GET /api/workflows/{key}` et **appliqué par le moteur** : un dossier n'entre
dans la bannette INBOX d'un agent, et celui-ci ne peut agir dessus, que si la
direction et le bureau effectifs de l'étape correspondent à ceux portés par son jeton.

||| Champ                  | Type   | Règle                                                                 |
|||------------------------|--------|------------------------------------------------------------------------|
||| `mode`                 | enum   | `INHERITED`, `STATIC` ou `PAYLOAD_DYNAMIC` (casse et espaces normalisés) |
||| `direction`            | string | `STATIC` uniquement, **obligatoire** ; code de direction ≤ 128 caractères |
||| `bureau`               | string | `STATIC` uniquement, facultatif ; code de bureau ≤ 128 caractères      |
||| `direction_expression` | string | `PAYLOAD_DYNAMIC` uniquement, **obligatoire** ; expression SpEL (même liste blanche que les transitions) |
||| `bureau_expression`    | string | `PAYLOAD_DYNAMIC` uniquement, facultatif ; expression SpEL             |

## Bloc `transitions`

||| Champ       | Type   | Règle                                                                                          |
|||-------------|--------|-------------------------------------------------------------------------------------------------|
||| `source`    | string | Doit référencer une étape déclarée, sinon 400                                                  |
||| `action`    | string | Déclencheur libre (ex. `VALIDER`, `REJETER`, `TRANSMETTRE`) ; `REJETER` a un traitement dédié (mémorisation de l'étape émettrice, données non contrôlées) ; `IMPUTER` désigne la personne via la variable `assignee` (400 sans elle, traçée en `to_actor`) ; `REJET_DEFINITIF` clôt le dossier en `REJECTED_FINAL` (rejet administratif définitif, distinct de l'annulation usager `CANCELLED`) |
||| `target`    | string | Étape déclarée, ou cible virtuelle : `INITIATEUR` (étape d'initiation via l'historique), `ETAPE_PRECEDENTE` (dernière étape traversée), `RESPONSABLE_TRAITEMENT` (étape où le traitement a été fait, mémorisée par la transition `setsHandler`, voir ci-dessous), `CREER_ENFANT` (crée un workflow enfant, voir ci-dessous) |
||| `condition` | string | Expression SpEL **facultative** ; absente = transition inconditionnelle (repli évalué en dernier) |
||| `setsHandler` | bool | (facultatif) **Marqueur de traitement** : au franchissement de cette transition, le moteur mémorise l'acteur (`handler_actor_id`) et l'étape d'origine (`handler_step_key`) sur le dossier. Cible de la reprise `RESPONSABLE_TRAITEMENT` (traitement délégué **ou** direct). **Obligatoire** (au moins une transition marquée) si une transition utilise la cible `RESPONSABLE_TRAITEMENT` (sinon 400) ; plusieurs transitions marquées sont autorisées (délégation et traitement direct) |
||| `effects`    | liste  | (facultatif) Liste ordonnée d'opérations à exécuter lors de la transition, voir ci-dessous                      |
||| `ui`        | objet | (facultatif) Présentation du bouton et règles de saisie associées, voir ci-dessous |

### Bloc `effects` d'une transition (facultatif)

Liste ordonnée d'opérations exécutées dans la même transaction que la transition.
Si une opération échoue, toute la transition est annulée (rollback).

||| Effet             | Paramètres                              | Description                                                                                               |
|||-------------------|-----------------------------------------|-----------------------------------------------------------------------------------------------------------|
||| `SET_HANDLER`      | (aucun)                                | Marqueur interne : équivalent à `setsHandler: true` sur la transition (pour conversion)               |
||| `ASSIGN_NUMBER`    | `scope` (string, facultatif)           | Numérotation automatique : attribue un numéro selon le pattern du bloc `document`                 |
||| `GENERATE_DOCUMENT` | (aucun)                                | Génère le document final (PDF) à la clôture (étape END) avec numéro et cachet configurés         |
||| `CREER_ENFANT`     | `workflowKey` (string), `startStep` (string) | Crée un workflow enfant (projet de lettre) avec la clé et l'étape de départ spécifiés        |

Exemple d'effects :

```yaml
transitions:
  - source: "NUMEROTEUR"
    action: "VALIDER"
    target: "OFFICIEL_VALIDE"
    effects:
      - ASSIGN_NUMBER
      - GENERATE_DOCUMENT
```

### Cible virtuelle `CREER_ENFANT`

Crée un workflow enfant (projet de lettre) lié au dossier parent. Le parent conserve
une référence vers l'enfant (`child_instance_id`), et l'enfant a `parent_instance_id`.
Un parent peut avoir au plus un enfant (cardinalité maximale 1). La délivrance de l'enfant
clôture le parent.

### Bloc `ui` d'une transition (facultatif)

Décrit le bouton affiché pour l'action et les règles de saisie qui l'accompagnent.
Absent = libellé déduit de l'action et couleur neutre ; la console n'invente ni
libellé ni règle.

||| Champ             | Type         | Règle                                                                                                                                                    |
|||-------------------|--------------|----------------------------------------------------------------------------------------------------------------------------------------------------------|
||| `label`           | string       | Libellé du bouton, 80 caractères maximum                                                                                                                 |
||| `tone`            | enum         | `success`, `danger`, `warning`, `info` ou `neutral` ; à défaut, couleur déduite (`REJET*` → danger, `IMPUTER` → info, `VALIDER`/`SOUMETTRE`/`SIGNER` → success) |
||| `confirm`         | string       | Message de confirmation affiché dans une modale avant exécution, 200 caractères maximum ; absent = exécution directe                                      |
||| `comment.required`| bool         | Motif obligatoire : l'API refuse l'action sans commentaire (400), y compris hors console                                                                 |
||| `comment.choices` | list[string] | Motifs proposés dans la liste (120 caractères maximum, sans doublon ni vide) ; la saisie d'un autre motif reste possible. Absent = champ libre            |
||| `imputation`      | bool         | Réservé à l'action `IMPUTER` (400 sinon) : la console ouvre la modale de choix du destinataire                                                           |

### Conditions SpEL autorisées

- Forme canonique : `#variables['cle']` (l'écriture historique `variables['cle']` est acceptée puis normalisée ; la forme canonique est validée, stockée et évaluée).
- Autorisés : littéraux, `#variables` (et lui seul : `#this`, `#root`, `@beans` refusés), accès indexés `[...]`, comparaisons (`==`, `!=`, `<`, `<=`, `>`, `>=`), logique (`and`, `or`, `!`), ternaire, Elvis.
- **Interdits** : `T(...)`, `new`, tout appel de méthode (y compris `.length()`, `.put()`), toute affectation, accès `.class`, sélections/projections de collections, opérateur `matches`, identifiants nus.
- Limites : 500 caractères, imbrication de 10 niveaux.
- À l'exécution, le contexte est en lecture seule et toute erreur d'évaluation refuse l'action (400) sans basculer sur la transition par défaut.

## Interdits structurels du YAML

Balises d'objets (`!!java...`, `!perso`, `!<uri>`, y compris sur les clés), ancres et
alias (`&`, `*`), fichiers de plus d'un million de caractères, clés dupliquées.

**Champs inconnus refusés** : tout champ non reconnu (faute de frappe comprise) est
rejeté à l'import (400) avec son nom et son chemin — une erreur de saisie ne doit pas
désactiver une règle en silence.

## Versionnage et idempotence

- Chaque contenu nouveau crée la version suivante ; les dossiers en cours gardent leur version.
- L'empreinte SHA-256 porte sur le contenu canonique (conditions normalisées, listes triées, commentaires et indentation ignorés, `version` exclu) : un réimport à l'identique renvoie HTTP 200 sans nouvelle version ; un changement réel crée N+1.
- Chaque import écrit une ligne d'audit (`workflow_import_audit`) : clé, version, auteur authentifié, horodatage UTC, empreinte, nom de fichier, contenu conservé, indicateur de création.
- L'import exige un **administrateur nommé** (identité préfixée par l'émetteur, `nomEmetteur:sub`, déclarée dans `auth.admin.subjects`), sinon 403. Voir `docs/authentification.md`.
