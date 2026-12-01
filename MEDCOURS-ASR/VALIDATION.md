# Preuves de laboratoire — 2026-11-30
## Reproduction
Python : depuis lab, python -m unittest -v. Résultat observé 33/33, 3.549 s, exit 0.
JVM : depuis kotlin, kotlinc Core.kt Journal.kt Test.kt JournalTest.kt -include-runtime -d medcours-tests.jar puis java -jar medcours-tests.jar. Kotlin 1.9.0, JRE 21.0.12, Linux. 24 + 12 = 36 tests réussis, exit 0.
Stress : kotlinc Core.kt Journal.kt StressTest.kt -include-runtime -d medcours-stress.jar ; java -Xmx128m -jar medcours-stress.jar 30 (ou 480, prévoir délai suffisant). Le premier test 480 min a expiré après écriture, aucun log de fin ; état finished et 5 760 blocs retrouvés. Reprise sur le répertoire synthétique préservé, compilation séparée de VerifyStressTest.kt avec Core.kt/Journal.kt.
30 min : 360 blocs, 95 fenêtres, 30 304 000 échantillons lus avec overlap, 57 618 728 octets, écriture 1 273 ms, inspection 322 ms, lecture 635 ms, zéro anomalie, RSS max 157 612 KiB, exit 0.
8 h (reprise) : 5 760 blocs, inspection 4 222 ms, 1 516 fenêtres, 485 040 000 échantillons lus avec overlap, lecture 5 518 ms, zéro anomalie, RSS max 120 796 KiB, exit 0. Aucun microphone, aucun moteur de reconnaissance, aucune mesure sur téléphone. Les chiffres de temps et de RSS ne sont pas transférables au matériel cible.
Manifeste XML source lu par ElementTree : INTERNET absent, service non exporté, type microphone. Manifest fusionné/permissions réelles non contrôlés.
## Correspondance Git vérifiée par relecture
19/19 blobs ci-dessous identiques aux copies locales au checkpoint source 1826aca8f4800a53e4a9e46198dc84acb51d4955.
```
4ac5147122275cb79ba505a0251849da46d05784 lab/core.py
e2ad0b11eba367def32cfd08da156b4e94ae8adf lab/test_core.py
51c408a658c7405717ac2170c0b899d0e5340dd7 kotlin/Core.kt
8e20ac436cb77cd2e94276f8427a7984bf90ae7e kotlin/Journal.kt
467d7f684682c582e716b691cead0724e389e53a kotlin/JournalTest.kt
a947fc6fcd7134e1b3383360766177f4110a6de7 kotlin/Test.kt
79b5101962375fafb52f5436c42d955b9f8e26ee kotlin/StressTest.kt
b02bb2c6da7e507ac38a3af5e0cf84429e5a454e kotlin/VerifyStressTest.kt
26b1ca7fdc77222f921afc4bce086c666b2279f7 android/.gitignore
de8ea93edb72319daae71113bd2b2c5ed33223b8 android/app/build.gradle.kts
37ca419f5f8b46d5304b1ee33826cf037aa475cc android/app/src/main/AndroidManifest.xml
a69fa73b30180ac821b056bda4899ba94844679f android/app/src/main/java/org/medcours/asr/MainActivity.kt
fb61f63273eb19b302deb931b8223b81f70c9a9b android/app/src/main/java/org/medcours/asr/Models.kt
e4ec2d2739d2b0a030184b8862e1de38fe9d1607 android/app/src/main/java/org/medcours/asr/RecorderService.kt
417afa583fa09a8591edecaa6f6070ff9ec57f00 android/app/src/main/java/org/medcours/asr/Runtime.kt
8592c1b26e6a0abf64a53271af4d06732728a0d4 android/app/src/main/java/org/medcours/asr/Transcriber.kt
b862c2fa62f59b4de774c8325ed0ba96ce618e75 android/build.gradle.kts
923f604f51351551b7c0a985cd06a4a1eb6b4a05 android/core/build.gradle.kts
bb2d73a745d6d24bfa5f229a07d3fb77f42f12e5 android/settings.gradle.kts
```

## C2 — 2026-11-30 — 0.1.1-alpha
Sources checkpoint e899f699b4c002d5f981ae237b6b66e645639d42. Reproduction :
- lab : python -m unittest -q (33 PASS).
- kotlin : kotlinc Core.kt Journal.kt Test.kt JournalTest.kt -include-runtime -d tests.jar ; java -jar tests.jar (24+20 PASS).
- kotlin : kotlinc Core.kt Journal.kt AudioExport.kt AudioExportTest.kt -include-runtime -d export.jar ; java -jar export.jar fixture.wav (10 PASS). Oracle indépendant Python wave : mono, largeur 2, 16 kHz, 4 frames, valeurs PCM (0,16384,-16384,32767), exact.
- android : python -m unittest -q test_build_candidate (6 PASS). Fixtures ZIP synthétiques ; aucun binaire natif exécuté. python build_candidate.py : ready=false, exit 2 ; Gradle/SDK API35/AAR absents.
- stress 30 min C2 : 360 blocs, 95 fenêtres, 30 304 000 échantillons, 57 618 805 octets, écriture 1203 ms, inspection 273 ms, lecture 574 ms, 0 anomalie. Test avant changement TR02 (pas utilisé par stress). 8 h C1 non répété.
- Comparaison C1/C2 : compilation séparée du code C1 dont blob SHA correspond au dépôt, suppression dernier bloc après fin : C1 tail_detected=false ; C2 tail_detected=true. Outilleur 1/1, base 0/1, admission false.
- 13 fichiers C2 relus, tous identiques aux blobs locaux :
```
33456dccce60ac4a369140c84c8fdc4032e51efe kotlin/Journal.kt
57816a76260b20f36e36a978231d9a87b56f4e0d kotlin/JournalTest.kt
94d3c7a6f9ecf7598dad040a96eb83621e39fbc8 kotlin/AudioExport.kt
5271d3654630ca4f84cb040ae76b956865978a97 kotlin/AudioExportTest.kt
82f24bf78e067a8c7c7734f0721aecfa048fb6a9 kotlin/StressTest.kt
0493c39e8466d2d10520bb95a2c950911bca9a3d android/app/src/main/java/org/medcours/asr/RecorderService.kt
feb194828a745edee3f354edd89f5b35f05ca84d android/app/src/main/java/org/medcours/asr/Runtime.kt
0a932d553b26141cd5c97db713f0132b4c5c3758 android/app/src/main/java/org/medcours/asr/Transcriber.kt
e75ae6dbf5cee13fa73850382dc231b121711e1b android/app/src/main/java/org/medcours/asr/MainActivity.kt
5346fffc5328f993fe4a50eab352a5e6dc9638f0 android/build_candidate.py
010fafef43e91b6a1621bc906e11ea5a14af068a android/test_build_candidate.py
0caba5e796bb3d2f9c1d58d5530bdaf9f264fd18 android/app/build.gradle.kts
986b7c883c6c8c9c22b038acccf973aec6fa7616 android/.gitignore
```
Total 93 tests portables. Oracle, stress et comparaison C1/C2 comptés séparément. Aucune mesure de modèle, aucun test APK ni Android réel.
