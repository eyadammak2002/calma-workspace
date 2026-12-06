# Diagrammes de séquence – Sprint 2 (Jira CW123)

Diagrammes PlantUML du Sprint 2 de Calma WorkSpace. Ils suivent le style du diagramme **US02 - Connexion**
(fichier « UC 02:connexion », fourni à part et inchangé) : `autonumber`, stéréotypes `actor` / `boundary` / `control` /
`participant` / `database`, cas d'erreur en `alt`, libellés en français. Seul le code PlantUML est versionné ; aucune
image n'est générée.

Vérification de la syntaxe, sans produire d'image :

```bash
java -jar plantuml.jar -checkonly -charset UTF-8 docs/uml/sequence/*.puml
```

## Correspondance diagramme, user story et ticket

| Fichier | User story | Ticket | Numéro dans le code |
|---|---|---|---|
| `US09-reserver-salle.puml` | US09 – Réserver une salle (individuelle ou groupe) | CW123-61 | US09 (création), US15 (récapitulatif et prix) |
| `US09b-reservation-autorisation-parentale.puml` | US09b – Réservation d'un élève du secondaire avec acceptation parentale | CW123-61 | US2 |
| `US10-consulter-mes-reservations.puml` | US10 – Consulter mes réservations à venir et passées | CW123-62 | US12 |
| `US11-choisir-creneau.puml` | US11 – Choisir parmi les créneaux disponibles | CW123-63 | US13 |
| `US12-definir-tarifs.puml` | US12 – Définir les tarifs horaires et journaliers par type de salle | CW123-64 | US14 |

Les commentaires du code utilisent une autre numérotation que Jira (dernière colonne). Les titres des diagrammes
suivent la numérotation Jira.

## Acteurs

| Acteur | Nom dans le code | Source |
|---|---|---|
| Inscrit | `Role.INSCRIT` | `calmaworkBE/.../entities/enums/Role.java` |
| Élève du secondaire | `Role.INSCRIT` avec `Profil.ELEVE_SECONDAIRE` (pas de rôle propre) | `.../entities/enums/Profil.java` |
| Parent | `Role.PARENT` ; ou, sans compte, le destinataire du lien envoyé à `AutorisationParentale.emailParent` | `Role.java`, `.../entities/AutorisationParentale.java` |
| Gérant | `Role.GERANT` | `Role.java` |
| Messagerie (externe) | `EmailService` (`JavaMailSender`, SMTP) | `.../service/impl/EmailService.java` |
| Tâche planifiée | `AutorisationEcheancesJob` (`@Scheduled`, toutes les 5 min) | `.../service/impl/AutorisationEcheancesJob.java` |

Les profils `ETUDIANT`, `DEVELOPPEUR` et `ENTREPRENEUR` réservent comme un inscrit ordinaire. Les rôles
`AGENT_SUIVI` et `AGENT_PAIEMENT` n'interviennent pas dans ces user stories.

## Protection des appels authentifiés

1. Client : `roleGuard` vérifie la session et le rôle déclaré dans `data.roles` de la route (`/reserver`,
   `/mes-reservations` : `INSCRIT` ; `/gerant/tarifs` : `GERANT`).
2. Client : `authInterceptor` ajoute `Authorization: Bearer <token>` aux appels vers l'API.
3. Serveur : `JwtAuthenticationFilter` vérifie la signature et l'expiration (`JwtService.parse`), la liste noire
   (`TokenBlacklistService.isBlacklisted(jti)`) et que le compte est actif (`UserRepository.findByEmail`).
4. Serveur : règles d'URL de `SecurityConfig` puis `@PreAuthorize("hasRole(...)")` sur les contrôleurs.
5. Erreurs : 401 (réponse écrite par `RestAuthenticationEntryPoint`) : `authInterceptor` termine la session
   (`expireSession()`) et renvoie vers `/login` ; 403 (`RestAccessDeniedHandler`) : renvoi vers `/acces-refuse`.

## Dépendances entre diagrammes

```
UC 02:connexion  <-- ref --  US09, US09b (élève et parent connecté), US10, US11, US12
US11 - Choisir un créneau  <-- ref --  US09 (choix du créneau avant le récapitulatif)
US09 - Réserver  <-- ref --  US09b (étapes communes : créneau, vérifications, tarif)
US09 - Réserver  -- ref -->  US09b (profil ELEVE_SECONDAIRE)
```

- Tous les diagrammes dont l'acteur est authentifié commencent par un `ref` vers « UC 02:connexion ».
- US09 renvoie vers US09b à l'endroit où le code teste `Profil.ELEVE_SECONDAIRE` ; US09b renvoie vers US09 pour
  les étapes communes au lieu de les redessiner.
- Dans US09b, le parent qui répond par le lien reçu par e-mail n'est pas authentifié
  (`/api/autorisations/public/**` en `permitAll`) ; le parent qui répond depuis son espace passe par « UC 02:connexion ».

## Hypothèses et écarts entre le code et les user stories

1. **Titre de l'US11 incomplet** dans l'énoncé (« Choisir parmi les créneaux disponibles et … »). Le diagramme
   couvre ce que fait le code : liste des créneaux valides (`GET /api/salles/{id}/creneaux-valides`) puis
   pré-validation du créneau choisi (`POST /api/reservations/validate-slot`). Le récapitulatif avec le prix
   (`POST /api/reservations/preview`) est dessiné dans US09, car il précède la confirmation.
2. **Deux canaux de réponse du parent** (US09b) : lien public avec jeton à usage unique, ou espace parent (rôle
   `PARENT`). Les deux aboutissent à `AutorisationParentaleServiceImpl.prendreDecision`.
3. **Autorisation parentale** : jeton UUID valable 24 h (`calma.autorisation.expiration-heures`), rappel au parent
   après 12 h sans réponse (`calma.autorisation.rappel-heures`), vérification toutes les 5 minutes
   (`calma.autorisation.verification-ms`). Statuts : `EN_ATTENTE`, `APPROUVEE`, `REFUSEE`, `EXPIREE`,
   `CRENEAU_INDISPONIBLE`, `ANNULEE`. Pendant l'attente, la réservation est `EN_ATTENTE_AUTORISATION` et bloque
   le créneau.
4. **Tarif absent** : si aucun tarif n'est défini pour le type de salle, la réservation est tout de même créée
   avec un montant nul (comportement du code, représenté par un `alt` dans US09). L'user story ne précise pas ce cas.
5. **Prix** : le code retient le moins cher entre le tarif horaire (au prorata des minutes) et le tarif journalier,
   puis déduit l'avantage d'abonnement éventuel (`SubscriptionService`), qui n'apparaît pas dans les user stories du
   Sprint 2.
6. **Élève du secondaire** : une réservation soumise à autorisation ne peut pas être modifiée ; l'élève peut
   l'annuler avant la décision, ce qui rend le lien du parent inutilisable (`cloreSiEnAttente`).
7. **Simplification graphique** : les réponses 401 et 403 sont dessinées depuis `JwtAuthenticationFilter` ; une
   note précise qu'elles sont écrites par `RestAuthenticationEntryPoint` et `RestAccessDeniedHandler`.
8. **Diagramme de connexion** : il n'est pas dans le dépôt. Les `ref` le désignent par son nom,
   « UC 02:connexion ». Le caractère « : » est interdit dans un nom de fichier Windows : si ce diagramme est ajouté
   au dépôt, son nom de fichier devra être adapté (par exemple `UC02-connexion.puml`) et les `ref` mis à jour.
