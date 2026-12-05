package com.banque.benchmark.ui;

import com.banque.benchmark.ui.service.StudioBenchmarkService;
import com.banque.benchmark.ui.state.StudioState;
import com.banque.benchmark.ui.view.StudioMainShell;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.util.Objects;

/**
 * Point d'entrée de l'application JavaFX indépendante <b>DAOBANK Benchmark Studio</b>.
 *
 * <p>Peut être lancée directement sans démarrer l'application bancaire {@code bank-client} :
 * <pre>
 *   mvn -pl benchmark-ui javafx:run
 * </pre>
 */
public final class BenchmarkStudioApp extends Application {

    private StudioBenchmarkService benchmarkService;

    @Override
    public void start(Stage primaryStage) {
        StudioState state = new StudioState();
        this.benchmarkService = new StudioBenchmarkService(state);

        StudioMainShell shell = new StudioMainShell(state, benchmarkService);
        Scene scene = new Scene(shell.getRoot(), 1240, 780);
        scene.getStylesheets().add(
                Objects.requireNonNull(BenchmarkStudioApp.class.getResource("studio.css")).toExternalForm());

        primaryStage.setTitle("DAOBANK Benchmark Studio — Analyse de performance gRPC");
        primaryStage.setScene(scene);
        primaryStage.setMinWidth(1020);
        primaryStage.setMinHeight(660);
        primaryStage.show();

        // Charge immédiatement en tâche de fond les campagnes déjà présentes sur disque
        benchmarkService.refreshWorkspaceCampaignsAsync(null);

        // Permet un test automatisé de démarrage propre sans interaction humaine (-Dstudio.autoclose.ms=1500)
        String autoCloseMs = System.getProperty("studio.autoclose.ms");
        if (autoCloseMs != null && !autoCloseMs.isBlank() && !autoCloseMs.startsWith("${")) {
            try {
                long delay = Long.parseLong(autoCloseMs.trim());
                if (delay > 0) {
                    Thread closer = new Thread(() -> {
                        try {
                            Thread.sleep(Math.max(200L, delay));
                        } catch (InterruptedException ignored) {
                        }
                        Platform.runLater(primaryStage::close);
                    }, "studio-autoclose");
                    closer.setDaemon(true);
                    closer.start();
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @Override
    public void stop() {
        if (benchmarkService != null) {
            benchmarkService.requestCancelActiveCampaign();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
