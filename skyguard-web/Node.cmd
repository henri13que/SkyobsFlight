@echo off
setlocal
set "NODE_BIN="
for /f "delims=" %%F in ('where.exe node.exe 2^>nul') do if not defined NODE_BIN set "NODE_BIN=%%F"
if not defined NODE_BIN for /f "delims=" %%F in ('powershell.exe -NoProfile -Command "Get-AppxPackage OpenAI.CodexPrimaryRuntime* | Select-Object -ExpandProperty InstallLocation"') do if exist "%%F\dependencies\node\bin\node.exe" set "NODE_BIN=%%F\dependencies\node\bin\node.exe"
if not defined NODE_BIN (
  echo Install Node.js 24 from https://nodejs.org/
  exit /b 1
)
"%NODE_BIN%" "%~dp0setup.mjs" %1
