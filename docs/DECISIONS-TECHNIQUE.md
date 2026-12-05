# DAOBANK — Journal des décisions techniques (`DECISIONS-TECHNIQUE.md`)

Ce document recense et justifie les décisions d'architecture et d'implémentation prises sur le dépôt DAOBANK.

---

## DT-01 — Maintien de `DB_CLOSE_DELAY=-1` sur la base H2 fichier embarquée
- **Contexte :** `BankService` ouvre et referme une connexion JDBC via `DriverManager.getConnection(...)` à chaque opération, sans pool de connexions.
- **Problème observé :** par défaut en mode embarqué (`jdbc:h2:file:./data/daobank`), H2 ferme complètement la base dès que la dernière connexion active se ferme. Chaque appel `GetBalance` rouvrait donc le fichier `.mv.db`, portant la latence moyenne à ~227 ms (soit ~4,4 appels/s).
- **Décision :** conserver `jdbc:h2:file:./data/daobank;DB_CLOSE_DELAY=-1` dans `Database.java`.
- **Conséquence :** la base reste ouverte en mémoire tant que le processus `BankServer` tourne (latence ramenée entre ~0,4 ms et ~1,8 ms en local) et H2 la ferme proprement à l'extinction de la JVM.

## DT-02 — Non-versionnement des résultats bruts CSV et conservation de l'historique Git existant
- **Décision :** ignorer `benchmark-results/`, `benchmark-results-archives-avant-correction/` et les fichiers de verrouillage `.~lock.*#` dans `.gitignore`, tout en conservant tous les fichiers existants sur le disque local. Ne pas réécrire l'historique Git pour purger l'ancien fichier `data/daobank.mv.db` des premiers commits.
- **Justification :**
  1. Les campagnes locales génèrent des milliers de lignes dépendantes de la machine ; seuls les tableaux synthétiques retenus pour le rapport final ont vocation à être documentés (Phase 7).
  2. La base historique ne contenait que des comptes fictifs (`demo` / `demo2`) avec empreintes PBKDF2-SHA256 (600 000 itérations). Une réécriture d'historique (`git filter-repo` / `push --force`) serait destructive et casserait les clones des autres membres du groupe sans gain de sécurité réel.

## DT-03 — Saisie masquée du mot de passe pour le benchmark
- **Contexte :** passer le mot de passe en argument positionnel l'exposait dans l'historique du shell, dans la liste des processus (`ps aux`) et dans les captures d'écran de terminal.
- **Décision :** la syntaxe principale `GrpcBenchmark <hote> <identifiant> <scenario> [options]` demande désormais le mot de passe en saisie masquée (`Console.readPassword`). Pour les exécutions sans terminal interactif (ex. lancement depuis un IDE), la variable d'environnement `DAOBANK_BENCH_PASSWORD` ou la lecture sur l'entrée standard sert de repli. Le mot de passe est stocké dans un `char[]` immédiatement effacé (`Arrays.fill(..., '\0')`) après l'appel `Login`, et n'est jamais écrit dans les CSV ni dans les métadonnées. L'ancienne syntaxe à 4/5 arguments reste acceptée par rétrocompatibilité avec un avertissement explicite.

## DT-04 — Conventions statistiques (`BenchmarkStats`) et tests unitaires JUnit 5 dès la Phase 1
- **Décision :** introduire JUnit 5 (`5.10.2`) et `maven-surefire-plugin` (`3.5.4`) dès la Phase 1 et isoler les formules dans `BenchmarkStats` :
  - Médiane exacte pour tout effectif `n >= 1` (pair comme impair).
  - Percentile 95 (`p95`) par la méthode du rang le plus proche (*nearest-rank*) : `ceil(0,95 * n) - 1`, sans interpolation artificielle entre deux appels réseau distincts.
  - Écart-type d'échantillon corrigé de Bessel (`n - 1`) et coefficient de variation (`CV %`), appliqués à la fois aux appels d'une série et aux moyennes des séries entre elles.
- **Justification :** garantit l'exactitude mathématique avant la migration de ces classes vers `benchmark-core` en Phase 2.

## DT-05 — Écriture progressive et suivi de l'état de campagne (`CampaignWriter`)
- **Décision :** créer `samples-<id>.csv`, `summary-<id>.csv` et `metadata-<id>.properties` dès le début de la campagne (`status=EN_COURS`), effectuer un `flush()` après chaque série terminée, et enregistrer un crochet d'arrêt JVM (*shutdown hook*) passant automatiquement le statut à `INTERROMPUE` si le processus reçoit `SIGINT` (Ctrl+C) ou `SIGTERM`. En cas d'exception réseau gRPC, le statut passe à `ERREUR` avec le code gRPC exact et le nombre de séries validées.
- **Justification :** aucune série achevée n'est perdue lors d'un incident réseau Wi-Fi ou d'un arrêt manuel, et un fichier incomplet ne peut plus être confondu avec une campagne complète.

## DT-06 — Instrumentation JIT/GC et interprétation honnête de la dérive inter-séries
- **Décision :** ne pas augmenter arbitrairement l'échauffement au-delà de 3 000 appels par série ; enregistrer plutôt dans chaque série les deltas `CompilationMXBean` (temps de compilation JIT client) et `GarbageCollectorMXBean` (nombre et durée des GC), ainsi que l'attribut déclaratif `--server-state` (`froid` / `chaud`), sans modifier `bank.proto` en Phase 1.
- **Justification :** les mesures démontrent que la baisse de latence entre la série 1 et la série 5 provient principalement de la compilation JIT progressive (côté client et côté serveur). Documenter et mesurer ce phénomène est scientifiquement plus rigoureux pour le rapport de TP que de chercher à le dissimuler.

---

## DT-07 — Extraction du module indépendant `benchmark-core` (Phase 2) sans JavaFX ni H2
- **Contexte :** en Phase 1, les classes du benchmark résidaient encore dans `bank-server`. Pour construire **DAOBANK Benchmark Studio** (`benchmark-ui`) sans coupler l'interface de benchmark à `bank-client` ni embarquer le serveur H2, le moteur devait devenir un module autonome.
- **Décision :** créer le module Maven `benchmark-core` dépendant exclusivement de `bank-proto` et `grpc-netty-shaded` (et `junit-jupiter` en portée `test`), structuré en 7 packages à responsabilité unique :
  - `com.banque.benchmark.core.config` (`BenchmarkConfig`, `RpcOperation`) ;
  - `com.banque.benchmark.core.client` (`BenchmarkConnection` + test préalable `probe(...)`) ;
  - `com.banque.benchmark.core.runner` (`BenchmarkRunner`, `BenchmarkProgressListener`, `CancellationToken`) ;
  - `com.banque.benchmark.core.stats` (`LatencyStats`, histogrammes, synthèse inter-séries `InterRunSummary`) ;
  - `com.banque.benchmark.core.model` (`CampaignMetadata`, `SeriesResult`, `CampaignReport`, `CampaignStatus`, `JvmObservation`) ;
  - `com.banque.benchmark.core.io` (`CampaignCsvWriter`, `CampaignCsvReader` compatible avec les CSV archivés d'avant Phase 1) ;
  - `com.banque.benchmark.core.analysis` (`CampaignAnalyzer` avec garde-fous méthodologiques automatiques) ;
  - `com.banque.benchmark.core.cli` (`BenchmarkCli`).
- **Rétrocompatibilité :** `com.banque.benchmark.GrpcBenchmark` dans `bank-server` est conservé comme façade d'une ligne déléguant vers `BenchmarkCli.main(args)` afin de ne casser aucune commande ou configuration IntelliJ existante.

## DT-08 — Qualification scientifique stricte : latence séquentielle vs charge concurrente et débit
- **Décision :** inscrire explicitement `measurement_mode = SEQUENTIAL_LATENCY_SINGLE_CLIENT` dans chaque fichier CSV et métadonnées, restreindre les opérations répétées aux RPC de lecture idempotents (`GetBalance`, `ListAccounts`, `GetHistory`) pour ne pas polluer les soldes ni faire grossir artificiellement la table `transactions` en cours de mesure, et faire vérifier par `CampaignAnalyzer.compare(...)` l'homogénéité expérimentale (RPC, échauffement, volume, état serveur, OS/JDK) avant toute conclusion comparative.
- **Justification :** évite de confondre la cadence séquentielle d'un client unique (`1000 / durée_série`) avec le débit maximal concurrent du serveur, ou d'attribuer au Wi-Fi un écart causé par un changement d'échauffement ou d'état JIT.

---

## DT-09 — Architecture de l'application indépendante `benchmark-ui` (« DAOBANK Benchmark Studio », Phase 3)
- **Décision :** créer un cinquième module Maven `benchmark-ui` dépendant uniquement de `benchmark-core` et d'OpenJFX `21.0.5`, lançable seul via `mvn -pl benchmark-ui javafx:run` sans démarrer `bank-client`.
- **Séparation stricte des responsabilités :**
  - `state` (`StudioState`) : état observable partagé (propriétés JavaFX modifiées exclusivement sur le JavaFX Application Thread).
  - `service` (`StudioBenchmarkService`, `ReportExporter`) : exécution en arrière-plan via `javafx.concurrent.Task` sur threads démons (`probe` de connexion, exécution de campagne `BenchmarkRunner`, scan de répertoires, chargement d'échantillons d'histogramme, export de rapports Markdown).
  - `view` (`StudioMainShell`, `StudioDashboardView`, `ConfigurationView`, `ExecutionView`, `AnalysisView`, `HistoryView`) + `studio.css` : vues purement déclaratives en JavaFX/CSS, 100 % en français, sans aucun appel gRPC ni calcul statistique embarqué.
- **Sécurité des secrets côté UI :** saisie du mot de passe via `PasswordField`, nettoyage immédiat du champ au lancement de la campagne, et tampon `char[]` effacé après le test de connexion ou le `Login`.

---

## DT-10 — Notifications gRPC d'actualisation automatique après commit (`SubscribeAccountEvents`, Phase 4)
- **Contexte :** lors d'un virement d'un utilisateur A vers un compte appartenant à B, B ne voyait pas son solde ni son historique évoluer sans cliquer manuellement sur « Actualiser ». `GetHistory` étant un flux fini qui se ferme dès l'historique existant envoyé, il ne devait pas être détourné.
- **Décisions d'architecture et de sécurité :**
  1. **Nouveau RPC dédié et additif** dans `bank.proto` : `rpc SubscribeAccountEvents (SubscribeAccountEventsRequest) returns (stream AccountEvent)`.
  2. **Signal léger sans donnée financière sensible** (règle n° 11) : `AccountEvent` contient uniquement `event_type`, `account_id` et `timestamp` (jamais de solde ni de montant). À la réception, `DashboardController` relit systématiquement `ListAccounts` et `GetHistory` auprès du serveur.
  3. **Publication strictement post-commit** (règle n° 10) : `BankService.transfer` retourne `TransferOutcome(recipientUserId, fromId, toId)` une fois sorti de `inTransaction(...)`, c'est-à-dire **après** l'exécution réussie de `c.commit()`. En cas de `rollback` (solde insuffisant, compte inexistant), aucune ligne de publication n'est atteinte.
  4. **Isolation stricte par utilisateur et thread-safety gRPC (`AccountEventHub`)** : les abonnés sont indexés par le `userId` authentifié issu de `AuthInterceptor.CURRENT_USER` ; si un `account_id` spécifique est demandé, la propriété est vérifiée en base (sinon `NOT_FOUND`). Chaque `StreamObserver` dispose de son propre verrou d'émission (`sendLock`) et d'un nettoyage automatique sur annulation (`setOnCancelHandler` + `Context.CancellationListener`).
  5. **Résilience client et absence de doublons JavaFX** : `BankGrpcClient` maintient le flux via un `Context.CancellableContext` dédié avec reconnexion exponentielle automatique (`1 s -> 15 s`) et resynchronisation complète au retour réseau (`reconnectedAfterOutage = true`). `DashboardController` utilise un compteur de génération monotone (`historyGeneration`) qui élimine tout risque de doublon lors d'actualisations rapprochées.

---

## DT-11 — Reproductibilité Windows/Linux, Maven Wrapper et résolution H2 (Phase 5)
- **Contexte :** un étudiant clonant le dépôt sur Windows 11 ou Ubuntu sans configuration IntelliJ manuelle pouvait rencontrer trois obstacles : Maven absent du système, fins de ligne LF/CRLF altérant les scripts shell après `git clone`, et base H2 créée au mauvais endroit selon le répertoire courant (`./data/daobank`).
- **Décisions :**
  1. **Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`)** : fixe Maven `3.9.9` en mode *only-script* (aucun binaire `.jar` lourd à versionner).
  2. **Règles `.gitattributes`** : force `LF` sur `mvnw`, `*.sh`, `*.proto` et `CRLF` sur `mvnw.cmd`, `*.ps1`.
  3. **Résolution robuste du chemin H2 dans `Database.java`** : priorité `-Ddaobank.jdbc.url` → variable `DAOBANK_DB_PATH` → remontée automatique jusqu'à la racine du dépôt (`pom.xml` + `bank-server/`) pour pointer toujours vers `<racine>/data/daobank`.
  4. **Saisie masquée du mot de passe dans `SeedDemoData`** : `SeedDemoData` accepte désormais une exécution sans argument (avec confirmation masquée via `Console.readPassword`), évitant de laisser des mots de passe dans l'historique du terminal.
  5. **Scripts symétriques `scripts/*.sh` (Bash) et `scripts/*.ps1` (PowerShell)** : vérifient JDK ≥ 21, génèrent le classpath d'exécution via `./mvnw` et lancent serveur, seed, client bancaire, Benchmark Studio ou benchmark CLI sans aucune configuration manuelle.
