# GitHub releases distribution + in-app auto-update (Android)

Standing user rule: every APK handover gets the source committed+pushed to the git repo AND a public GitHub release with the APK attached; the app self-updates from those releases.

## Handover pipeline (per release vN)

0. Preferred entry point: `tools/release.sh [N] [msg]` — bumps, runs tests+build AFTER the bump, gates on `aapt badging versionCode == N` (aborts before any commit/release otherwise), then commits, pushes and `gh release create` with the APK. `DRY=1` rehearses without touching git/release. Never hand-roll the steps again: the v100 loop bug (stale APK attached) came exactly from doing them in separate ad-hoc commands. **Sans argument N, le script calcule N = versionCode du `build.gradle.kts` + 1 : ne JAMAIS bumper manuellement avant de le lancer** (le bump manuel + son auto-incrémentation font sauter un numéro de tag — v130 bumpé à la main, script ayant publié v131) ; le bump manuel n'appartient qu'au parcours ad-hoc/DRY ci-dessous.
- **Capture gate (user rule)** : avant de committer/publier, capturer sur l'émulateur chaque écran modifié par la release et les joindre en `MEDIA:` au message qui annonce la remise ; si l'utilisateur a demandé de voir la capture AVANT («montre-moi une capture avant de commit et release»), la montrer et ne committer qu'après son feu vert — un message suivant qui ajoute du travail sans objection = continuer, embarquer les changements dans la même release et montrer TOUTES les captures dans le message de remise.
- **Gate « tout au vert » (règle utilisateur standing)** : ne lancer `tools/release.sh` que quand TOUT est vert — suite unitaire COMPLÈTE verte (`testDebugUnitTest` sans filtre : exception pré-release à la règle des tests ciblés) + parcours émulateur vérifié pour chaque fonctionnalité du lot ; un lot partiellement vérifié s'annonce dans le rapport, ne se release pas.

1. Bump `versionCode = N` and `versionName = "N"` in `build.gradle.kts` (N = incremental APK number) — uniquement dans le parcours ad-hoc : `tools/release.sh` sans argument possède le bump (versionCode+1).
2. Build AFTER the bump (never attach the APK of a previous build), copy `app/build/outputs/apk/debug/app-debug.apk` to `<app>-vN.apk`; attach THAT file in chat. `tools/release.sh` crée la release avec l'APK sous SON nom de base (`app-debug.apk`) : pour respecter la convention `<app>-vN.apk`, faire après coup `gh release upload vN <app>-vN.apk --clobber` ; l'asset `app-debug.apk` en surplus se supprime APRÈS l'upload du renommé : `gh release upload vN <app>-vN.apk --clobber` puis `gh release delete-asset vN app-debug.apk -y` (jamais la release sans asset ; l'UpdateChecker prend le premier asset `.apk`, l'ordre n'a pas d'effet fonctionnel). Passer des chemins Windows-style à `gh` : une expansion MSYS (`$TMPDIR/…`, `/tmp/…`) est refusée en « no matches found ». Before `gh release create/upload`: `aapt.exe dump badging <apk> | grep versionCode` must equal N. Symptom of a stale APK attached: user says «la maj a réussi» but the app reopens the old version and re-offers the same release in a loop. Fix afterwards: rebuild, `gh release upload vN <apk> --clobber`.
3. `gh release create vN --title "<App> vN" --notes "<changelog>" '<Windows path to the apk>'` — gh is a native Windows binary: pass `D:/...` paths, never bash `/tmp/...`.
4. Commit + push the source (the checker code must ship in the same APK it describes).

## In-app checker recipe (UpdateChecker)

- Check on app launch, in a background thread, silently on failure (offline / private repo must never block the app).
- Endpoint `https://api.github.com/repos/<owner>/<repo>/releases/latest` WITH a User-Agent header; parse `tag_name` (extract digits) and the first asset whose name ends in `.apk` (`browser_download_url`).
- Compare tag number > installed `versionCode` (PackageManager; minSdk < 28 → deprecated `versionCode` field with `@Suppress("DEPRECATION")`).
- Flow: dialog « Mise à jour disponible » → download APK into `cacheDir/update/` → install intent `ACTION_VIEW` + type `application/vnd.android.package-archive` via FileProvider + `FLAG_GRANT_READ_URI_PERMISSION`.
- Manifest: `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>`; `res/xml/file_paths.xml` needs a `<cache-path>` entry covering the update dir (authority `<pkg>.fileprovider`).
- API 26+ gate: if `!packageManager.canRequestPackageInstalls()`, toast + open `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for `package:<pkg>` before launching the install intent.

## Pitfalls

- Releases of a PRIVATE repo are invisible to anonymous clients (404 on `releases/latest`): auto-update only works with a PUBLIC repo — flipping visibility also publishes the code, so confirm with the user first.
- `gh repo edit --visibility public` requires `--accept-visibility-change-consequences`; without it nothing changes (error on stderr, easy to miss when piping).
- Right after private→public, anonymous API calls can keep 404-ing for a few minutes (propagation delay): retry after a pause instead of debugging the client; use authenticated `gh release list` meanwhile.
- End-to-end test without polluting releases: throwaway tag `v999` carrying the REAL APK (same versionCode → reinstall allowed). Expected on emulator: app dialog → download dialog → system install prompt (« Voulez-vous mettre à jour cette appli ? »). Then `gh release delete v999 --cleanup-tag -y`.
- A device that installed a build from BEFORE the checker shipped needs ONE manual install of the checker build; from then on updates are automatic — say so when handing over the first checker APK.
- **User-reported UI bugs may come from a STALE phone build** (e.g. empty map markers that were fixed versions ago): before debugging the code, check which versionCode the phone runs — the fix may already be released. Answer with the update path (in-app UpdateChecker dialog, or the release APK) instead of re-fixing shipped code. Symptom pattern: the reported defect matches a pre-fix screenshot exactly.
- `gh release create` has NO `-q`/`--quiet` flag (unknown shorthand flag error) — call it plain; the release URL on stdout is enough.
