# Console de test du moteur de workflow (Phase 2)

Interface React pour piloter le circuit E-Service pendant la recette : consulter les
dossiers, visualiser la carte d'un circuit et créer une demande.

## Prérequis

Backend démarré en profil `dev` (voir `../src/main/resources/application-dev.yml`) :

- `TEST_ISSUER_SECRET` défini — sans lui le backend refuse de démarrer ;
- circuit importé via `POST /api/admin/workflows/import` (aucun import automatique) ;
- émetteur HMAC local exposant `GET /api/dev/tokens` (un jeton de test par rôle moteur).

## Commandes

- `npm install` — installe les dépendances ;
- `npm run dev` — console sur http://localhost:5173 ;
- `npm run build` — vérification des types (strict) puis build de production ;
- `npm run lint` — oxlint ;
- `npm run api:generate` — régénère `src/api/schema.d.ts` depuis `/v3/api-docs`
  (backend démarré avec `SWAGGER_ENABLED=true`).

`src/api/types.ts` **dérive ses types de `schema.d.ts`** : après régénération du schéma,
une recompilation révèle toute rupture de contrat avec le moteur.

## Utilisation

1. Choisir un jeton de test dans la barre supérieure (CITOYEN, CHEF_DIVISION,
   AGENT_TRAITEMENT, DLEC, DGFP…).
2. **Dossiers** — bannettes `MINE` / `INBOX` (`ALL` est réservé aux administrateurs et
   auditeurs), détail du dossier, actions possibles et historique.
3. **Circuit** — carte statique du circuit (étapes, rôles responsables, transitions).
4. **Nouvelle demande** — création d'un dossier sur un point d'entrée du circuit.

L'imputation (`IMPUTER`) ouvre une modale de choix de l'agent : la console transmet la
variable `assignee` portant l'**identité certifiée** du destinataire (ex.
`test:dev-agent_traitement`). Les libellés, couleurs, confirmations et motifs des boutons
d'action viennent du bloc `ui:` du circuit (mode dégradé : libellés déduits de l'action).

## Espace administration et Form Studio

Le jeton doit être un **administrateur nommé** (`auth.admin.subjects`), pas seulement
porteur d'un rôle. L'éditeur d'E-Service propose trois étapes : métadonnées, circuit,
formulaire.

À l'étape 3, deux modes coexistent :

- **Visuel** (défaut) : palette de champs, composition réordonnable (glisser-déposer ou
  flèches) et inspecteur (libellé, clé, aide, obligatoire, contraintes). Le studio
  compile en temps réel le JSON Schema 2020-12 et le UI Schema (`ui:order`, widgets).
- **Code** : édition directe des deux textes JSON. Revenir au mode visuel reconstruit le
  modèle ; un schéma utilisant des constructions non représentables (objets imbriqués,
  `$ref`, `oneOf`, …) reste en mode Code plutôt que d'être altéré.

Les champs de pièce jointe sont émis en `type: string` / `format: binary`, avec les
annotations `x-accept` (types MIME) et `x-max-size-bytes` (taille). La console les
applique dans le formulaire ; le serveur conserve sa propre liste de types et sa taille
maximale comme dernier rempart.

## Workflow Studio

L'étape 2 de l'éditeur E-Service permet de **créer un circuit** (bouton « Créer un
circuit ») ou de **modifier le circuit sélectionné** (bouton « Modifier ce circuit »).
Le studio charge la définition via `GET /api/workflows/{key}` et travaille sur un
brouillon local ; rien n'est envoyé tant que l'import n'est pas confirmé.

- **Canvas** : étapes et transitions du circuit, cibles virtuelles (`INITIATEUR`,
  `ÉTAPE_PRÉCÉDENTE`, `RESPONSABLE_TRAITEMENT`) en pointillés. Un clic sur une étape ou
  une flèche ouvre l'inspecteur correspondant.
- **Palette** : presets d'étapes (dépôt, instruction, avis, validation, signature,
  clôture, étape vide) ajoutés avec une clé unique.
- **Inspecteur d'étape** : clé (propagée aux transitions et points d'entrée), libellé,
  type, rôles responsables, données requises et **périmètre** (`Hérité`, `Statique`,
  `Dynamique`). Le mode dynamique propose les variables déclarées et une expression
  avancée.
- **Inspecteur de transition** : action, libellé (80 caractères), tonalité,
  confirmation (200 caractères), commentaire obligatoire et motifs, imputation
  (`IMPUTER`), et une ou plusieurs routes (cible, condition SpEL, `setsHandler`).
- **Paramètres du circuit** : plafonds de dossiers actifs, stratégie de reprise,
  variables, points d'entrée. Les champs YAML non représentés sont conservés.
- **YAML** : bouton « Voir le YAML » pour relire le résultat compilé et le copier.
  L'import envoie ce YAML à `POST /api/admin/workflows/import`, après une confirmation
  explicite indiquant la version qui sera créée.

Le studio valide localement (clés, doublons, cibles, conditions, rôles `ADMIN`
interdits, `scope`) et affiche les erreurs bloquantes et les avertissements. La
validation serveur reste l'autorité finale. Le bloc `scope:` est versionné et appliqué
par le moteur à la bannette INBOX comme au droit d'agir : le dossier n'apparaît qu'aux
agents dont la direction/bureau correspondent au périmètre effectif de l'étape.
