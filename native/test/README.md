# Empfangstest ohne iPhone

`sender.py` spielt ein iPhone nach (Kopplung, FairPlay, SETUP, verschlüsselter H.264-Strom). `Probe.java` empfängt über denselben nativen Code, auf einem Linux-Rechner gebaut. `audio_stub.cpp` ersetzt die Tonausgabe, `android/log.h` das Android-Protokoll.
`run.sh` vergleicht die empfangenen Bilder mit den gesendeten. Die Pfade darin gelten für die Entwicklungsumgebung und sind anzupassen.
