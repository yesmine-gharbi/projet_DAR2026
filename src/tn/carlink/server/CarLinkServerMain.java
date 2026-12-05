package tn.carlink.server;

import tn.carlink.rmi.RmiServerMain;
import tn.carlink.tcp.CarCatalogTcpServer;
import tn.carlink.tcp.TcpProtocol;

/**
 * POINT D'ENTRÉE N°1 — démarre le serveur TCP ET le serveur RMI dans le même processus.
 *
 * Les deux serveurs reçoivent la même instance de DataStore : c'est ce qui garantit
 * qu'une réservation faite par RMI est immédiatement visible dans le catalogue TCP.
 *
 * Ports par défaut : TCP 5000, registre RMI 1099, objet RMI 1100.
 * Modifiables avec -Dcarlink.tcp.port=..., -Dcarlink.rmi.port=..., -Dcarlink.rmi.objectPort=...
 */
public class CarLinkServerMain {

    public static void main(String[] args) throws Exception {
        int tcpPort = Integer.getInteger("carlink.tcp.port", TcpProtocol.DEFAULT_PORT);
        int rmiPort = Integer.getInteger("carlink.rmi.port", RmiServerMain.DEFAULT_REGISTRY_PORT);
        int objPort = Integer.getInteger("carlink.rmi.objectPort", RmiServerMain.DEFAULT_OBJECT_PORT);

        System.out.println("=== CarLink — serveurs répartis ===");
        DataStore store = new DataStore(System.getProperty("carlink.data.dir", "data"));

        new CarCatalogTcpServer(store, tcpPort).start();
        RmiServerMain.start(store, rmiPort, objPort);

        System.out.println("Serveurs prêts. Lancez maintenant tn.carlink.web.CarLinkWebServer.");
        System.out.println("Arrêt : bouton Stop d'IntelliJ ou Ctrl+C.");
    }
}
