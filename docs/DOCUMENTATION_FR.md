# CarLink — Dossier de projet

**Module :** Développement d'applications réparties (DAR)
**Sujet :** application web de location de voitures utilisant TCP Sockets et Java RMI
**Technologies :** Java 17/21, `java.net` (sockets), `java.rmi`, `com.sun.net.httpserver`, HTML, CSS, JavaScript

---

## 1. Présentation du projet

CarLink est une agence de location de voitures en ligne. Un visiteur consulte le parc, filtre les voitures par marque, prix ou disponibilité, crée un compte, se connecte et réserve une voiture pour une période. Un administrateur gère le parc (ajout, modification, activation/désactivation), consulte toutes les réservations, les clients et des statistiques.

L'intérêt du projet n'est pas la location elle-même, mais la façon dont l'application est **répartie** : le navigateur, le serveur web, le serveur de catalogue et le serveur métier sont des programmes distincts qui communiquent par le réseau avec deux technologies différentes.

## 2. Problématique et objectifs

**Problématique.** Dans une application de location, deux types de requêtes coexistent :

- des **consultations** très fréquentes (lister, chercher, filtrer), sans état, qui doivent être rapides et légères ;
- des **opérations métier** moins fréquentes mais sensibles (authentification, réservation, administration) qui exigent des règles strictes, un contrôle d'accès et des données structurées.

Comment faire collaborer, dans une même application, une communication bas niveau adaptée à la consultation et une communication orientée objet adaptée au métier, sans incohérence entre les deux ?

**Objectifs.**

1. Implémenter un vrai serveur **TCP** avec un protocole texte documenté (séparation des messages, en-tête, marqueur de fin, erreurs).
2. Implémenter un vrai service **Java RMI** (interface `Remote`, objet exporté, registre, DTO sérialisables, exceptions distantes).
3. Faire partager aux deux serveurs **le même dépôt de données** pour garantir la cohérence.
4. Empêcher les **doubles réservations** même en cas de requêtes simultanées (synchronisation Java).
5. Offrir une **interface web** qui rende visible, pour chaque action, la technologie utilisée et ce qui circule sur le réseau.

## 3. Cahier des charges

### 3.1 Exigences fonctionnelles

| N° | Exigence | Technologie |
|----|----------|-------------|
| F1 | Afficher toutes les voitures | TCP `LIST` / `FILTER` |
| F2 | Consulter la fiche d'une voiture | TCP `GET` |
| F3 | Rechercher par texte | TCP `SEARCH` / `FILTER` |
| F4 | Filtrer par marque, prix, disponibilité | TCP `FILTER` |
| F5 | Voitures libres sur une période | TCP `AVAILABLE` / `FILTER` |
| F6 | Inscription | RMI `register()` |
| F7 | Connexion / déconnexion | RMI `login()` / `logout()` |
| F8 | Réserver avec date de début et de fin | RMI `reserve()` |
| F9 | Annuler une réservation | RMI `cancelReservation()` |
| F10 | Consulter ses réservations | RMI `myReservations()` |
| F11 | Ajouter / modifier une voiture (admin) | RMI `addCar()` / `updateCar()` |
| F12 | Activer / désactiver une voiture (admin) | RMI `setCarActive()` |
| F13 | Consulter réservations, clients, statistiques (admin) | RMI `allReservations()`, `allUsers()`, `statistics()` |

### 3.2 Règles de gestion

- R1 : une voiture ne peut pas être réservée deux fois sur des périodes qui se chevauchent (bornes incluses).
- R2 : une voiture désactivée ne peut pas être réservée.
- R3 : la date de fin ne peut pas précéder la date de début ; la date de début ne peut pas être passée.
- R4 : un client ne peut annuler que ses propres réservations.
- R5 : seules les sessions de rôle `ADMIN` accèdent aux méthodes d'administration.
- R6 : e-mail unique et valide ; mot de passe de 6 caractères minimum, stocké haché.

### 3.3 Exigences techniques

Java 17 ou 21 uniquement, sans Maven, Gradle, Spring, Tomcat ni bibliothèque externe ; exécutable dans IntelliJ IDEA ; données persistées dans des fichiers locaux ; interface en français, responsive.

## 4. Fonctionnalités réalisées

**Espace client :** accueil avec recherche par dates, catalogue avec recherche et filtres (marque, prix min/max, période, libres aujourd'hui), fiche détaillée, réservation avec calcul du prix total, page « Mes réservations » avec annulation, inscription et connexion.

**Espace administrateur :** indicateurs (voitures, actives, réservations confirmées, clients, chiffre d'affaires), graphique des réservations par voiture, gestion du parc (ajout, modification avec aperçu, activation/désactivation), liste de toutes les réservations (avec annulation), liste des clients.

**Outils pédagogiques intégrés :** dock réseau et inspecteur sur toutes les pages, page « Architecture » avec schéma animé en direct, journal des échanges, tableau comparatif TCP/RMI, console TCP, interface RMI par réflexion, démonstrations de concurrence et de partage des données.

## 5. Architecture générale

![Diagramme de déploiement](diagrammes/deploiement.png)

L'application est composée de **trois niveaux** et de **deux processus Java** :

1. **Le navigateur** affiche les pages HTML et appelle l'API JSON en HTTP (`fetch`).
2. **Le serveur web** `CarLinkWebServer` (processus n°2, port 8080) sert les fichiers du dossier `web/` et joue le rôle de **passerelle** : il traduit chaque requête HTTP soit en commande TCP, soit en appel RMI. Le navigateur ne peut pas parler RMI : la passerelle est donc nécessaire.
3. **Le processus serveur** `CarLinkServerMain` (processus n°1) contient :
   - `CarCatalogTcpServer` sur le port 5000 ;
   - le registre RMI sur le port 1099 et l'objet `CarLinkRemoteImpl` exporté sur le port 1100 ;
   - **une seule instance** de `DataStore`, passée aux deux serveurs.

```
Navigateur ──HTTP──▶ CarLinkWebServer :8080 ──TCP──▶ CarCatalogTcpServer :5000 ─┐
                                            └─RMI──▶ CarLinkRemoteImpl :1100 ────┴─▶ DataStore ─▶ data/*.txt
                                                     (registre :1099)
```

**Pourquoi la même instance de DataStore ?** Si le serveur TCP et le serveur RMI avaient chacun leur copie des données, une réservation faite par RMI ne serait pas visible dans le catalogue TCP (incohérence). En les plaçant dans le même processus avec la même référence d'objet, toute écriture RMI est immédiatement lue par TCP. La démonstration « Partage des données » le prouve.

**Traçabilité.** La passerelle enregistre chaque échange dans un `TraceLog` (requête envoyée, réponse reçue, durée, port client, signature Java) et le renvoie au navigateur dans le champ `trace` de chaque réponse JSON. C'est ce qui alimente le dock réseau et la page Architecture.

## 6. TCP Sockets

### 6.1 Principe

TCP fournit un **flux d'octets fiable et ordonné** entre deux programmes. Il ne connaît ni messages ni objets : c'est au développeur de définir un **protocole applicatif** (comment découper le flux en messages, comment représenter les données, comment signaler la fin et les erreurs).

Côté serveur : `ServerSocket(5000)` → `accept()` bloque jusqu'à l'arrivée d'un client → on obtient un `Socket` dont on lit l'`InputStream` et écrit l'`OutputStream`. Côté client : `new Socket("localhost", 5000)`.

### 6.2 Implémentation dans CarLink

- `CarCatalogTcpServer` : un thread d'acceptation, puis chaque connexion est confiée à un **pool de 20 threads** (`ExecutorService`) ; plusieurs clients sont donc servis en parallèle. Un délai d'inactivité de 60 s ferme les connexions oubliées. Le serveur **ne fait que lire** le `DataStore`.
- `CarCatalogTcpClient` : ouvre une connexion, envoie une ligne, lit jusqu'à `END` ou `ERR|…`, envoie `QUIT`, ferme. La classe a aussi un `main` interactif (console type telnet).
- `TcpProtocol` : constantes et conversion `CarDto` ↔ ligne texte.

### 6.3 Protocole

| Élément | Choix |
|---------|-------|
| Encodage | UTF-8 |
| Séparation des messages | une requête = une ligne terminée par `\n` |
| Séparation des champs | caractère `|` (supprimé des données saisies) |
| Réponse correcte | `OK|n`, puis `n` lignes de données, puis `END` |
| Réponse en erreur | `ERR|message` (une seule ligne) |

L'en-tête `OK|n` annonce la taille de la réponse et le marqueur `END` permet au client de savoir qu'il a tout reçu sans fermer la connexion : ce sont les deux mécanismes de délimitation demandés.

Exemple réel :

```
→ FILTER||Kia|||1||
← OK|2
← CAR|1|Kia|Picanto|2023|Citadine|4|Manuelle|Essence|70.0|#C8102E|true|true|Petite citadine idéale pour la ville…
← CAR|10|Kia|Sportage|2024|SUV|5|Automatique|Hybride|190.0|#7A1F2B|true|true|SUV hybride moderne…
← END
```

Commandes : `PING`, `HELP`, `LIST`, `GET|id`, `SEARCH|texte`, `FILTER|texte|marque|prixMin|prixMax|dispo|début|fin`, `AVAILABLE|début|fin`, `BRANDS`, `QUIT`.

![Séquence TCP](diagrammes/sequence-tcp.png)

## 7. Java RMI

### 7.1 Principe

RMI (Remote Method Invocation) permet d'**appeler une méthode d'un objet situé dans une autre JVM** comme s'il était local. Le client manipule un **stub** (mandataire) qui implémente la même interface ; chaque appel est transmis sur le réseau, les arguments et la valeur de retour étant **sérialisés** automatiquement.

Éléments nécessaires :

1. une **interface distante** qui étend `java.rmi.Remote`, dont chaque méthode déclare `RemoteException` ;
2. une **implémentation** exportée (ici en héritant de `UnicastRemoteObject`) ;
3. un **registre** (annuaire) où l'objet est publié sous un nom ;
4. des **objets échangés sérialisables** (DTO).

### 7.2 Implémentation dans CarLink

- `CarLinkRemote` (package `common`, partagé) : 13 méthodes, chacune `throws RemoteException, CarLinkException` (sauf `logout` et `ping`).
- `CarLinkRemoteImpl` : hérite de `UnicastRemoteObject(1100)` ; gère les **sessions** (jeton UUID → id utilisateur) et vérifie le rôle avant chaque opération d'administration ; délègue au `DataStore`. Chaque appel est journalisé avec l'hôte appelant (`RemoteServer.getClientHost()`) et le thread RMI.
- `RmiServerMain.start()` : `LocateRegistry.createRegistry(1099)` puis `registry.rebind("CarLinkService", impl)`.
- `CarLinkRmiClient.connect()` : `LocateRegistry.getRegistry(host, 1099).lookup("CarLinkService")`.
- `CarLinkException` : exception **métier** sérialisable ; levée sur le serveur, elle est relancée telle quelle chez le client (ex. « déjà réservée sur cette période »).
- DTO : `CarDto`, `UserDto` (sans mot de passe), `ReservationDto`, `SessionDto`, `StatsDto`. Les dates voyagent en `java.time.LocalDate` (sérialisable).

![Séquence RMI](diagrammes/sequence-rmi.png)

## 8. Pourquoi TCP pour le catalogue et RMI pour le métier

| Critère | Catalogue → TCP | Opérations métier → RMI |
|---------|-----------------|-------------------------|
| Nature | lectures fréquentes, sans état | écritures, règles métier, sécurité |
| Données | listes plates, faciles à mettre en texte | objets riches (DTO, dates, listes, exceptions) |
| Coût | protocole minimal, réponse lisible | sérialisation Java, plus lourde mais typée |
| Erreurs | un simple `ERR|message` suffit | besoin d'exceptions métier distinctes des erreurs réseau |
| Contrat | protocole texte, ouvert à tout client (telnet, autre langage) | interface Java vérifiée à la compilation |
| Sécurité | aucune donnée sensible exposée | jeton de session, contrôle du rôle côté serveur |

En résumé : TCP donne le **contrôle total et la légèreté** pour diffuser le catalogue ; RMI donne l'**abstraction objet, le typage et les exceptions** nécessaires aux opérations qui modifient l'état et doivent être protégées.

## 9. Gestion des données et concurrence

- **Modèle :** `Car`, `User`, `Reservation` (entités serveur) ; une réservation référence une voiture (`carId`) et un utilisateur (`userId`) ; identifiants auto-incrémentés.
- **Synchronisation :** toutes les méthodes publiques de `DataStore` sont `synchronized`. Dans `reserve()`, la vérification de disponibilité et l'ajout forment ainsi une **section critique** : deux threads RMI ne peuvent pas vérifier « libre » en même temps puis réserver tous les deux. Le test `ConcurrentBookingTest` (et la démo web) lance 10 threads synchronisés par un `CountDownLatch` : une seule réservation réussit.
- **Persistance :** après chaque modification, trois fichiers texte (`cars.txt`, `users.txt`, `reservations.txt`) sont réécrits dans `data/` via un fichier temporaire puis un renommage (pas de fichier à moitié écrit). Ils sont rechargés au démarrage.
- **Mots de passe :** SHA-256 avec un sel aléatoire de 16 octets par utilisateur.

## 10. Diagrammes

### Diagramme de cas d'utilisation

![Cas d'utilisation](diagrammes/cas-utilisation.png)

### Diagramme de classes

![Diagramme de classes](diagrammes/classes.png)

Les sources Mermaid (`.mmd`) et les versions SVG sont dans `docs/diagrammes/`.

## 11. Description des principaux fichiers

| Fichier | Rôle |
|---------|------|
| `server/CarLinkServerMain.java` | point d'entrée n°1 : crée le `DataStore` et démarre TCP + RMI |
| `server/DataStore.java` | dépôt partagé, règles métier, synchronisation, persistance, jeu de démonstration |
| `tcp/TcpProtocol.java` | documentation et encodage du protocole |
| `tcp/CarCatalogTcpServer.java` | serveur socket multi-thread du catalogue |
| `tcp/CarCatalogTcpClient.java` | client socket + console interactive |
| `common/CarLinkRemote.java` | interface distante RMI |
| `rmi/CarLinkRemoteImpl.java` | objet distant, sessions, contrôle d'accès |
| `rmi/RmiServerMain.java` | création du registre et publication |
| `web/CarLinkWebServer.java` | point d'entrée n°2 : serveur HTTP, API JSON, fichiers statiques, démonstrations |
| `web/TcpGateway.java`, `web/RmiGateway.java` | appels TCP / RMI de la passerelle avec traçage |
| `web/TraceLog.java`, `web/Trace.java` | journal des échanges affiché dans l'interface |
| `demo/*.java` | démonstrations console (RMI, concurrence, partage) |
| `web/js/app.js` | code commun : API, en-tête, dock réseau, inspecteur, illustrations SVG |
| `web/architecture.html` + `js/architecture.js` | page de démonstration de l'architecture |

### API HTTP de la passerelle

| Route | Méthode | Traduction |
|-------|---------|------------|
| `/api/cars?q&brand&min&max&available&start&end` | GET | TCP `FILTER` |
| `/api/car?id=` | GET | TCP `GET` |
| `/api/brands` | GET | TCP `BRANDS` |
| `/api/tcp/raw` | POST | commande TCP brute (console) |
| `/api/register`, `/api/login`, `/api/logout` | POST | RMI |
| `/api/reservations` | GET / POST | RMI `myReservations` / `reserve` |
| `/api/reservations/cancel` | POST | RMI `cancelReservation` |
| `/api/admin/stats`, `/api/admin/reservations`, `/api/admin/users` | GET | RMI |
| `/api/admin/cars/save`, `/api/admin/cars/active` | POST | RMI `addCar`/`updateCar`, `setCarActive` |
| `/api/monitor`, `/api/status`, `/api/rmi/interface` | GET | journal, état, réflexion (local) |
| `/api/demo/concurrency`, `/api/demo/shared` | POST | démonstrations |

## 12. Installation et exécution

Voir `README.md` (scripts Windows/Linux) et `GUIDE_INTELLIJ_FR.md` (IntelliJ, pas à pas). En bref : compiler, lancer `CarLinkServerMain`, lancer `CarLinkWebServer`, ouvrir http://localhost:8080.

## 13. Scénarios de test

| N° | Scénario | Étapes | Résultat attendu | Vérifié |
|----|----------|--------|------------------|---------|
| T1 | Communication TCP | Console TCP : `HELP`, `LIST`, `GET|8`, `BONJOUR` | `OK|n … END` ; `ERR|Commande inconnue` | ✔ |
| T2 | Communication RMI | Lancer `RmiConsoleClient` | stub `$Proxy`, `ping()`, `login()` renvoie un `SessionDto` | ✔ |
| T3 | Affichage des voitures | Ouvrir le catalogue | 12 voitures, commande `FILTER|||||0||` dans le bandeau | ✔ |
| T4 | Filtres | Marque Kia + « libres aujourd'hui » | 2 voitures | ✔ |
| T5 | Création de compte | Inscription avec un nouvel e-mail | compte créé puis connexion automatique (2 appels RMI) | ✔ |
| T6 | Compte en double | Réinscrire le même e-mail | « Un compte existe déjà avec cet e-mail. » | ✔ |
| T7 | Connexion | `client@carlink.tn` / `client123` | redirection, nom affiché dans l'en-tête | ✔ |
| T8 | Mauvais mot de passe | mot de passe erroné | « E-mail ou mot de passe incorrect. » | ✔ |
| T9 | Réservation | Fiche → dates → Réserver | « Réservation #n confirmée », visible dans Mes réservations | ✔ |
| T10 | Double réservation | Réserver la même voiture, mêmes dates | `CarLinkException` « déjà réservée » | ✔ |
| T11 | Dates incohérentes | fin avant début | « La date de fin ne peut pas être antérieure… » | ✔ |
| T12 | Concurrence | Démo « Réservations simultanées » (10 threads) ou `ConcurrentBookingTest` | 1 acceptée, 9 refusées | ✔ |
| T13 | Annulation | Mes réservations → Annuler → Confirmer | statut « Annulée » | ✔ |
| T14 | Annulation d'autrui | `cancelReservation` sur la réservation d'un autre client | « Vous ne pouvez pas annuler la réservation d'un autre utilisateur. » | ✔ (test API) |
| T15 | Accès admin refusé | Compte client → page Administration | trame RMI `statistics()` refusée « Accès refusé » | ✔ |
| T16 | Ajout de voiture | Admin → Ajouter une voiture | toast `addCar()`, voiture relue par TCP `LIST` | ✔ |
| T17 | Voiture désactivée | Admin désactive, client tente de réserver | « Cette voiture est désactivée… » | ✔ |
| T18 | Partage TCP / RMI | Démo « Partage des données » ou `SharedDataDemo` | libre → absente → libre | ✔ |
| T19 | Persistance | Réserver, redémarrer les serveurs | la réservation est toujours là | ✔ |

## 14. Conclusion

CarLink montre concrètement deux façons de répartir une application Java. Les sockets TCP obligent à tout définir — découpage des messages, format, erreurs, gestion des connexions et des threads — mais donnent un protocole léger, lisible et universel, bien adapté à la consultation du catalogue. Java RMI masque le réseau derrière une interface Java : objets typés, exceptions métier propagées, contrat vérifié à la compilation, ce qui convient aux opérations sensibles comme l'authentification et la réservation.

La passerelle web relie ces deux mondes au navigateur, et le dépôt partagé synchronisé garantit qu'ils voient les mêmes données sans double réservation. L'interface rend ces mécanismes observables en direct, ce qui en fait un support de démonstration autant qu'une application.

**Pistes d'amélioration :** base de données (JDBC) à la place des fichiers, expiration des sessions, HTTPS, déploiement des serveurs TCP et RMI sur des machines différentes avec une base commune, notifications de disponibilité par callback RMI.
