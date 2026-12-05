@echo off
rem Demarre le serveur TCP (port 5000) et le serveur RMI (ports 1099 et 1100) dans le meme processus
cd /d %~dp0
chcp 65001 > nul
title CarLink - serveurs TCP + RMI
java -Dstdout.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -cp out tn.carlink.server.CarLinkServerMain
pause
