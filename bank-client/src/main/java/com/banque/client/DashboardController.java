package com.banque.client;

import javafx.fxml.FXML;
import javafx.scene.control.Label;

/** CONTRÔLEUR de dashboard.fxml. Pour l'instant : accueil + déconnexion (le solde arrive à l'étape 5). */
public class DashboardController {

    @FXML private Label welcomeLabel;

    /** initialize() est appelée automatiquement par JavaFX APRÈS le remplissage des champs @FXML. */
    @FXML
    private void initialize() {
        welcomeLabel.setText("Bonjour, " + Main.client().fullName());
    }

    @FXML
    private void handleLogout() {
        Main.client().logout();
        Main.showScreen("login.fxml");
    }
}
