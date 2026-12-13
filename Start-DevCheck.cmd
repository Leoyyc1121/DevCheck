@echo off
setlocal
title DevCheck
pushd "%~dp0" || exit /b 1
echo [DevCheck] Preparing the real workspace. Keep this window open.
set "DC_JDK="
if defined JAVA_HOME call :candidate "%JAVA_HOME%"
if not defined DC_JDK for /f "delims=" %%J in ('where javac.exe 2^>nul') do call :candidate "%%~dpJ.."
if not defined DC_JDK for /d %%J in ("%USERPROFILE%\.jdks\*" "%ProgramFiles%\Java\*" "%ProgramFiles%\Eclipse Adoptium\*" "%ProgramFiles%\Microsoft\jdk-*") do call :candidate "%%~fJ"
if not defined DC_JDK (
    echo DevCheck needs JDK 21 or newer. Set JAVA_HOME to a JDK and retry.
    goto :failed
)
set "JAVA_HOME=%DC_JDK%"
set "PATH=%JAVA_HOME%\bin;%PATH%"
rem Keep backend credentials out of Maven and its plugins. Restore only for the runtime.
setlocal
set "DEV_CHECK_MODEL_KEY="
set "DEV_CHECK_MODEL_PROFILE="
set "DEV_CHECK_SESSION_SECRET="
call mvnw.cmd -q -B -ntp -pl devcheck-it,devcheck-desktop -am pre-integration-test -Plauncher,integration,desktop -DskipTests -Ddc.prepare=true
if errorlevel 1 goto :failed
endlocal
set "DEV_CHECK_SESSION_SECRET="
"%JAVA_HOME%\bin\java.exe" -cp "devcheck-it\target\classes;devcheck-it\target\launcher-lib\*" edu.devcheck.it.env.DevCheckRuntimeHarness launch
if errorlevel 1 goto :failed
popd
exit /b 0

:candidate
if defined DC_JDK exit /b
if not exist "%~1\bin\javac.exe" exit /b
if not exist "%~1\release" exit /b
for /f "tokens=2 delims==" %%V in ('findstr /b "JAVA_VERSION=" "%~1\release"') do for /f "tokens=1 delims=.-" %%A in ("%%~V") do if %%A GEQ 21 set "DC_JDK=%~f1"
exit /b

:failed
echo DevCheck could not start. See the error above and README.md.
popd
if not defined DEV_CHECK_NONINTERACTIVE pause
exit /b 1
