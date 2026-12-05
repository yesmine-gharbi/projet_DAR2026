package tn.carlink.rmi;

import tn.carlink.common.CarLinkRemote;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/** Petit utilitaire pour obtenir le stub RMI depuis le registre. */
public final class CarLinkRmiClient {

    private CarLinkRmiClient() {
    }

    /**
     * Recherche l'objet distant dans le registre.
     * Le résultat est un "stub" : un objet local qui transmet chaque appel au serveur.
     */
    public static CarLinkRemote connect(String host, int registryPort) throws Exception {
        Registry registry = LocateRegistry.getRegistry(host, registryPort);
        return (CarLinkRemote) registry.lookup(CarLinkRemote.SERVICE_NAME);
    }
}
