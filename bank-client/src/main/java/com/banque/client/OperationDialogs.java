package com.banque.client;

import com.banque.client.util.Money;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.Optional;

/**
 * Fenêtres de saisie (ÉTAPES 5b et 5c) : montant seul (dépôt, retrait) ou destinataire + montant (virement).
 *
 * Elles ne font AUCUN appel réseau : elles valident la saisie par confort et renvoient ce que l'utilisateur
 * a demandé, en CENTIMES. La vraie vérification (solde, propriété du compte) reste côté serveur.
 * showAndWait() bloque jusqu'à la fermeture de la fenêtre : c'est autorisé SUR le thread d'interface.
 */
final class OperationDialogs {

    /** Virement saisi : compte destinataire + montant en centimes. */
    record TransferData(String toAccount, long cents) {}

    private OperationDialogs() {}

    /** Dépôt / retrait. Vide si l'utilisateur annule. */
    static Optional<Long> askAmount(Window owner, String title, String header, String confirmText) {
        Dialog<Long> dialog = baseDialog(owner, title, header);
        ButtonType ok = new ButtonType(confirmText, ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, cancelButton());

        TextField amount = new TextField();
        amount.setPromptText("0,00");
        Label error = errorLabel();
        dialog.getDialogPane().setContent(new VBox(6, fieldLabel("Montant (FCFA)"), amount, error));

        // Filtre sur le bouton de confirmation : saisie invalide -> on CONSOMME l'événement
        // (la fenêtre reste ouverte) et on affiche la raison.
        Node okNode = dialog.getDialogPane().lookupButton(ok);
        okNode.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                Money.parse(amount.getText());
            } catch (IllegalArgumentException e) {
                showError(error, e.getMessage());
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == ok ? Money.parse(amount.getText()) : null);

        Platform.runLater(amount::requestFocus);
        return dialog.showAndWait();
    }

    /**
     * Virement. La liste propose VOS autres comptes ; la liste est « éditable » : on peut aussi taper
     * le numéro d'un compte extérieur.
     */
    static Optional<TransferData> askTransfer(Window owner, String fromAccount, List<String> ownOtherAccounts) {
        Dialog<TransferData> dialog = baseDialog(owner, "Virement", "Depuis le compte " + fromAccount);
        ButtonType ok = new ButtonType("Virer", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, cancelButton());

        ComboBox<String> destination = new ComboBox<>();
        destination.getItems().addAll(ownOtherAccounts);
        destination.setEditable(true);
        destination.setPromptText("Numéro de compte");
        destination.setMaxWidth(Double.MAX_VALUE);

        TextField amount = new TextField();
        amount.setPromptText("0,00");
        Label error = errorLabel();
        dialog.getDialogPane().setContent(new VBox(6,
                fieldLabel("Compte destinataire"), destination,
                fieldLabel("Montant (FCFA)"), amount, error));

        Node okNode = dialog.getDialogPane().lookupButton(ok);
        okNode.addEventFilter(ActionEvent.ACTION, event -> {
            String to = destinationText(destination);
            try {
                if (to.isEmpty()) throw new IllegalArgumentException("Indiquez le compte destinataire.");
                if (to.equals(fromAccount)) throw new IllegalArgumentException("Choisissez un autre compte que la source.");
                Money.parse(amount.getText());
            } catch (IllegalArgumentException e) {
                showError(error, e.getMessage());
                event.consume();
            }
        });
        dialog.setResultConverter(button -> button == ok
                ? new TransferData(destinationText(destination), Money.parse(amount.getText()))
                : null);

        Platform.runLater(destination::requestFocus);
        return dialog.showAndWait();
    }

    // ---------- outils internes ----------

    /** Texte choisi dans la liste OU tapé : le texte de l'éditeur reflète les deux. */
    private static String destinationText(ComboBox<String> combo) {
        String text = combo.getEditor().getText();
        return text == null ? "" : text.trim();
    }

    private static <R> Dialog<R> baseDialog(Window owner, String title, String header) {
        Dialog<R> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(header);
        // Une fenêtre de dialogue est une AUTRE scène : elle n'hérite pas du CSS de l'écran, on le lui donne.
        dialog.getDialogPane().getStylesheets().add(
                OperationDialogs.class.getResource("dashboard.css").toExternalForm());
        dialog.getDialogPane().getStyleClass().add("op-dialog");
        dialog.getDialogPane().setMinWidth(380);
        return dialog;
    }

    private static ButtonType cancelButton() {
        return new ButtonType("Annuler", ButtonBar.ButtonData.CANCEL_CLOSE);
    }

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private static Label errorLabel() {
        Label label = new Label();
        label.getStyleClass().add("dialog-error");
        label.setVisible(false);
        label.setManaged(false);
        label.setWrapText(true);
        return label;
    }

    private static void showError(Label label, String message) {
        label.setText(message);
        label.setManaged(true);
        label.setVisible(true);
    }
}
