package com.banque.client;

import com.banque.client.model.AccountView;
import com.banque.client.model.TransactionView;
import com.banque.client.util.Money;
import io.grpc.StatusRuntimeException;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * CONTRÔLEUR du tableau de bord (ÉTAPE 5a) : liste des comptes, solde, historique reçu en flux.
 * Règle : tout appel serveur se fait dans une Task (thread de fond) ; toute modification de
 * l'écran se fait sur le thread d'interface (setOnSucceeded, setOnFailed, Platform.runLater).
 */
public class DashboardController {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    @FXML private Label userLabel;
    @FXML private Label detailTitle;
    @FXML private Label balanceLabel;
    @FXML private Label messageLabel;
    @FXML private ListView<AccountView> accountsList;
    @FXML private TableView<TransactionView> historyTable;
    @FXML private TableColumn<TransactionView, String> dateColumn;
    @FXML private TableColumn<TransactionView, String> typeColumn;
    @FXML private TableColumn<TransactionView, TransactionView> amountColumn; // la colonne reçoit toute la ligne (couleur selon le type)
    @FXML private TableColumn<TransactionView, String> balanceAfterColumn;

    private String selectedAccountId; // compte actuellement affiché
    private Task<Void> historyTask;   // lecture de flux en cours (annulée si on change de compte)

    @FXML
    private void initialize() {
        userLabel.setText(Main.client().fullName());
        configureAccountsList();
        configureHistoryTable();
        loadAccounts();
    }

    // ---------- configuration des composants ----------

    private void configureAccountsList() {
        // CellFactory : « comment dessiner UNE ligne de la liste ». Réutilisée pour chaque compte.
        accountsList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(AccountView account, boolean empty) {
                super.updateItem(account, empty); // appel obligatoire : gère la sélection et l'état interne
                if (empty || account == null) {
                    setGraphic(null);
                    return;
                }
                Label id = new Label(account.id());
                id.getStyleClass().add("account-id");
                Label balance = new Label("Disponible  " + Money.format(account.balance()));
                balance.getStyleClass().add("account-balance");
                setGraphic(new VBox(3, id, balance));
            }
        });
        accountsList.getSelectionModel().selectedItemProperty().addListener((obs, old, account) -> {
            if (account != null) showAccount(account);
        });
    }

    private void configureHistoryTable() {
        // CellValueFactory : « quelle valeur affiche cette colonne pour une ligne donnée ».
        dateColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().date().format(DATE_FORMAT)));
        typeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().typeLabel()));
        balanceAfterColumn.setCellValueFactory(c -> new SimpleStringProperty(Money.format(c.getValue().balanceAfter())));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        amountColumn.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(TransactionView t, boolean empty) {
                super.updateItem(t, empty);
                getStyleClass().removeAll("amount-in", "amount-out"); // les cellules sont recyclées : on nettoie
                if (empty || t == null) {
                    setText(null);
                    return;
                }
                setText((t.isCredit() ? "+ " : "- ") + Money.format(t.amount()));
                getStyleClass().add(t.isCredit() ? "amount-in" : "amount-out");
            }
        });
    }

    // ---------- chargements (fond) ----------

    private void loadAccounts() {
        Task<List<AccountView>> task = new Task<>() {
            @Override
            protected List<AccountView> call() { // thread de FOND
                return Main.client().listAccounts();
            }
        };
        task.setOnSucceeded(e -> { // thread d'INTERFACE
            accountsList.getItems().setAll(task.getValue());
            if (accountsList.getItems().isEmpty()) showMessage("Aucun compte pour cet utilisateur.");
            else accountsList.getSelectionModel().selectFirst(); // déclenche showAccount via l'écouteur
        });
        task.setOnFailed(e -> handleError(task.getException()));
        runInBackground(task, "load-accounts");
    }

    private void showAccount(AccountView account) {
        selectedAccountId = account.id();
        detailTitle.setText("Compte " + account.id());
        balanceLabel.setText(Money.format(account.balance()));
        loadHistory(account.id());
    }

    private void loadHistory(String accountId) {
        if (historyTask != null) historyTask.cancel(); // l'utilisateur a changé de compte : on abandonne l'ancien flux
        historyTable.getItems().clear();
        hideMessage();

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() { // thread de FOND : lit le flux gRPC, bloquant
                Main.client().streamHistory(accountId, transaction -> {
                    if (isCancelled()) return false;
                    Platform.runLater(() -> { // retour sur le thread d'INTERFACE pour ajouter la ligne
                        // Garde-fou : un vieux flux ne doit pas écrire dans le tableau d'un AUTRE compte
                        if (accountId.equals(selectedAccountId)) historyTable.getItems().add(transaction);
                    });
                    return true;
                });
                return null;
            }
        };
        task.setOnFailed(e -> handleError(task.getException()));
        historyTask = task;
        runInBackground(task, "load-history");
    }

    // ---------- erreurs et navigation ----------

    private void handleError(Throwable error) {
        if (error instanceof StatusRuntimeException ex) {
            switch (ex.getStatus().getCode()) {
                case UNAUTHENTICATED -> { // jeton expiré (30 min) : retour à l'écran de connexion
                    Main.client().logout();
                    Main.showScreen("login.fxml");
                }
                case UNAVAILABLE -> showMessage("Serveur injoignable.");
                case DEADLINE_EXCEEDED -> showMessage("Le serveur met trop de temps à répondre.");
                default -> showMessage("Erreur inattendue (" + ex.getStatus().getCode() + ").");
            }
        } else {
            showMessage("Erreur inattendue.");
        }
    }

    @FXML
    private void handleLogout() {
        if (historyTask != null) historyTask.cancel();
        Main.client().logout();
        Main.showScreen("login.fxml");
    }

    private void showMessage(String text) {
        messageLabel.setText(text);
        messageLabel.setManaged(true);
        messageLabel.setVisible(true);
    }

    private void hideMessage() {
        messageLabel.setManaged(false);
        messageLabel.setVisible(false);
    }

    private static void runInBackground(Task<?> task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }
}
