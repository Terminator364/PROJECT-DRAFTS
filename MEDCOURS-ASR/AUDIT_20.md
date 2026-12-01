# Audit et contre-audit — 20 axes, checkpoint 2026-11-30
Ce registre distingue les essais réellement exécutés, les revues statiques et les contrôles encore bloqués. Il ne prétend pas représenter 20 cycles complets de build/install/test Android. Aucun modèle ASR n'a été exécuté.
| Axe | Audit / contre-audit / amélioration | Preuve et état |
|---|---|---|
| 01 Modèle | Canary 180M Flash INT8 retenu pour essais ; Whisper Base et Parakeet V3 challengers ; ne pas extrapoler les mesures CPU de PC au téléphone | PARTIAL documentation modèle et configuration vérifiées ; WER/RTF/PSS téléphone non mesurés |
| 02 Moteur | Examen Kotlin OfflineRecognizer et OfflineStream au commit immuable ; libération explicite du stream et moteur ; version native non présumée | PARTIAL source examinée, AAR non téléchargée |
| 03 Construction | Android ARM64, API 26/35, Java 17 ; dépendances versionnées et SHA AAR obligatoire ; aucune compilation Android locale | BLOCKED SDK/Gradle/AAR absents ; contrôle final manifeste fusionné non effectué |
| 04 Micro | Service au premier plan type microphone, permission utilisateur, notification visible, pas de démarrage caché | PARTIAL manifeste XML vérifié ; comportement Android réel non testé |
| 05 Concurrence | Réservation idle→starting→recording, arrêt hors service traité ; finalisation sur thread principal ; pas de calcul ASR concurrent | PARTIAL correction statique, tests instrumentés nécessaires |
| 06 Durabilité | Blocs 5 s, file bornée, fsync fichier+répertoire, renommage atomique ; audio source séparé | PASS laboratoire Python/Kotlin ; fsync Android non testé |
| 07 Métadonnées | MC01 acceptait une modification d'offset non authentifiée ; MC02 couvre offset et longueur dans SHA-256 | PASS régression reproduite puis corrigée ; compatibilité binaire Python/Kotlin testée |
| 08 Crash | Arrêt brutal avant/ après rename et commit ; fichiers temporaires valides restaurés, suspects conservés | PASS trois arrêts réels de processus Python et tests récupération JVM ; force-stop Android non testé |
| 09 Lacunes | Absence/corruption d'audio invalide travail et signale anomalie ; aucun remplissage silencieux | PASS fixtures ; détection pertes microphone par horloge monotone reste ouverte |
| 10 Ordre | Un append ne peut sauter un prédécesseur ni recouvrir un bloc ; inspection signale discontinuités | PASS tests Kotlin/Python |
| 11 File ASR | Défaut reproduit : audio supprimé après planification ou avant claim accepté ; contrôle à chaque transition | PASS régressions Python ; worker Android différent (journal de fichiers) à intégrer/tester |
| 12 Résultats | Résultat immuable par modèle+fenêtre, empreinte audio ; source modifiée = résultat non réutilisable | PASS tests Python/Kotlin, texte de fixture uniquement |
| 13 Fenêtres | 20 s, overlap 1 s, aucun passage à travers un gap ; index binaire accélère lecture | PASS tests de découpage et 1 516 fenêtres d'une session synthétique de 8 h ; alignement textuel non réalisé |
| 14 Échelle | Premier stress 8 h interrompu par délai outil ; 5 760 fichiers et état finished retrouvés ; inspection+lecture reprises séparément | PASS écritures/lecture synthétiques réconciliées, 0 anomalie ; aucune capture réelle |
| 15 Ressources | Priorité enregistrement ; seuils conservateurs et hystérésis ; télémétrie inconnue bloque ASR ; hybride désactivé | PASS logique JVM ; seuils, autonomie et RAM native non calibrés |
| 16 Import | Trois fichiers autorisés, tailles bornées, copie par flux, activation atomique, hash du contenu + AAR/config | PARTIAL revue statique ; authenticité des modèles et compatibilité JNI non qualifiées |
| 17 Confidentialité | Manifest source sans INTERNET ni accès stockage global ; service non exporté ; backup désactivé ; consentement explicite | PARTIAL XML source vérifié ; vérifier manifeste fusionné et comportement OEM |
| 18 Médecine | Pas de correction silencieuse ni de résumé substitué ; export brut ; erreurs critiques à évaluer | OPEN corpus français médical consentant et annotation des termes critiques non disponibles |
| 19 Export | TXT horodaté, lacunes et fenêtres non transcrites signalées, chevauchements annoncés ; aucune fausse précision | PARTIAL code source, SAF sur appareil non testé ; WAV/SRT/PDF et lecture audio à ajouter |
| 20 UX/recette | Écran simple, bouton arrêt, bibliothèque, import modèle ; priorité version économique différée | PARTIAL prototype source ; UI professionnelle, écran éteint, appels, thermique, interruption Android et APK signée restent ouverts |

## Résultat et limites
69 tests unitaires réussis : Python 33 ; Kotlin 24 + journal 12. Tests synthétiques sans ASR. Trois régressions appariées envoyées à Outilleur universel : référence 0/3, candidat 3/3, régressions 0, gain coût absent, admission false ; calcul sur mesures fournies et non certification indépendante. La première invocation comparateur avec clé id a été refusée (cas uniques et scores binaires requis) ; relance avec clé cas acceptée. Examen source OfflineStream.kt au même commit, blob c354228eec0f688cbb469d92a19ff2d73c68bf73 : acceptWaveform, release.
Aucune APK produite, aucune installation, aucune publication de release, aucune CI dispatchée. Sources Android révisées statiquement ; compiler avant toute promesse de fonctionnement. Le nombre de cycles complets produit est inférieur à 20 ; les 20 axes ci-dessus sont la grille d'audit effectivement parcourue et les contrôles encore requis.

## C2 — Réouverture ciblée des axes 02,03,06–12,14,16,19,20
- PASS portable : WAV et ZIP, oracle indépendant ; scellage fin de cours (5 nouveaux tests), intégrité TR02 et récupération du texte (3), export (10), préflight fixtures (6). 93 tests au total. Non-régression suites historiques relancées.
- PASS apparié limité : C1 dernier bloc supprimé invisible ; C2 visible. Aucune qualification ASR déduite.
- PARTIAL : UI export/pause et seal enregistreur écrits mais non compilés, archive externe potentiellement incomplète en cas d'I/O interrompue (marqueur de fin ZIP absent), les interruptions microphone ne sont pas encore horodatées par horloge matérielle.
- BLOCKED : SDK/AAR non disponibles localement et outils non détectés sur HP aux chemins examinés ; pas de preuve APK. Source Sherpa v2.0.3 vérifiée ; digest de release déclaré, pas de vérification des octets AAR. Aucune CI déclenchée. L'interface de lecture intégrée, alignement chevauchement et benchmark médical restent ouverts. Le compteur 20 axes n'est toujours pas 20 cycles Android achevés.
