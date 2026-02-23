@echo off
rem Thin wrapper: delegates to the parent project's gradlew.bat
"%~dp0..\gradlew.bat" %*
