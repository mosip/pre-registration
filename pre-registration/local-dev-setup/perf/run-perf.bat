@echo off
REM Performance load for Pre-Registration. From local-dev-setup\perf
REM
REM   run-perf.bat mix     [count] [workers]
REM   run-perf.bat k6      [scenario] [count] [vus]
setlocal EnableExtensions EnableDelayedExpansion
cd /d "%~dp0"

set "CMD=%~1"
if "%CMD%"=="" set "CMD=help"
if /I "%CMD%"=="-h" set "CMD=help"
if /I "%CMD%"=="--help" set "CMD=help"
if /I "%CMD%"=="/?" set "CMD=help"

set "PY="
where py >nul 2>&1 && set "PY=py -3"
if not defined PY where python >nul 2>&1 && set "PY=python"

if /I "%CMD%"=="help" goto :help
if /I "%CMD%"=="k6" goto :k6
if /I "%CMD%"=="mix" goto :py
if /I "%CMD%"=="login" goto :py
if /I "%CMD%"=="create" goto :py
if /I "%CMD%"=="book" goto :py
if /I "%CMD%"=="edit" goto :py
if /I "%CMD%"=="rebook" goto :py
if /I "%CMD%"=="cancel" goto :py
if /I "%CMD%"=="discard" goto :py
if /I "%CMD%"=="sync" goto :py
echo error: unknown command "%CMD%"
goto :help

:need_py
if not defined PY (
  echo error: Python 3 is required ^(py -3 or python^)
  exit /b 1
)
exit /b 0

:help
echo Local Pre-Registration performance ^(host :9090^)
echo.
echo   run-perf.bat mix     [count] [workers]   default 40 8
echo   run-perf.bat login   [count] [workers]
echo   run-perf.bat create  [count] [workers]
echo   run-perf.bat book    [count] [workers]
echo   run-perf.bat edit    [count] [workers]
echo   run-perf.bat rebook  [count] [workers]
echo   run-perf.bat cancel  [count] [workers]
echo   run-perf.bat discard [count] [workers]
echo   run-perf.bat sync    [count] [workers]
echo   run-perf.bat k6      [scenario] [count] [vus]   default mix 40 8
echo.
echo Captcha is off locally; OTP is 111111. Mix weights match the 1.4.0 perf sheet.
exit /b 0

:py
call :need_py
if errorlevel 1 exit /b 1
set "N=%~2"
if "%N%"=="" set "N=40"
set "W=%~3"
if "%W%"=="" set "W=8"
%PY% load.py %CMD% --count %N% --workers %W%
exit /b %ERRORLEVEL%

:k6
where k6 >nul 2>&1
if errorlevel 1 (
  echo error: k6 is required on PATH  https://k6.io
  exit /b 1
)
set "S=%~2"
if "%S%"=="" set "S=mix"
set "N=%~3"
if "%N%"=="" set "N=40"
set "V=%~4"
if "%V%"=="" set "V=8"
k6 run -e SCENARIO=%S% -e COUNT=%N% -e VUS=%V% k6-scenarios.js
exit /b %ERRORLEVEL%
