@echo off
rem Demarre le serveur web (passerelle HTTP) sur http://localhost:8080
cd /d %~dp0
chcp 65001 > nul
title CarLink - serveur web
java -Dstdout.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dcarlink.http.port=8080 -cp out tn.carlink.web.CarLinkWebServer
pause
