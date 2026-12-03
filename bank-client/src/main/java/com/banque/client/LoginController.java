package com.banque.client;

import io.grpc.StatusRuntimeException;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;

/**
 * CONTRÔLEUR de login.fxml (ÉTAPE 4d : appelle réellement le serveur).
 *
 * Schéma à retenir : clic -> on désactive le bouton -> la tâche s'exécute dans un thread de FOND
 * (appel réseau bloquant) -> à la fin, JavaFX rappelle setOnSucceeded / setOnFailed SUR LE THREAD
 * D'INTERFACE, où l'on peut modifier l'écran en toute sécurité.
 */
public class LoginController {

    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Label errorLabel;
    @FXML private Button loginButton;

    @FXML
    private void handleLogin() {
        String username = usernameField.getText().trim();
        String password = passwordField.getText();

        // Contrôle de confort côté client ; la vraie vérification reste côté serveur.
        if (username.isEmpty() || password.isEmpty()) {
            showMessage("Renseignez l'identifiant et le mot de passe.");
            return;
        }

        loginButton.setDisable(true);          // évite le double clic pendant l'appel
        loginButton.setText("Connexion…");
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {            // thread de FOND : appel réseau bloquant autorisé ici
                Main.client().login(username, password);
                return null;
            }
        };
        task.setOnSucceeded(e -> {             // thread d'INTERFACE
            passwordField.clear();             // ne garde pas le mot de passe dans le champ
            Main.showScreen("dashboard.fxml");
        });
        task.setOnFailed(e -> {                // thread d'INTERFACE
            loginButton.setDisable(false);
            loginButton.setText("Se connecter");
            passwordField.clear();
            showMessage(messageFor(task.getException()));
        });

        Thread thread = new Thread(task, "login");
        thread.setDaemon(true);                // ne bloque pas la fermeture de l'application
        thread.start();
    }

    /** Traduit une erreur technique en message compréhensible ; aucun détail interne n'est affiché. */
    private static String messageFor(Throwable error) {
        if (error instanceof StatusRuntimeException ex) {
            return switch (ex.getStatus().getCode()) {
                case UNAUTHENTICATED -> "Identifiant ou mot de passe incorrect.";
                case UNAVAILABLE -> "Serveur injoignable. Vérifiez qu'il est démarré.";
                case DEADLINE_EXCEEDED -> "Le serveur met trop de temps à répondre.";
                default -> "Erreur inattendue (" + ex.getStatus().getCode() + ").";
            };
        }
        return "Erreur inattendue.";
    }

    private void showMessage(String text) {
        errorLabel.setText(text);
        errorLabel.setManaged(true);
        errorLabel.setVisible(true);
    }
}
