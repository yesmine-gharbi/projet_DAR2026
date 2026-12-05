@echo off
rem Compile toutes les classes Java dans le dossier out\ (sans Maven ni Gradle)
cd /d %~dp0
if not exist out mkdir out
dir /s /b src\*.java > sources.txt
javac --release 17 -encoding UTF-8 -d out @sources.txt
if errorlevel 1 (
  echo.
  echo Echec de la compilation. Verifiez que le JDK 17 ou 21 est installe et que javac est dans le PATH.
  del sources.txt
  pause
  exit /b 1
)
del sources.txt
echo Compilation terminee : classes dans out\
pause
