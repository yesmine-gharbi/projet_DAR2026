package tn.carlink.web;

/** Résultat d'un appel réparti : valeur OU message d'erreur, plus la trace de l'échange. */
public class Outcome<T> {
    final T value;
    final String error;
    final Trace trace;
    final boolean sessionExpired;
    final boolean networkError;

    Outcome(T value, String error, Trace trace, boolean sessionExpired, boolean networkError) {
        this.value = value;
        this.error = error;
        this.trace = trace;
        this.sessionExpired = sessionExpired;
        this.networkError = networkError;
    }

    boolean ok() {
        return error == null;
    }
}
