# DAOBANK — Audit technique initial (Phase 0) et vérifications exécutées

## 1. Périmètre et rappel du sujet officiel du TP (volet gRPC)

Exigences officielles transmises pour le projet :
1. Définir 5 opérations métier : consulter un solde, déposer, retirer, virer entre comptes, lister l'historique (complétées dans DAOBANK par `Login` et `ListAccounts` pour l'authentification et le multi-comptes).
2. Version gRPC (périmètre de ce dépôt ; la version RMI est réalisée par un autre binôme et n'est pas incluse ici) : contrat Protocol Buffers (`bank.proto`), génération automatique du code Maven, serveur gRPC + persistance H2, client JavaFX, et historique transmis en flux serveur (*server streaming*).
3. Mesurer le temps moyen de 1 000 appels sur la même machine puis sur deux machines.
4. Fournir les éléments objectifs (facilité de développement, interopérabilité, performance, maintenance) nécessaires à la note de recommandation.

---

## 2. État initial constaté lors de la Phase 0

### 2.1 Architecture Maven multi-modules
- **Parent (`banque`)** : Java 21, encodage UTF-8, `grpc.version = 1.64.0`, `protobuf.version = 3.25.3` (`protoc`), `protobuf-java = 3.25.1` (transitif).
- **`bank-proto`** : contrat `bank.proto` unique compilé via `protobuf-maven-plugin` (`0.6.1`) et `os-maven-plugin` (`1.7.1`).
- **`bank-server`** : serveur gRPC Netty sur le port `50051`, authentification PBKDF2-HMAC-SHA256 (600 000 itérations, sel 16 octets, comparaison en temps constant), sessions en mémoire (`SessionStore`, TTL 30 min), contrôle d'accès par `AuthInterceptor` + vérification systématique `owner_id = userId` dans SQL, base H2 fichier embarquée (`2.2.224`).
- **`bank-client`** : interface JavaFX (`21.0.5`) avec séparation stricte entre `BankGrpcClient` (exécuté dans des `javafx.concurrent.Task` hors du thread graphique) et les contrôleurs FXML (`LoginController`, `DashboardController`, `OperationDialogs`), et représentation monétaire exacte en centimes (`long` / `BigDecimal` via `Money`).

### 2.2 Vérifications réellement exécutées pendant l'audit
- **Compilation complète** des 3 modules avec génération Protobuf/gRPC : **succès**.
- **Tests fonctionnels (`BankClientTest`)** sur base H2 isolée : validation des 7 RPC (`Login`, `ListAccounts`, `GetBalance`, `Deposit`, `Withdraw`, `Transfer`, `GetHistory` en streaming) et des 7 cas d'erreur (`UNAUTHENTICATED`, `NOT_FOUND`, `FAILED_PRECONDITION`, `INVALID_ARGUMENT`).
- **Test de concurrence sur les virements** : 8 threads exécutant 800 virements croisés simultanés `ACC0001 ⇄ ACC0002` entre `demo` et `demo2`. Résultat : **800/800 succès, 0 interblocage (*deadlock*), conservation exacte de la masse monétaire** grâce au verrouillage ordonné `SELECT ... WHERE id IN (?, ?) ORDER BY id FOR UPDATE` dans une transaction SQL atomique.
- **Diagnostic des campagnes CSV existantes** :
  - Campagne du `2026-12-04 23:35` (~227 ms/appel) : causée par l'absence de `DB_CLOSE_DELAY=-1` sur l'URL H2, provoquant la fermeture et la réouverture complète du fichier H2 à chaque appel.
  - Campagnes après ajout de `DB_CLOSE_DELAY=-1` (~0,4 ms à 1,8 ms/appel) : gain d'un facteur > 100, avec une dérive inter-séries liée à l'échauffement progressif du compilateur JIT (client et serveur).

---

## 3. Insuffisances relevées en Phase 0 et corrigées en Phase 1

| Point identifié en Phase 0 | Statut à l'issue de la Phase 1 |
|---|---|
| Modifications locales (`DB_CLOSE_DELAY=-1`, warmup 3 000) non sauvegardées dans Git | Sauvegardées dans le commit `e7f4fd7` |
| Fichiers CSV et verrous LibreOffice non ignorés par `.gitignore` | `.gitignore` mis à jour (fichiers locaux préservés sur disque) |
| Aucune suite de tests unitaires dans le dépôt | JUnit 5 (`5.10.2`) + `maven-surefire-plugin` (`3.5.4`) intégrés (13 tests unitaires verts) |
| Formule de médiane valide uniquement pour `n` pair ; absence d'écart-type | `BenchmarkStats` gère `n` pair/impair, `n=1`, `p95`, écart-type corrigé et `CV %` |
| Écriture des CSV uniquement en fin de campagne (perte totale si Ctrl+C ou erreur) | `CampaignWriter` écrit et `flush()` chaque série + crochet d'arrêt JVM (`INTERROMPUE`) |
| Métadonnées expérimentales absentes (impossible de distinguer deux campagnes) | Fichier `metadata-<id>.properties` complet + colonnes enrichies dans `summary-*.csv` |
| Mot de passe exigé en clair sur la ligne de commande | Saisie masquée par défaut + effacement mémoire `char[]` après `Login` |
| Désynchronisation de `BENCHMARK-README.md` (100 vs 3 000 appels d'échauffement) | Documentation synchronisée avec le code et le protocole expérimental |

---

## 4. Points restant à traiter dans les phases suivantes

- **Phase 2 (`benchmark-core`)** : extraire le moteur de benchmark hors de `bank-server` dans un module Maven dédié réutilisable et indépendant de JavaFX.
- **Phase 3 (`benchmark-ui`)** : créer l'application JavaFX indépendante **DAOBANK Benchmark Studio**.
- **Phase 4 (Notifications gRPC)** : ajouter un RPC d'abonnement serveur (*server streaming*) distinct de `GetHistory` pour actualiser automatiquement le compte destinataire après le `commit` SQL d'un virement.
- **Phase 5 (Reproductibilité Ubuntu / Windows)** : ajouter Maven Wrapper (`mvnw` / `mvnw.cmd`), scripts Bash/PowerShell et sécurisation du chemin de la base H2 quel que soit le dossier courant.
