# DAOBANK — Benchmark gRPC indépendant (Phase 1 fiabilisée)

## 1. Ce que mesure ce benchmark

- Mesure le RPC *unary* (requête-réponse simple) `GetBalance` sur un compte de test (par défaut `ACC0001`).
- Ouvre le canal HTTP/2 gRPC, exécute `Login` et vérifie l'accès au compte **avant** le début du chronométrage.
- Demande le mot de passe en **saisie masquée** dans le terminal (et efface immédiatement le tampon mémoire `char[]` après `Login`).
- Effectue par défaut **3 000 appels d'échauffement** (*warmup*) avant chacune des **5 séries** (*runs*).
- Mesure par défaut **5 séries indépendantes de 1 000 appels séquentiels**, soit **5 000 appels mesurés** par campagne.
- Applique un délai maximal (*deadline*, 5 s par défaut) à chaque appel gRPC afin d'éviter tout blocage infini.
- Enregistre **progressivement** à la fin de chaque série :
  1. `samples-<id>.csv` : latence individuelle de chaque appel en nanosecondes (`System.nanoTime()`) ;
  2. `summary-<id>.csv` : statistiques descriptives par série + deltas de compilation JIT et de ramasse-miettes (*GC*) côté client ;
  3. `metadata-<id>.properties` : métadonnées complètes d'environnement, paramètres expérimentaux, synthèse inter-séries et statut (`EN_COURS`, `TERMINEE`, `INTERROMPUE`, `ERREUR`).
- Ne déclenche aucune opération qui modifie les soldes ou l'historique bancaire.

> **Important :** le chronométrage couvre le temps complet côté client entre l'envoi de la requête gRPC et la réception de sa réponse (sérialisation Protobuf, pile réseau HTTP/2 Netty, réseau local ou Wi-Fi, intercepteur d'authentification serveur, requête SQL H2). Il s'agit d'une **latence séquentielle de bout en bout**, et non d'un test de charge concurrente ni d'une mesure isolée du réseau pur.

---

## 2. Architecture du module `benchmark-core` (Phase 2)

Depuis la Phase 2, tout le moteur réside dans le module Maven indépendant **`benchmark-core`** (sans aucune dépendance à JavaFX, `bank-client` ni H2), organisé par responsabilités :

- `com.banque.benchmark.core.config` (`BenchmarkConfig`, `RpcOperation`) : validation des paramètres, opérations RPC de lecture idempotentes (`GetBalance`, `ListAccounts`, `GetHistory`) et saisie masquée du mot de passe.
- `com.banque.benchmark.core.client` (`BenchmarkConnection`) : canal HTTP/2 gRPC, authentification par jeton et sonde de pré-vérification `probe(...)`.
- `com.banque.benchmark.core.runner` (`BenchmarkRunner`, `BenchmarkProgressListener`, `CancellationToken`) : exécution séquentielle chronométrée, écouteurs d'avancement sans couplage UI et annulation coopérative.
- `com.banque.benchmark.core.stats` (`LatencyStats`) : moyenne, médiane paire/impaire, `p95`, `p99`, écart-type corrigé de Bessel, `CV %`, histogramme de distribution et dérive inter-séries.
- `com.banque.benchmark.core.io` (`CampaignCsvWriter`, `CampaignCsvReader`) : écriture progressive série par série et relecture compatible avec les archives CSV antérieures.
- `com.banque.benchmark.core.analysis` (`CampaignAnalyzer`) : comparaison scientifique entre campagnes avec détection automatique des écarts de conditions expérimentales.
- `com.banque.benchmark.core.cli` (`BenchmarkCli`) : interface en ligne de commande officielle (la classe `com.banque.benchmark.GrpcBenchmark` dans `bank-server` est conservée comme façade de rétrocompatibilité).

---

## 3. Préparation commune

1. Vérifier que les deux machines utilisent JDK 21 et la même révision du dépôt.
2. Vérifier que la base H2 a été initialisée avec `SeedDemoData` (l'utilisateur `demo` possède `ACC0001` et `ACC0003` ; `demo2` possède `ACC0002`).
3. Compiler et exécuter les tests unitaires depuis la racine `banque-grpc/` :

   ```bash
   mvn test package
   ```

4. Démarrer `com.banque.BankServer` depuis la racine `banque-grpc/` (important : H2 utilise le chemin relatif `./data/daobank` avec `DB_CLOSE_DELAY=-1`).

---

## 4. Lancement et options CLI

### Syntaxe recommandée (saisie masquée du mot de passe)

```bash
GrpcBenchmark <hote_serveur> <identifiant> <scenario> [options]
```

Le programme invite alors l'opérateur à saisir le mot de passe sans l'afficher à l'écran (ni le laisser dans l'historique du shell ou dans `ps`).

### Options disponibles

| Option | Défaut | Description |
|---|---|---|
| `--host <hote>` | — | Adresse IP ou nom d'hôte du serveur gRPC |
| `--port <port>` | `50051` | Port TCP du serveur gRPC |
| `--user <id>` | — | Identifiant de connexion (ex. `demo`) |
| `--scenario <nom>` | — | Étiquette identifiant la configuration testée |
| `--warmup <n>` | `3000` | Appels d'échauffement avant chaque série |
| `--calls <n>` | `1000` | Appels mesurés par série |
| `--runs <n>` | `5` | Nombre de séries |
| `--account <id>` | `ACC0001` | Compte cible de `GetBalance` |
| `--deadline-sec <s>` | `5` | Délai maximal (*deadline*) par appel gRPC |
| `--out <dossier>` | `benchmark-results` | Dossier de sortie des fichiers |
| `--server-state <etat>` | `non-precise` | État connu du serveur (`froid`, `chaud`, `non-precise`) |
| `-h`, `--help` | — | Affiche l'aide complète |

> **Exécution depuis un IDE sans console interactive (ex. IntelliJ Run) :** définir la variable d'environnement `DAOBANK_BENCH_PASSWORD` dans la configuration d'exécution (ne jamais committer cette valeur), ou saisir le mot de passe dans la console standard lorsqu'il est demandé. L'ancienne syntaxe à 4 ou 5 arguments positionnels reste tolérée par rétrocompatibilité mais affiche un avertissement de sécurité.

---

## 5. Protocole expérimental de mesure (sujet du TP : 1 000 appels sur 1 machine puis 2 machines)

### Scénario A — Même machine sous Ubuntu

1. Démarrer fraîchement `BankServer` sur Ubuntu.
2. Lancer une première campagne en déclarant le serveur `froid` :
   ```text
   localhost demo local-ubuntu-froid --server-state froid
   ```
3. Lancer une seconde campagne sans redémarrer le serveur en le déclarant `chaud` :
   ```text
   localhost demo local-ubuntu-chaud --server-state chaud
   ```

### Scénario B — Même machine sous Windows

Même procédure sur Windows avec les scénarios `local-windows-froid` et `local-windows-chaud`.

### Scénario C — Deux machines via Wi-Fi (client Ubuntu → serveur Windows)

1. Démarrer `BankServer` sur le PC Windows et relever son adresse IPv4 Wi-Fi (`ipconfig`).
2. Autoriser le port entrant TCP `50051` dans le pare-feu Windows (profil réseau privé uniquement).
3. Vérifier la connectivité depuis Ubuntu :
   ```bash
   nc -vz ADRESSE_IPV4_WINDOWS 50051
   ```
4. Lancer le benchmark depuis Ubuntu :
   ```text
   ADRESSE_IPV4_WINDOWS demo wifi-ubuntu-vers-windows --server-state chaud
   ```

---

## 6. Fichiers produits et interprétation des indicateurs

Pour chaque campagne `<id> = <scenario>-<yyyyMMdd-HHmmss>` dans `benchmark-results/` :

- **`samples-<id>.csv`** : colonnes `campaign_id, scenario, server_host, server_port, account_id, warmup_calls, client_os, java_version, run, request_index, latency_ns`.
- **`summary-<id>.csv`** : une ligne par série achevée avec `total_ms`, `mean_ms`, `median_ms`, `p95_ms`, `min_ms`, `max_ms`, `stddev_ms`, `cv_percent`, `serial_calls_per_second`, `client_gc_count_delta`, `client_gc_time_ms_delta`, `client_jit_time_ms_delta`.
- **`metadata-<id>.properties`** : date/heure ISO-8601 avec fuseau, OS/architecture/cœurs CPU, version et JVM Java client, révision Git (`git rev-parse --short HEAD`), paramètres exacts, nombre de séries complétées, synthèse inter-séries et statut final.

### Formules statistiques (`BenchmarkStats`)

- **Moyenne** : somme des latences / `n`.
- **Médiane** : valeur centrale si `n` est impair ; moyenne des deux valeurs centrales si `n` est pair.
- **p95** : méthode du rang le plus proche (*nearest-rank*), indice `ceil(0,95 × n) - 1` (soit la 950e valeur triée sur 1 000).
- **Écart-type (`stddev_ms`)** : écart-type d'échantillon corrigé (`n - 1`, Bessel) et **coefficient de variation (`cv_percent`)** = `(écart-type / moyenne) × 100`.
- **Appels/s séquentiels** : `n / durée_totale_en_secondes`.

---

## 7. Analyse honnête de la dérive entre séries

Les mesures montrent régulièrement une baisse de latence entre la série 1 et la série 5 (par exemple de ~1,78 ms à ~0,62 ms sur serveur froid, puis de ~1,22 ms à ~0,42 ms lors d'une seconde campagne sur ce même serveur désormais chaud), alors que la médiane **à l'intérieur d'une série** reste stable.

Causes techniques observées :
1. **Compilation JIT progressive (client et serveur)** : le compteur `client_jit_time_ms_delta` montre plusieurs centaines de millisecondes de compilation C1/C2 côté client lors des premières séries (ex. +564 ms à +1 071 ms). Le serveur subit le même phénomène lors de sa première campagne, puis conserve son code natif compilé pour les campagnes suivantes.
2. **Partage des ressources matérielles en local** : lorsque client et serveur tournent sur la même machine, les threads de compilation JIT des deux JVM se disputent les mêmes cœurs CPU que les appels mesurés, puis cette contention disparaît une fois le code stabilisé.
3. **Gestion énergétique du processeur et caches** : montée en fréquence CPU (*turbo / governor*) et mise en cache des pages H2 (`DB_CLOSE_DELAY=-1` maintient déjà la base ouverte en mémoire entre deux connexions JDBC).

**Règle méthodologique :** il ne faut pas gonfler artificiellement l'échauffement pour masquer ce comportement réel d'une JVM HotSpot. Il faut au contraire documenter `--server-state` (`froid` vs `chaud`), conserver les 5 séries distinctes et présenter à la fois la moyenne inter-séries et l'écart entre la série 1 et la série 5.
