#!/bin/sh
# Voraussetzung: JDK 25 und Gradle 9.9.4 im PATH
gradle build && echo "Fertige Mod: build/libs/texturehub-*.jar (nicht die -sources.jar)"
