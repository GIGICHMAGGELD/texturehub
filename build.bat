@echo off
REM Voraussetzung: JDK 25 und Gradle 9.9.4 im PATH
gradle build
echo.
echo Fertige Mod: build\libs\texturehub-*.jar (NICHT die -sources.jar)
pause
