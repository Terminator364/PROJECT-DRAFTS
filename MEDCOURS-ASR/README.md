# MEDCOURS-ASR — laboratoire Android hors ligne
Statut : incubation, aucune APK qualifiée. Objectif : enregistrer un cours long en français, conserver l'audio original et produire une transcription horodatée localement, sans abonnement ni réseau pendant le cours.

- Capture prioritaire, transcription différée par défaut puis hybride après calibration.
- Source audio immuable ; corrections séparées ; aucun résumé ne remplace la transcription.
- Cible Android ARM64, 4 à 8 Go RAM, avec mesure réelle avant activation du mode hybride.
- Moteur candidat : Canary 180M Flash INT8 via sherpa-onnx ; Whisper Base multilingue comme référence économique ; Parakeet V3 comme challenger qualité.
- Le laboratoire Python ne contient ni Android ni ASR réel ; il vérifie les invariants de stockage et de reprise.
- Aucun audio réel, donnée personnelle, secret, modèle binaire ou clé de signature dans ce dépôt public.
- Politique CI : règles racine AGENTS.md, aucune CI automatique ajoutée, aucune dépense autorisée.
- Documents : DIRECTION.md, MEMOIRE_MAITRE.md, DESIGN.md. Lancement des tests du laboratoire : `cd MEDCOURS-ASR/lab && python -m unittest -v`.
