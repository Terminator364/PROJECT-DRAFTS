# MEDCOURS-ASR — Android hors ligne
Candidate 0.1.0-alpha, source Android non compilée. Objectif : enregistrer un cours long en français, conserver l'audio original et produire une transcription horodatée localement, sans abonnement ni réseau pendant le cours.

- Capture prioritaire, transcription différée initiale puis hybride uniquement après calibration.
- Source audio immuable ; corrections séparées ; aucun résumé ne remplace la transcription.
- Cible Android ARM64, 4 à 8 Go RAM ; mesures réelles à effectuer.
- Moteur candidat : Canary 180M Flash INT8 via sherpa-onnx ; Whisper Base multilingue et Parakeet V3 comme challengers.
- Laboratoire Python SQLite : référence de durabilité ; noyau Kotlin MC02 et journal de fichiers : composants portables de la candidate Android.
- 69 tests portables réussis ; stress synthétique 8 h écrit puis relu en deux exécutions. Aucun ASR réel, aucune APK compilée, aucun test sur téléphone.
- Aucun audio réel, donnée personnelle, secret, modèle binaire ou clé de signature dans ce dépôt public.
- Politique CI : règles racine AGENTS.md, aucune CI automatique ajoutée, aucun dispatch, aucune dépense autorisée.

Documents : DIRECTION.md, MEMOIRE_MAITRE.md, DESIGN.md, AUDIT_20.md, VALIDATION.md, android/README.md. 
Tests : depuis lab, python -m unittest -v ; depuis kotlin, kotlinc Core.kt Journal.kt Test.kt JournalTest.kt -include-runtime -d medcours-tests.jar puis java -jar medcours-tests.jar.
