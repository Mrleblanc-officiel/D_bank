package com.banque.benchmark.core.config;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Configuration immuable d'une campagne de benchmark gRPC (utilisable aussi bien en CLI que depuis Benchmark Studio).
 *
 * <p>Nature scientifique de la mesure :
 * ce moteur réalise exclusivement une <b>mesure de latence séquentielle de bout en bout</b> (un seul appel en vol
 * à la fois sur un canal HTTP/2 préétabli). La cadence observée ({@code serial_calls_per_second}) est l'inverse du
 * temps moyen par série et <b>ne constitue ni un test de charge concurrente, ni une mesure de débit maximal saturé</b>
 * du serveur.
 *
 * <p>Sécurité des identifiants :
 * le mot de passe est stocké sous forme de {@code char[]} effaçable via {@link #clearPassword()}, n'apparaît jamais
 * dans {@link #toString()}, et n'est jamais écrit sur disque.
 */
public final class BenchmarkConfig {

    public static final int DEFAULT_PORT = 50051;
    public static final int DEFAULT_WARMUP_CALLS = 3_000;
    public static final int DEFAULT_CALLS_PER_RUN = 1_000;
    public static final int DEFAULT_RUNS = 5;
    public static final String DEFAULT_ACCOUNT_ID = "ACC0001";
    public static final int DEFAULT_DEADLINE_SECONDS = 5;
    public static final String DEFAULT_OUTPUT_DIR = "benchmark-results";
    public static final String DEFAULT_SERVER_STATE = "non-precise";
    public static final RpcOperation DEFAULT_OPERATION = RpcOperation.GET_BALANCE;
    public static final String ENV_PASSWORD = "DAOBANK_BENCH_PASSWORD";
    public static final String MEASUREMENT_MODE = "SEQUENTIAL_LATENCY_SINGLE_CLIENT";

    @FunctionalInterface
    public interface PasswordPrompt {
        char[] prompt(String username) throws IOException;
    }

    private final String host;
    private final int port;
    private final String username;
    private final char[] password;
    private final String scenario;
    private final RpcOperation operation;
    private final int warmupCalls;
    private final int callsPerRun;
    private final int runs;
    private final String accountId;
    private final int deadlineSeconds;
    private final Path outputDirectory;
    private final String serverState;
    private final boolean passwordPassedOnCli;

    public BenchmarkConfig(
            String host,
            int port,
            String username,
            char[] password,
            String scenario,
            RpcOperation operation,
            int warmupCalls,
            int callsPerRun,
            int runs,
            String accountId,
            int deadlineSeconds,
            Path outputDirectory,
            String serverState,
            boolean passwordPassedOnCli
    ) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("L'adresse hôte du serveur est obligatoire.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port TCP invalide : " + port + " (attendu : 1..65535).");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("L'identifiant utilisateur est obligatoire.");
        }
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Le mot de passe est obligatoire.");
        }
        if (scenario == null || scenario.isBlank()) {
            throw new IllegalArgumentException("Le nom du scénario expérimental est obligatoire.");
        }
        if (operation == null) {
            throw new IllegalArgumentException("L'opération RPC à mesurer est obligatoire.");
        }
        if (warmupCalls < 0) {
            throw new IllegalArgumentException("Le nombre d'appels d'échauffement doit être >= 0.");
        }
        if (callsPerRun < 1) {
            throw new IllegalArgumentException("Le nombre d'appels mesurés par série doit être >= 1.");
        }
        if (runs < 1) {
            throw new IllegalArgumentException("Le nombre de séries doit être >= 1.");
        }
        if (operation.requiresAccountId() && (accountId == null || accountId.isBlank())) {
            throw new IllegalArgumentException("L'identifiant du compte de test est obligatoire pour " + operation + ".");
        }
        if (deadlineSeconds < 1) {
            throw new IllegalArgumentException("Le délai maximal (deadline) par appel doit être >= 1 seconde.");
        }
        if (outputDirectory == null) {
            throw new IllegalArgumentException("Le répertoire de sortie est obligatoire.");
        }

        this.host = host.trim();
        this.port = port;
        this.username = username.trim();
        this.password = password.clone();
        this.scenario = sanitizeScenario(scenario);
        this.operation = operation;
        this.warmupCalls = warmupCalls;
        this.callsPerRun = callsPerRun;
        this.runs = runs;
        this.accountId = accountId == null ? "" : accountId.trim();
        this.deadlineSeconds = deadlineSeconds;
        this.outputDirectory = outputDirectory;
        this.serverState = (serverState == null || serverState.isBlank())
                ? DEFAULT_SERVER_STATE
                : serverState.trim();
        this.passwordPassedOnCli = passwordPassedOnCli;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String host = "localhost";
        private int port = DEFAULT_PORT;
        private String username;
        private char[] password;
        private String scenario;
        private RpcOperation operation = DEFAULT_OPERATION;
        private int warmupCalls = DEFAULT_WARMUP_CALLS;
        private int callsPerRun = DEFAULT_CALLS_PER_RUN;
        private int runs = DEFAULT_RUNS;
        private String accountId = DEFAULT_ACCOUNT_ID;
        private int deadlineSeconds = DEFAULT_DEADLINE_SECONDS;
        private Path outputDirectory = Path.of(DEFAULT_OUTPUT_DIR);
        private String serverState = DEFAULT_SERVER_STATE;
        private boolean passwordPassedOnCli = false;

        private Builder() {}

        public Builder host(String host) { this.host = host; return this; }
        public Builder port(int port) { this.port = port; return this; }
        public Builder username(String username) { this.username = username; return this; }
        public Builder password(char[] password) {
            this.password = password == null ? null : password.clone();
            return this;
        }
        public Builder scenario(String scenario) { this.scenario = scenario; return this; }
        public Builder operation(RpcOperation operation) { this.operation = operation; return this; }
        public Builder warmupCalls(int warmupCalls) { this.warmupCalls = warmupCalls; return this; }
        public Builder callsPerRun(int callsPerRun) { this.callsPerRun = callsPerRun; return this; }
        public Builder runs(int runs) { this.runs = runs; return this; }
        public Builder accountId(String accountId) { this.accountId = accountId; return this; }
        public Builder deadlineSeconds(int deadlineSeconds) { this.deadlineSeconds = deadlineSeconds; return this; }
        public Builder outputDirectory(Path outputDirectory) { this.outputDirectory = outputDirectory; return this; }
        public Builder serverState(String serverState) { this.serverState = serverState; return this; }
        public Builder passwordPassedOnCli(boolean flag) { this.passwordPassedOnCli = flag; return this; }

        public BenchmarkConfig build() {
            return new BenchmarkConfig(
                    host, port, username, password, scenario, operation,
                    warmupCalls, callsPerRun, runs, accountId,
                    deadlineSeconds, outputDirectory, serverState, passwordPassedOnCli
            );
        }
    }

    public static String sanitizeScenario(String raw) {
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("Le scénario ne contient aucun caractère valide.");
        }
        return cleaned;
    }

    public static boolean isHelpRequested(String[] args) {
        if (args == null) return false;
        for (String a : args) {
            if ("-h".equals(a) || "--help".equals(a)) {
                return true;
            }
        }
        return false;
    }

    public static String usageText() {
        return """
                Usage recommandé (saisie masquée du mot de passe) :
                  BenchmarkCli <hote_serveur> <identifiant> <scenario> [options]
                  BenchmarkCli --host <hote> --user <identifiant> --scenario <scenario> [options]

                Exemples :
                  BenchmarkCli localhost demo local-ubuntu-froid --server-state froid
                  BenchmarkCli 192.168.1.20 demo wifi-ubuntu-vers-windows --server-state chaud

                Options :
                  --host <hote>              Adresse IP ou nom d'hôte du serveur gRPC
                  --port <port>              Port TCP gRPC (défaut : 50051)
                  --user <identifiant>       Utilisateur de test (ex. demo)
                  --scenario <nom>           Étiquette du scénario expérimental (ex. local-ubuntu)
                  --rpc <operation>          RPC de lecture : GetBalance, ListAccounts, GetHistory (défaut : GetBalance)
                  --warmup <n>               Appels d'échauffement avant chaque série (défaut : 3000)
                  --calls <n>                Appels mesurés par série (défaut : 1000)
                  --runs <n>                 Nombre de séries mesurées (défaut : 5)
                  --account <id>             Compte interrogé (défaut : ACC0001)
                  --deadline-sec <s>         Délai maximal par appel gRPC en secondes (défaut : 5)
                  --out <dossier>            Dossier de sortie des fichiers CSV (défaut : benchmark-results)
                  --server-state <etat>      État connu du serveur : froid, chaud, non-precise (défaut : non-precise)
                  -h, --help                 Affiche cette aide

                Mot de passe :
                  1. Par défaut : demandé en saisie masquée sur le terminal (recommandé).
                  2. Sans terminal interactif (ex. IDE) : variable d'environnement DAOBANK_BENCH_PASSWORD,
                     ou saisie sur l'entrée standard.
                  3. Rétrocompatibilité : l'ancienne forme à 4 ou 5 arguments positionnels
                     (<hote> <identifiant> <mot_de_passe> <scenario> [dossier]) reste acceptée avec avertissement.
                """;
    }

    public static BenchmarkConfig parseCli(String[] args) throws IOException {
        return parseCli(args, System.getenv(ENV_PASSWORD), BenchmarkConfig::promptPasswordInteractive);
    }

    public static BenchmarkConfig parseCli(String[] args, String envPassword, PasswordPrompt passwordPrompt)
            throws IOException {
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("Arguments manquants.\n\n" + usageText());
        }

        Builder b = builder();
        b.host(null);
        Path explicitOut = null;

        List<String> positionals = new ArrayList<>();
        boolean hasNamedOptions = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--")) {
                hasNamedOptions = true;
                switch (arg) {
                    case "--host" -> b.host(requireOptionValue(args, ++i, "--host"));
                    case "--port" -> b.port(parseIntOption(requireOptionValue(args, ++i, "--port"), "--port"));
                    case "--user" -> b.username(requireOptionValue(args, ++i, "--user"));
                    case "--scenario" -> b.scenario(requireOptionValue(args, ++i, "--scenario"));
                    case "--rpc" -> b.operation(RpcOperation.fromCliValue(requireOptionValue(args, ++i, "--rpc")));
                    case "--warmup" -> b.warmupCalls(
                            parseIntOption(requireOptionValue(args, ++i, "--warmup"), "--warmup"));
                    case "--calls" -> b.callsPerRun(
                            parseIntOption(requireOptionValue(args, ++i, "--calls"), "--calls"));
                    case "--runs" -> b.runs(parseIntOption(requireOptionValue(args, ++i, "--runs"), "--runs"));
                    case "--account" -> b.accountId(requireOptionValue(args, ++i, "--account"));
                    case "--deadline-sec" -> b.deadlineSeconds(
                            parseIntOption(requireOptionValue(args, ++i, "--deadline-sec"), "--deadline-sec"));
                    case "--out" -> explicitOut = Path.of(requireOptionValue(args, ++i, "--out"));
                    case "--server-state" -> b.serverState(requireOptionValue(args, ++i, "--server-state"));
                    default -> throw new IllegalArgumentException("Option inconnue : " + arg + "\n\n" + usageText());
                }
            } else {
                positionals.add(arg);
            }
        }

        char[] password = null;
        if (!hasNamedOptions && (positionals.size() == 4 || positionals.size() == 5)) {
            b.host(positionals.get(0));
            b.username(positionals.get(1));
            password = positionals.get(2).toCharArray();
            b.scenario(positionals.get(3));
            if (positionals.size() == 5) {
                explicitOut = Path.of(positionals.get(4));
            }
            b.passwordPassedOnCli(true);
        } else if (positionals.size() == 3 || (positionals.size() == 4 && explicitOut == null && hasNamedOptions)) {
            if (b.host == null) b.host(positionals.get(0));
            if (b.username == null) b.username(positionals.get(1));
            if (b.scenario == null) b.scenario(positionals.get(2));
            if (positionals.size() == 4) {
                explicitOut = Path.of(positionals.get(3));
            }
        } else if (!positionals.isEmpty()) {
            throw new IllegalArgumentException(
                    "Nombre d'arguments positionnels invalide (" + positionals.size() + ").\n\n" + usageText());
        }

        if (b.host == null || b.username == null || b.scenario == null) {
            throw new IllegalArgumentException(
                    "Paramètres obligatoires manquants (hôte, identifiant et scénario requis).\n\n" + usageText());
        }

        if (explicitOut != null) {
            b.outputDirectory(explicitOut);
        }

        if (password == null) {
            if (envPassword != null && !envPassword.isEmpty()) {
                password = envPassword.toCharArray();
            } else {
                password = passwordPrompt.prompt(b.username);
            }
        }
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Aucun mot de passe saisi : lancement annulé.");
        }
        b.password(password);
        Arrays.fill(password, '\0');
        return b.build();
    }

    private static char[] promptPasswordInteractive(String username) throws IOException {
        Console console = System.console();
        if (console != null) {
            char[] entered = console.readPassword("Mot de passe pour '%s' (saisie masquée) : ", username);
            return entered == null ? new char[0] : entered;
        }
        System.out.print("Console non interactive détectée. Mot de passe pour '" + username + "' : ");
        System.out.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = reader.readLine();
        return line == null ? new char[0] : line.toCharArray();
    }

    private static String requireOptionValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Valeur manquante après l'option " + option);
        }
        return args[index];
    }

    private static int parseIntOption(String raw, String option) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Entier invalide pour " + option + " : " + raw);
        }
    }

    public String host() { return host; }
    public int port() { return port; }
    public String username() { return username; }
    /** Crée une chaîne temporaire uniquement pour construire la requête Protobuf Login. */
    public String passwordForLogin() { return new String(password); }
    public String scenario() { return scenario; }
    public RpcOperation operation() { return operation; }
    public int warmupCalls() { return warmupCalls; }
    public int callsPerRun() { return callsPerRun; }
    public int runs() { return runs; }
    public String accountId() { return accountId; }
    public int deadlineSeconds() { return deadlineSeconds; }
    public Path outputDirectory() { return outputDirectory; }
    public String serverState() { return serverState; }
    public boolean passwordPassedOnCli() { return passwordPassedOnCli; }
    public long totalPlannedMeasuredCalls() { return (long) runs * callsPerRun; }
    public long totalPlannedCallsIncludingWarmup() { return (long) runs * ((long) warmupCalls + callsPerRun); }

    /** Efface le mot de passe en mémoire dès que l'authentification initiale a abouti. */
    public void clearPassword() {
        Arrays.fill(password, '\0');
    }

    @Override
    public String toString() {
        return "BenchmarkConfig{host='" + host + "', port=" + port
                + ", username='" + username + "', scenario='" + scenario
                + "', operation=" + operation
                + ", warmupCalls=" + warmupCalls + ", callsPerRun=" + callsPerRun
                + ", runs=" + runs + ", accountId='" + accountId
                + "', deadlineSeconds=" + deadlineSeconds
                + ", outputDirectory='" + outputDirectory
                + "', serverState='" + serverState + "'}";
    }
}
