package com.banque.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vérifie que la résolution du chemin H2 fonctionne quel que soit le répertoire courant
 * depuis lequel le serveur ou SeedDemoData est démarré.
 */
class DatabasePathResolutionTest {

    @TempDir
    Path tempDir;

    @Test
    void retrouveLaRacineDuDepotDepuisRacineOuSousDossier() throws IOException {
        Path fakeRoot = tempDir.resolve("banque-grpc");
        Path serverModule = fakeRoot.resolve("bank-server");
        Path scriptsDir = fakeRoot.resolve("scripts");
        Files.createDirectories(serverModule);
        Files.createDirectories(scriptsDir);
        Files.writeString(fakeRoot.resolve("pom.xml"), "<project/>");

        Path expected = fakeRoot.resolve("data").resolve("daobank");

        assertEquals(expected, Database.resolveDefaultDbBasePath(fakeRoot));
        assertEquals(expected, Database.resolveDefaultDbBasePath(serverModule));
        assertEquals(expected, Database.resolveDefaultDbBasePath(scriptsDir));
    }

    @Test
    void utiliseSousDossierDataLocalHorsDepotDaobank() throws IOException {
        Path isolatedDir = tempDir.resolve("autre-dossier");
        Files.createDirectories(isolatedDir);

        Path resolved = Database.resolveDefaultDbBasePath(isolatedDir);
        assertEquals(isolatedDir.resolve("data").resolve("daobank"), resolved);
    }

    @Test
    void proprieteSystemePrioritaireSurResolutionParDefaut() {
        String previous = System.getProperty(Database.PROP_JDBC_URL);
        try {
            System.setProperty(Database.PROP_JDBC_URL, "jdbc:h2:mem:test_priorite;DB_CLOSE_DELAY=-1");
            assertEquals("jdbc:h2:mem:test_priorite;DB_CLOSE_DELAY=-1", Database.resolveJdbcUrl());
        } finally {
            if (previous == null) {
                System.clearProperty(Database.PROP_JDBC_URL);
            } else {
                System.setProperty(Database.PROP_JDBC_URL, previous);
            }
        }
    }
}
