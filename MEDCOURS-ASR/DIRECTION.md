# DIRECTION — 2026-11-30
Mission ouverte. B0/B1 : périmètre et règles du dépôt identifiés. B2/B3 : architecture candidate et risques documentés. B4/B5 : noyau Python testé en environnement Linux isolé ; 26 tests à la dernière exécution, dont trois arrêts brutaux de processus. Aucun test Android, aucune mesure ASR ni APK. B6/B7 ouverts.
Base du dépôt : 0dc3ffba875b89fecbf8c720908f562bd0e580a7. Branche isolée medcours-asr-20261130. Pas de fusion ni de release.
Prochaine étape : importer et vérifier le noyau, finaliser le port Android (service micro, journal atomique, worker ASR, UI), vérifier les fichiers de modèles et la licence, construire sur SDK Android, tester installation et endurance sur appareil.
Blocage actuel : environnement local sans SDK Android/Gradle détectés ; pas d'autorisation CI payante. Aucun résultat matériel déduit du laboratoire.
