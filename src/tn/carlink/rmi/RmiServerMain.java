package tn.carlink.rmi;

import tn.carlink.common.CarLinkRemote;
import tn.carlink.server.DataStore;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/**
 * Démarrage du registre RMI et publication de l'objet distant.
 *
 * Étapes :
 *  1. LocateRegistry.createRegistry(1099) : crée l'annuaire RMI dans ce processus.
 *  2. new CarLinkRemoteImpl(...)          : crée et exporte l'objet distant (port 1100).
 *  3. registry.rebind("CarLinkService")   : publie l'objet sous un nom.
 * Un client fera ensuite registry.lookup("CarLinkService") pour obtenir le stub.
 */
public class RmiServerMain {

    public static final int DEFAULT_REGISTRY_PORT = 1099;
    public static final int DEFAULT_OBJECT_PORT = 1100;

    public static Registry start(DataStore store, int registryPort, int objectPort) throws Exception {
        // Force l'adresse annoncée dans les stubs (évite les soucis avec plusieurs cartes réseau).
        if (System.getProperty("java.rmi.server.hostname") == null) {
            System.setProperty("java.rmi.server.hostname", "localhost");
        }
        Registry registry = LocateRegistry.createRegistry(registryPort);
        CarLinkRemoteImpl service = new CarLinkRemoteImpl(store, objectPort);
        registry.rebind(CarLinkRemote.SERVICE_NAME, service);
        System.out.println("[RMI] Registre sur le port " + registryPort + ", objet '" + CarLinkRemote.SERVICE_NAME
                + "' exporté sur le port " + objectPort);
        return registry;
    }

    /** Lancement autonome (sans TCP). Pour la démo, préférez tn.carlink.server.CarLinkServerMain. */
    public static void main(String[] args) throws Exception {
        DataStore store = new DataStore(System.getProperty("carlink.data.dir", "data"));
        start(store, Integer.getInteger("carlink.rmi.port", DEFAULT_REGISTRY_PORT),
                Integer.getInteger("carlink.rmi.objectPort", DEFAULT_OBJECT_PORT));
        System.out.println("[RMI] Mode autonome : le serveur TCP n'est pas démarré dans ce processus.");
    }
}
