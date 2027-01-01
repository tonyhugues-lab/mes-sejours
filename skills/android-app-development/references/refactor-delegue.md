# Refactor séquentiel par étapes déléguées (Mes Séjours)

Quand un refactor couvre plusieurs lots indépendants (découpage d'une god-activity,
concurrence `Thread`/`runOnUiThread` → coroutines, singletons, dédup de helpers) :

- Un lot = une étape déléguée à un sous-agent, **séquentiellement** (émulateur partagé :
  aucune commande émutrice en parallèle).
- Le brief de l'enfant doit contenir : chemin du repo + variables d'env gradle, les
  gates de vérification (`./gradlew testDebugUnitTest assembleDebug` ET
  `python tools/captures.py check`), les interdictions explicites (pas de commit/push,
  pas de bump versionCode, pas de `captures.py capture` sauf justification), et un
  output schema (files_changed, tests_added, tests_result, captures_result, notes).
  Le brief doit aussi contenir le **protocole anti-envie de diagnostiquer l'émulateur** :
  si le `check` échoue avec taps perdus / trames noires, cold-restart l'AVD une fois
  (`adb emu kill` + relance `-no-snapshot`, réinstaller l'APK), relancer le check une
  seule fois, sinon répondre en signalant l'instabilité environnementale (les tests
  unitaires restant le verdict principal) — pas de boucle de diagnostic des taps, pas
  de reboot guest répété, pas de re-baseline.
  Attention : un `adb reboot` du guest ne répare pas un canal tactile dégradé
  (trames noires, taps perdus) — seul le cold-restart côté hôte soigne ; un enfant
  qui reboot le guest en boucle diagnostique mal : lui steerer vers le protocole.
- **Brief anti-archéologie** : nommer dans le brief les signatures d'API déjà connues
  (classes, méthodes, package) et borner la vérification exploratoire (« vérifie au plus
  3 commandes ciblées ; sinon garde l'API standard et note-le ») — un enfant livré à lui
 -même a passé ~15 min à extraire un AAR et faire du `javap` sur six classes osmdroid pour
  confirmer des signatures qu'on pouvait lui donner ; cette archéologie est du temps pur.
- **Analyser le temps réel d'un sous-agent** (« ça prend trop de temps, où a-t-on perdu ? ») :
  parser le transcript live horodaté (`…\hermes\cache\delegation\live\<deleg>\task-0.log`,
  lignes `HH:MM:SS kind | …`) : les GAPS entre actions successives = latence de raisonnement
  du modèle ; les deltas tool→result = temps d'outil ; compter les results en erreur comme
  temps perdu. Sur cette machine les enfants tournent sur le LLM local : le mur du temps est
  dominé par la latence de think (blocs de 46 à 100 s par tour), les outils coûtant ≤ 3 s —
  donc réduire le NOMBRE DE TOURS de raisin (briefs larges et préventifs : contraintes + API +
  pièges connus d'un coup), jamais ajouter d'outils ; une panne infrastructure transiente qui
  tue un enfant (voir plus haut) ajoute son temps de survie : en comptabiliser la durée.
- Suivre un enfant sans bloquer : `delegate_task(action='list')` (ids/statut) et le
  tail du transcript live (`…\hermes\cache\delegation\live\<deleg>\task-0.log`) pour
  répondre aux « il est où ? » ; ne pas lancer gradlew en parallèle d'un build enfant
  (lock Gradle sur le même projet).
- Faire confiance aux gates verts de l'enfant avec chiffres concrets ; le parent ne
  relance pas les vérifications mais **committe localement entre chaque étape** avant
  de lancer la suivante.
- **Tour non supervisé** : un tour déclenché par un résultat de délégation ne peut pas
  `git push` (approbation bloque les écritures vers un remote) — commit local, push
  remis au tour suivant supervisé ; ne pas chercher de contournement.
- Pattern de découpage d'une god-activity (validé : JourneeActivity 1 115 → 596 lignes) :
  (a) classe contrôleur carte (marqueurs/polylignes/zoom/purge), (b) classe dialogue
  avec callback `onFermeture` pour que le parent garde son refresh, (c) helpers purs
  imbriqués → objet testable en JVM unitaire. Vérifier `captures.py check` après chaque
  découpage (le UI doit rester identique pixel par pixel).
- Recette concurrence : activités → `lifecycleScope.launch { withContext(Dispatchers.IO) {
  apiSync(); …UI… } }` (annulation auto à la destruction) ; objets non-activités →
  `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)` dédié et documenté,
  jamais `GlobalScope` ; avant la migration, extraire du objet réseau des API
  **synchrones publiques** (`piedMessage`, `piedGeoSync`, `planTransportsSync`) pour que
  les tests les exercent avec le faux HTTP ; supprimer les wrappers à callback une fois
  tous les appelants migrés.
- Après chaque étape, ajouter des tests dès que l'étape produit une surface testable
  (helpers purs, API synchrones) ; les étapes purement UI s'appuient sur la suite de
  captures (`references/tests-captures.md`).
- Après le dernier lot, livraison classique (bump versionCode/Name, build, copie
  `sejours-vN.apk`, commit du bump, push, tag vN avec l'APK joint) ; les notes de
  release disent « aucun changement visible (captures 0 %) » + le récapitulatif des
  lots internes — un refactor pur se livre quand même, l'UpdateChecker in-app a besoin
  du tag.
