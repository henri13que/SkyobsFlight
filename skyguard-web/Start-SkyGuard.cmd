@echo off
cd /d "%~dp0"
call "%~dp0Node.cmd" start
if errorlevel 1 pause
