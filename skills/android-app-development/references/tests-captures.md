# Tests unitaires + captures de régression (Mes Séjours)

## Lancer
- `gradlew testDebugUnitTest` — 84 tests (TrajetsTest, TrajetPlanningTest, DatesTest,
  DbTest, DbOfTest, ImagesTest, SejourJsonTest, GalerieTest, EtapesDistTest).
- `gradlew jacocoTestReport` — XML/HTML dans `app/build/reports/jacoco/testDebugUnitTest/`.
- `python tools/captures.py capture` (baseline) / `check` (comparaison, exit 1 si dérive).

## Pièges connus
- JaCoCo + Robolectric : les classes instrumentées par Robolectric ne correspondent
  pas aux class IDs du build → couverture sous-estimée à ~0 %. Garder les tests des
  fonctions pures (Trajets, Dates) en JVM pur : `testImplementation("org.json:json")`
  fournit org.json et `isReturnDefaultValues = true` neutralise android.util.Log.
- `am start -n pkg/.ActiviteInterne` depuis le shell : Permission Denial (non exportée),
  et run-as échoue aussi (assertPackageMatchesCallingUid). Navigation des captures :
  taps depuis MainActivity (exportée) + vérification du focus `dumpsys window` ;
  coordonnées du tap ⛶ fragiles → retente si la liste d'étapes reste visible
  (dump uiautomator).
- Comparaison captures : recadrer la barre d'état (horloge), seuil 2 % des pixels,
  échantillonnage 1/4 px ; la fenêtre « choix d'itinéraire » dépend de MOTIS réseau
  → exclue de la baseline.
- `check` ne réécrit JAMAIS la baseline : `capture` (re-baseline) seulement après un
  changement visuel volontaire (ex. downsampling des images), et le noter dans le commit.
- Priming avant baseline : toute valeur calculée à l'ouverture d'un écran (distances
  mémorisées, traces, agrégats recalculés) doit être présente AVANT `capture`, sinon la
  baseline fige l'état pré-calcul et le `check` suivant sinalise l'état calculé comme
  régression — ouvrir l'écran une fois (ou relancer deux fois `capture`) avant de figer.
- Le réseau des tests est bouché par `Trajets.httpGet` (var interne remplaçable)
  avec faux JSON MOTIS/OSRM + CountDownLatch pour les callbacks sur Thread.
- SimpleDateFormat est laxiste : `Dates.valide("2026-13-45")` == true (pin du
  comportement dans les tests, ne pas « corriger » sans raison).
- `.gitignore` : ne pas réintroduire un motif global `captures/` (bloquerait
  `tools/captures/`, les baselines doivent être dans le dépôt).
- Un `check` qui échoue en même temps sur tous les écrans avec trames noires ou
  taps perdus (~40 %) = instabilité ENVIRONNEMENTALE de l'émulateur (ANR systemui,
  guest dans un mauvais état) : cold-restart l'AVD (`adb emu kill` + relance
  `-no-snapshot`, réinstaller l'APK après relance) avant de conclure une régression.
  Un `adb reboot` du guest ne répare PAS un canal tactile dégradé : seul le
  cold-restart côté hôte soigne.
  adb.exe est un outil natif Windows : lui passer des chemins `D:\...`, jamais
  `/d/...` (failed to stat).
- La baseline fige le comportement courant, BUGS INCLUS : le seuil 2 % est aveugle
  aux petits éléments (une bulle de ~80 px ≈ 0,3 % de l'écran) — un défaut visuel
  signalé par l'utilisateur passe un `check` vert. Vérifier au VISUEL (capture recadrée
  sur l'élément + vision) avant de conclure « pas de régression ».
- Reproduire un bug signalé par téléphone sur la MÊME version que le sien :
  `adb shell dumpsys package <pkg> | grep versionCode` côté émulateur, installer
  l'APK correspondant avant de diagnostiquer ; un dialogue de mise à jour in-app qui
  surgit pendant une navigation scriptée trahit un émulateur en retard sur la release.
  Ce dialogue BLOQUE les taps : l'installer la dernière release AVANT `capture`, sinon
  la navigation scriptée échoue avec le mauvais focus.
- Navigation des captures par TEXTE UI, pas par coordonnées figées : l'ordre de la
  liste change quand l'utilisateur ajoute un séjour (la carte de test peut passer
  derrière) — `captures.py` repère le séjour et la journée via le dump uiautomator
  (`bornes_texte`), avec repli sur les coordonnées ; le dump se lit depuis l'appareil
  (`cat /sdcard/window_dump.xml`) : `adb pull` écrirait un chemin HOTE inexistant et
  `ui_texte()` renverrait vide silencieusement. Après tout changement de layout,
  redériver les coordonnées de tap avec `tools/ui_coords.py <texte>` (centroïdes du
  dump) avant de re-baseline.
