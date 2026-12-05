# DAOBANK — Benchmark gRPC indépendant

## Ce que fait ce benchmark

- Mesure uniquement le RPC unary `GetBalance` sur le compte `ACC0001`.
- Ouvre le canal gRPC et s'authentifie **avant** le chronométrage.
- Effectue 100 appels d'échauffement avant chacune des 5 séries.
- Mesure 5 séries indépendantes de 1 000 appels séquentiels, soit 5 000 appels mesurés par configuration.
- Produit un CSV détaillé par appel et un CSV récapitulatif par série.
- Ne déclenche aucune opération qui modifie les soldes ou l'historique.

Le chronométrage par appel couvre le temps côté client entre l'émission de l'appel gRPC et la réception de sa réponse : transport gRPC, réseau éventuel, traitement serveur et accès à H2. Ce n'est **pas** une mesure pure du réseau.

## Fichiers concernés

- `bank-server/src/main/java/com/banque/benchmark/GrpcBenchmark.java` : nouveau programme indépendant.
- `bank-server/src/main/java/com/banque/BankClientTest.java` : suppression de l'ancien chronométrage intégré ; les tests fonctionnels restent présents.

Aucune modification du `.proto`, du serveur ou du client JavaFX n'est nécessaire.

## Préparation commune

1. Récupérer la même version du dépôt sur les deux machines.
2. Vérifier que le compte de test connecté possède bien le compte `ACC0001`.
3. Dans IntelliJ, ouvrir le projet Maven racine `banque-grpc`.
4. Compiler depuis la racine :

   ```bash
   mvn -pl bank-server -am -DskipTests package
   ```

5. Créer deux configurations d'exécution IntelliJ :
   - **BankServer** : classe `com.banque.BankServer`, module classpath `bank-server`.
   - **GrpcBenchmark** : classe `com.banque.benchmark.GrpcBenchmark`, module classpath `bank-server`.

   Pour les deux configurations, définir le répertoire de travail sur la racine du projet `banque-grpc`. C'est important : H2 utilise un chemin relatif `./data/daobank`.

## Protocole de mesure

Faire les tests dans cet ordre et noter les conditions de chaque essai.

### A — Local sur Ubuntu

1. Démarrer `BankServer` sur Ubuntu.
2. Démarrer `GrpcBenchmark` sur Ubuntu avec les arguments :

   ```text
   localhost identifiant mot_de_passe local-ubuntu
   ```

### B — Local sur Windows

1. Démarrer `BankServer` sur Windows.
2. Démarrer `GrpcBenchmark` sur ce même Windows avec :

   ```text
   localhost identifiant mot_de_passe local-windows
   ```

### C — Deux machines via le même Wi-Fi

1. Démarrer `BankServer` sur le PC Windows.
2. Relever son IPv4 Wi-Fi avec `ipconfig`.
3. Vérifier que le PC Ubuntu et le PC Windows sont connectés au même réseau Wi-Fi.
4. Autoriser le trafic entrant TCP sur le port 50051 dans le pare-feu Windows (profil privé uniquement).
5. Depuis Ubuntu, tester le port avant le benchmark :

   ```bash
   nc -vz ADRESSE_IPV4_WINDOWS 50051
   ```

6. Démarrer `GrpcBenchmark` sur Ubuntu avec :

   ```text
   ADRESSE_IPV4_WINDOWS identifiant mot_de_passe wifi-ubuntu-vers-windows
   ```

Exemple : si l'adresse du serveur Windows est `192.168.1.20`, remplacer `ADRESSE_IPV4_WINDOWS` par `192.168.1.20`.

Dans IntelliJ, ces éléments sont les arguments du programme, pas des options VM. Ne mets pas les chevrons `< >` dans les valeurs.

## Fichiers générés

Par défaut, les fichiers sont écrits dans `benchmark-results/` sous le répertoire de travail :

- `samples-<scenario>-<date>.csv` : une ligne par appel, avec sa latence en nanosecondes.
- `summary-<scenario>-<date>.csv` : une ligne par série avec total, moyenne, médiane, p95, minimum, maximum et appels/s.

On peut ouvrir les CSV avec LibreOffice Calc ou Excel. Conserver les fichiers bruts : ne recopier dans le rapport que les moyennes sans garder les échantillons serait une mauvaise pratique.

## Indicateurs

- **Moyenne** : somme des latences individuelles / 1 000.
- **Médiane** : valeur qui coupe les observations en deux.
- **p95** : 95 % des appels ont une latence inférieure ou égale à cette valeur.
- **Minimum / maximum** : extrêmes observés.
- **Appels/s** : 1 000 divisé par le temps total de la série. Ici, les appels sont séquentiels ; ce chiffre n'est pas un test de charge concurrente.

Pour le rapport, calculer la moyenne des 5 moyennes de série pour chaque configuration. Présenter aussi la dispersion (min/max ou écart-type) et le p95. Ne pas mélanger les cinq séries dans une moyenne sans conserver les résultats par série.

## Précautions pour une comparaison valable

- Garder le même compte, le même RPC, la même version du code, le même JDK autant que possible et une base de test comparable.
- Fermer les tâches lourdes, téléchargements et synchronisations pendant les essais.
- Ne pas déplacer les machines pendant les essais Wi-Fi ; noter la qualité du signal et la bande Wi-Fi si elle est connue.
- Ne pas exécuter plusieurs benchmarks en même temps.
- Faire les essais locaux et distants dans des conditions proches, idéalement plusieurs fois.
- Les résultats Ubuntu-local, Windows-local et Ubuntu-vers-Windows ne permettent pas d'attribuer toute différence au Wi-Fi : le système d'exploitation, le matériel et l'emplacement du serveur changent aussi. Le test distribué mesure l'expérience réelle client/serveur sur Wi-Fi, pas le coût isolé du réseau.
- Le protocole actuel utilise `usePlaintext()` et le mot de passe est transmis sans TLS. À réserver à un réseau Wi-Fi privé et maîtrisé, jamais à un réseau public ou partagé non fiable.

## Si la connexion distante échoue

- Vérifier que `BankServer` est démarré et affiche le port 50051.
- Vérifier l'adresse IPv4 Wi-Fi du serveur Windows (elle peut changer).
- Vérifier la règle du pare-feu Windows pour TCP 50051.
- Vérifier `nc -vz ... 50051` depuis Ubuntu.
- Vérifier les identifiants et l'accès au compte `ACC0001`.
