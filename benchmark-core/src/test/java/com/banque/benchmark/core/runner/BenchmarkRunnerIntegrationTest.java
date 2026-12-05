package com.banque.benchmark.core.runner;

import com.banque.benchmark.core.client.BenchmarkConnection;
import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.config.RpcOperation;
import com.banque.benchmark.core.io.CampaignCsvReader;
import com.banque.benchmark.core.model.CampaignReport;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.grpc.AccountInfo;
import com.banque.grpc.AccountRequest;
import com.banque.grpc.BalanceReply;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.ListAccountsReply;
import com.banque.grpc.ListAccountsRequest;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import com.banque.grpc.Transaction;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test d'intégration gRPC réel sur port TCP éphémère : valide BenchmarkConnection.probe(),
 * BenchmarkRunner sur les 3 RPC de lecture, les callbacks de progression, l'annulation coopérative
 * et la gestion des erreurs d'authentification / compte non autorisé.
 */
class BenchmarkRunnerIntegrationTest {

    private static final String VALID_TOKEN = "tok-integration-123";
    private static final Metadata.Key<String> AUTH_HEADER =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private static Server server;
    private static int port;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void startEphemeralGrpcServer() throws IOException {
        BankServiceGrpc.BankServiceImplBase fakeBankService = new BankServiceGrpc.BankServiceImplBase() {
            @Override
            public void login(LoginRequest request, StreamObserver<LoginReply> observer) {
                if ("demo".equals(request.getUsername()) && "bon-mdp".equals(request.getPassword())) {
                    observer.onNext(LoginReply.newBuilder()
                            .setToken(VALID_TOKEN)
                            .setUsername("demo")
                            .setFullName("Utilisateur Démo")
                            .setExpiresInSeconds(1800)
                            .build());
                    observer.onCompleted();
                } else {
                    observer.onError(Status.UNAUTHENTICATED
                            .withDescription("Identifiant ou mot de passe incorrect")
                            .asRuntimeException());
                }
            }

            @Override
            public void listAccounts(ListAccountsRequest request, StreamObserver<ListAccountsReply> observer) {
                observer.onNext(ListAccountsReply.newBuilder()
                        .addAccounts(AccountInfo.newBuilder().setAccountId("ACC0001").setBalance(10_000_000L))
                        .addAccounts(AccountInfo.newBuilder().setAccountId("ACC0003").setBalance(2_500_000L))
                        .build());
                observer.onCompleted();
            }

            @Override
            public void getBalance(AccountRequest request, StreamObserver<BalanceReply> observer) {
                if ("ACC0001".equals(request.getAccountId()) || "ACC0003".equals(request.getAccountId())) {
                    observer.onNext(BalanceReply.newBuilder()
                            .setAccountId(request.getAccountId())
                            .setBalance(10_000_000L)
                            .build());
                    observer.onCompleted();
                } else {
                    observer.onError(Status.NOT_FOUND
                            .withDescription("Compte introuvable : " + request.getAccountId())
                            .asRuntimeException());
                }
            }

            @Override
            public void getHistory(AccountRequest request, StreamObserver<Transaction> observer) {
                if (!"ACC0001".equals(request.getAccountId())) {
                    observer.onError(Status.NOT_FOUND.asRuntimeException());
                    return;
                }
                for (int i = 0; i < 3; i++) {
                    observer.onNext(Transaction.newBuilder()
                            .setType("DEPOT")
                            .setAmount(100_000L)
                            .setDate("2026-12-05T01:00:0" + i)
                            .setBalanceAfter((i + 1) * 100_000L)
                            .build());
                }
                observer.onCompleted();
            }
        };

        ServerInterceptor authCheck = new ServerInterceptor() {
            @Override
            public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
                    ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
                if (call.getMethodDescriptor().getFullMethodName()
                        .equals(BankServiceGrpc.getLoginMethod().getFullMethodName())) {
                    return next.startCall(call, headers);
                }
                String h = headers.get(AUTH_HEADER);
                if (!("Bearer " + VALID_TOKEN).equals(h)) {
                    call.close(Status.UNAUTHENTICATED.withDescription("Jeton invalide"), new Metadata());
                    return new ServerCall.Listener<>() {};
                }
                return next.startCall(call, headers);
            }
        };

        server = ServerBuilder.forPort(0)
                .addService(ServerInterceptors.intercept(fakeBankService, authCheck))
                .build()
                .start();
        port = server.getPort();
    }

    @AfterAll
    static void stopServer() throws InterruptedException {
        if (server != null) {
            server.shutdown();
            server.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void probeVerifieAuthentificationEtAccessibiliteDuCompte() {
        BenchmarkConnection.ProbeResult ok = BenchmarkConnection.probe(
                "localhost", port, "demo", "bon-mdp".toCharArray(), "ACC0001", 5);
        assertTrue(ok.reachable());
        assertEquals("demo", ok.authenticatedUsername());
        assertEquals(List.of("ACC0001", "ACC0003"), ok.ownedAccountIds());
        assertTrue(ok.targetAccountAccessible());

        BenchmarkConnection.ProbeResult forbiddenAccount = BenchmarkConnection.probe(
                "localhost", port, "demo", "bon-mdp".toCharArray(), "ACC0002", 5);
        assertFalse(forbiddenAccount.targetAccountAccessible());
    }

    @Test
    void executeCampagneCompleteGetBalanceEtGetHistoryEtRelitLesFichiers() throws IOException {
        BenchmarkRunner runner = new BenchmarkRunner();
        List<BenchmarkProgressListener.Phase> phasesSeen = new ArrayList<>();
        AtomicInteger seriesCallbacks = new AtomicInteger(0);

        BenchmarkConfig cfg = BenchmarkConfig.builder()
                .host("localhost")
                .port(port)
                .username("demo")
                .password("bon-mdp".toCharArray())
                .scenario("integration-getbalance")
                .operation(RpcOperation.GET_BALANCE)
                .warmupCalls(50)
                .callsPerRun(40)
                .runs(3)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .serverState("chaud")
                .build();

        CampaignReport report = runner.execute(cfg, new BenchmarkProgressListener() {
            @Override
            public void onProgress(ProgressSnapshot progress) {
                phasesSeen.add(progress.phase());
            }

            @Override
            public void onSeriesCompleted(com.banque.benchmark.core.model.SeriesResult seriesResult) {
                seriesCallbacks.incrementAndGet();
            }
        }, new CancellationToken());

        assertEquals(CampaignStatus.TERMINEE, report.metadata().status());
        assertEquals(3, report.series().size());
        assertEquals(3, seriesCallbacks.get());
        assertEquals(120L, report.metadata().totalMeasuredCalls());
        assertTrue(phasesSeen.contains(BenchmarkProgressListener.Phase.CONNEXION));
        assertTrue(phasesSeen.contains(BenchmarkProgressListener.Phase.ECHAUFFEMENT));
        assertTrue(phasesSeen.contains(BenchmarkProgressListener.Phase.MESURE));
        assertTrue(phasesSeen.contains(BenchmarkProgressListener.Phase.TERMINEE));

        CampaignReport reloaded = CampaignCsvReader.loadFromSummaryFile(report.summaryFile());
        assertEquals(CampaignStatus.TERMINEE, reloaded.metadata().status());
        assertEquals(120, CampaignCsvReader.loadSampleLatenciesNs(report.samplesFile(), 0).length);

        // Vérifie également le streaming GetHistory
        BenchmarkConfig histCfg = BenchmarkConfig.builder()
                .host("localhost")
                .port(port)
                .username("demo")
                .password("bon-mdp".toCharArray())
                .scenario("integration-history")
                .operation(RpcOperation.GET_HISTORY)
                .warmupCalls(10)
                .callsPerRun(15)
                .runs(2)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .build();

        CampaignReport histReport = runner.execute(histCfg);
        assertEquals(CampaignStatus.TERMINEE, histReport.metadata().status());
        assertEquals(30L, histReport.metadata().totalMeasuredCalls());
    }

    @Test
    void annulationCooperativeConserveLaPremiereSerieSurDisque() throws IOException {
        BenchmarkRunner runner = new BenchmarkRunner();
        CancellationToken cancelToken = new CancellationToken();

        BenchmarkConfig cfg = BenchmarkConfig.builder()
                .host("localhost")
                .port(port)
                .username("demo")
                .password("bon-mdp".toCharArray())
                .scenario("integration-annulation")
                .warmupCalls(10)
                .callsPerRun(20)
                .runs(5)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .build();

        CampaignReport partial = runner.execute(cfg, new BenchmarkProgressListener() {
            @Override
            public void onSeriesCompleted(com.banque.benchmark.core.model.SeriesResult seriesResult) {
                if (seriesResult.runIndex() == 2) {
                    cancelToken.cancel(); // annule juste après la série 2 sur 5
                }
            }
        }, cancelToken);

        assertEquals(CampaignStatus.ANNULEE, partial.metadata().status());
        assertEquals(2, partial.series().size());
        assertEquals(40L, partial.metadata().totalMeasuredCalls());

        CampaignReport reloaded = CampaignCsvReader.loadFromSummaryFile(partial.summaryFile());
        assertEquals(CampaignStatus.ANNULEE, reloaded.metadata().status());
        assertEquals(2, reloaded.series().size());
    }

    @Test
    void enregistreStatutErreurSiMotDePasseIncorrect() {
        BenchmarkRunner runner = new BenchmarkRunner();
        BenchmarkConfig badCfg = BenchmarkConfig.builder()
                .host("localhost")
                .port(port)
                .username("demo")
                .password("mauvais-mdp".toCharArray())
                .scenario("integration-echec-auth")
                .warmupCalls(5)
                .callsPerRun(5)
                .runs(1)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .build();

        assertThrows(StatusRuntimeException.class, () -> runner.execute(badCfg));

        List<CampaignReport> saved = assertDoesNotThrow(() -> CampaignCsvReader.scanDirectory(tempDir));
        assertEquals(1, saved.size());
        assertEquals(CampaignStatus.ERREUR, saved.get(0).metadata().status());
        assertTrue(saved.get(0).metadata().errorDetail().contains("UNAUTHENTICATED"));
    }
}
