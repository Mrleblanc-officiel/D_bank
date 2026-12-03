package com.banque.client;

import com.banque.client.config.GrpcConfig;
import com.banque.client.service.BankGrpcClient;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Point d'entrée du client DAOBANK (ÉTAPE 4d : login branché sur le serveur).
 * Main détient les deux choses PARTAGÉES par tous les écrans : la fenêtre et le client gRPC.
 * (Un simple accès statique suffit pour l'instant : pas d'abstraction prématurée.)
 */
public class Main extends Application {

    private static Stage primaryStage;
    private static BankGrpcClient client;

    public static BankGrpcClient client() { return client; }

    /** Remplace le contenu de la fenêtre par un autre écran FXML (même fenêtre, même taille). */
    public static void showScreen(String fxml) {
        try {
            Parent root = FXMLLoader.load(Main.class.getResource(fxml));
            primaryStage.getScene().setRoot(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Écran introuvable ou invalide : " + fxml, e);
        }
    }

    @Override
    public void start(Stage stage) throws Exception {
        primaryStage = stage;
        client = new BankGrpcClient(GrpcConfig.host(), GrpcConfig.port());

        Parent racine = FXMLLoader.load(Main.class.getResource("login.fxml"));
        stage.setTitle("DAOBANK");
        stage.setScene(new Scene(racine, 1000, 640));
        stage.setMinWidth(820);
        stage.setMinHeight(560);
        stage.show();
    }

    /** Appelée par JavaFX à la fermeture de la fenêtre : on libère la connexion réseau. */
    @Override
    public void stop() {
        if (client != null) client.close();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
