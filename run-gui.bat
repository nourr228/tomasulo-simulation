@echo off
rem Double-click to build and start the GUI.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-gui.ps1" %*
if errorlevel 1 pause
