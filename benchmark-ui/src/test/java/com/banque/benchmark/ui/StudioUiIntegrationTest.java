package com.banque.benchmark.ui;

import com.banque.benchmark.core.config.BenchmarkConfig;
import com.banque.benchmark.core.model.CampaignStatus;
import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import com.banque.benchmark.ui.view.StudioMainShell;
import com.banque.grpc.AccountRequest;
import com.banque.grpc.BalanceReply;
import com.banque.grpc.BankServiceGrpc;
import com.banque.grpc.LoginReply;
import com.banque.grpc.LoginRequest;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.stub.StreamObserver;
import javafx.application.Platform;
import javafx.scene.Scene;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test d'intégration JavaFX : vérifie que DAOBANK Benchmark Studio instancie ses 5 écrans sans erreur,
 * navigue proprement et exécute une campagne réelle hors du thread JavaFX contre un serveur gRPC éphémère.
 */
class StudioUiIntegrationTest {

    private static Server server;
    private static int port;
    private static boolean fxAvailable = false;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void initGrpcAndJavaFx() throws IOException {
        BankServiceGrpc.BankServiceImplBase svc = new BankServiceGrpc.BankServiceImplBase() {
            @Override
            public void login(LoginRequest request, StreamObserver<LoginReply> observer) {
                observer.onNext(LoginReply.newBuilder()
                        .setToken("tok-ui-test")
                        .setUsername(request.getUsername())
                        .setFullName("Testeur Studio")
                        .setExpiresInSeconds(1800)
                        .build());
                observer.onCompleted();
            }

            @Override
            public void getBalance(AccountRequest request, StreamObserver<BalanceReply> observer) {
                observer.onNext(BalanceReply.newBuilder()
                        .setAccountId(request.getAccountId())
                        .setBalance(5_000_000L)
                        .build());
                observer.onCompleted();
            }
        };

        server = ServerBuilder.forPort(0).addService(svc).build().start();
        port = server.getPort();

        try {
            CountDownLatch fxLatch = new CountDownLatch(1);
            try {
                Platform.startup(fxLatch::countDown);
            } catch (IllegalStateException alreadyStarted) {
                fxLatch.countDown();
            }
            fxAvailable = fxLatch.await(10, TimeUnit.SECONDS);
        } catch (Throwable t) {
            fxAvailable = false;
        }
    }

    @AfterAll
    static void shutdownServer() throws InterruptedException {
        if (server != null) {
            server.shutdown();
            server.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void instancieLesCinqEcransEtExecuteUneCampagneReelleSansBloquerUi() throws Exception {
        Assumptions.assumeTrue(fxAvailable, "Environnement d'affichage JavaFX indisponible");

        AtomicReference<Throwable> uiError = new AtomicReference<>();
        AtomicReference<StudioState> stateRef = new AtomicReference<>();
        AtomicReference<StudioBenchmarkService> serviceRef = new AtomicReference<>();
        CountDownLatch initLatch = new CountDownLatch(1);

        Platform.runLater(() -> {
            try {
                StudioState state = new StudioState();
                state.setWorkspaceResultsDirectory(tempDir);
                StudioBenchmarkService service = new StudioBenchmarkService(state);
                StudioMainShell shell = new StudioMainShell(state, service);
                Scene scene = new Scene(shell.getRoot(), 1200, 760);
                scene.getStylesheets().add(
                        Objects.requireNonNull(BenchmarkStudioApp.class.getResource("studio.css")).toExternalForm());

                // Parcourt les 5 écrans pour valider la construction complète des composants et graphiques
                for (StudioState.Screen screen : StudioState.Screen.values()) {
                    state.navigateTo(screen);
                    assertEquals(screen, state.getActiveScreen());
                }

                stateRef.set(state);
                serviceRef.set(service);
            } catch (Throwable t) {
                uiError.set(t);
            } finally {
                initLatch.countDown();
            }
        });

        assertTrue(initLatch.await(10, TimeUnit.SECONDS));
        assertNull(uiError.get(), () -> "Erreur UI à l'initialisation : " + uiError.get());

        // Exécute une campagne réelle depuis le service asynchrone
        CountDownLatch campaignDoneLatch = new CountDownLatch(1);
        BenchmarkConfig cfg = BenchmarkConfig.builder()
                .host("localhost")
                .port(port)
                .username("demo")
                .password("pw".toCharArray())
                .scenario("ui-e2e-test")
                .warmupCalls(15)
                .callsPerRun(20)
                .runs(2)
                .accountId("ACC0001")
                .outputDirectory(tempDir)
                .serverState("chaud")
                .build();

        Platform.runLater(() -> serviceRef.get().startCampaignAsync(cfg, campaignDoneLatch::countDown));

        assertTrue(campaignDoneLatch.await(20, TimeUnit.SECONDS), "La campagne asynchrone doit se terminer dans les délais");

        StudioState finalState = stateRef.get();
        assertFalse(finalState.isEngineRunning());
        assertNotNull(finalState.getSelectedCampaign());
        assertEquals(CampaignStatus.TERMINEE, finalState.getSelectedCampaign().metadata().status());
        assertEquals(2, finalState.liveSeriesResults().size());
        assertEquals(40L, finalState.getSelectedCampaign().metadata().totalMeasuredCalls());
    }
}
