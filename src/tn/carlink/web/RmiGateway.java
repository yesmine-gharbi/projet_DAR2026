package tn.carlink.web;

import tn.carlink.common.CarLinkException;
import tn.carlink.common.CarLinkRemote;
import tn.carlink.rmi.CarLinkRmiClient;

import java.rmi.ConnectException;
import java.rmi.NoSuchObjectException;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.util.Collection;
import java.util.Map;

/**
 * Côté passerelle web : obtient le stub RMI (lookup dans le registre) et exécute
 * les appels distants en enregistrant la trace de chaque appel.
 */
public class RmiGateway {

    /** Un appel distant à exécuter sur le stub. */
    public interface RemoteCall<T> {
        T call(CarLinkRemote remote) throws Exception;
    }

    private final String host;
    private final int port;
    private final TraceLog log;
    private CarLinkRemote stub;

    public RmiGateway(String host, int port, TraceLog log) {
        this.host = host;
        this.port = port;
        this.log = log;
    }

    private synchronized CarLinkRemote stub() throws Exception {
        if (stub == null) stub = CarLinkRmiClient.connect(host, port);
        return stub;
    }

    private synchronized void resetStub() {
        stub = null;
    }

    /**
     * @param signature  signature Java de la méthode distante (affichée dans le moniteur)
     * @param callText   appel avec les valeurs des arguments
     */
    public <T> Outcome<T> call(String method, String signature, String callText, String httpPath,
                               boolean record, RemoteCall<T> fn) {
        Trace t = new Trace("RMI", method, host + ":" + port + "/" + CarLinkRemote.SERVICE_NAME, callText);
        t.httpPath = httpPath;
        t.details.put("Signature", signature);
        long t0 = System.nanoTime();
        try {
            T value;
            try {
                value = fn.call(stub());
            } catch (ConnectException | NoSuchObjectException | NotBoundException e) {
                // Le serveur a peut-être redémarré : l'appel n'a pas été exécuté, on refait un lookup.
                resetStub();
                value = fn.call(stub());
            }
            t.durationMs = (System.nanoTime() - t0) / 1_000_000;
            t.details.put("Stub", stub().getClass().getSimpleName() + " (proxy dynamique généré par RMI)");
            describe(value, t);
            if (record) log.add(t);
            return new Outcome<>(value, null, t, false, false);
        } catch (CarLinkException e) {
            t.durationMs = (System.nanoTime() - t0) / 1_000_000;
            t.ok = false;
            t.response.add("throws CarLinkException : " + e.getMessage());
            t.details.put("Exception", "Exception métier sérialisée par le serveur et relancée côté client");
            if (record) log.add(t);
            boolean expired = e.getMessage() != null && e.getMessage().startsWith("Session invalide");
            return new Outcome<>(null, e.getMessage(), t, expired, false);
        } catch (Exception e) {
            resetStub();
            t.durationMs = (System.nanoTime() - t0) / 1_000_000;
            t.ok = false;
            Throwable root = e;
            while (root.getCause() != null) root = root.getCause();
            t.response.add("throws " + e.getClass().getSimpleName() + " : " + root.getMessage());
            if (record) log.add(t);
            boolean network = e instanceof RemoteException || e instanceof NotBoundException;
            String msg = network
                    ? "Le serveur RMI ne répond pas (" + host + ":" + port + "). Démarrez CarLinkServerMain."
                    : "Erreur lors de l'appel distant : " + root.getMessage();
            return new Outcome<>(null, msg, t, false, network);
        }
    }

    /** Résume la valeur de retour pour le moniteur (les objets sont affichés via toString()). */
    private static void describe(Object value, Trace t) {
        if (value == null) {
            t.response.add("void (aucune valeur de retour)");
        } else if (value instanceof Collection) {
            Collection<?> c = (Collection<?>) value;
            t.response.add("List de " + c.size() + " objet(s) sérialisé(s)");
            int i = 0;
            for (Object o : c) {
                if (i++ == 6) {
                    t.response.add("… " + (c.size() - 6) + " autre(s)");
                    break;
                }
                t.response.add("  " + o);
            }
        } else if (value instanceof Map) {
            t.response.add(value.toString());
        } else {
            t.response.add(value.toString());
        }
        if (value != null) t.details.put("Type retourné", value.getClass().getSimpleName());
    }
}
