@echo off
setlocal
pushd "%~dp0" || exit /b 1
set "CSC=%SystemRoot%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not exist "%CSC%" set "CSC=%SystemRoot%\Microsoft.NET\Framework\v4.0.30319\csc.exe"
if not exist "%CSC%" (
  echo .NET Framework 4.x compiler not found. Use Start-DevCheck.cmd instead.
  popd
  exit /b 1
)
"%CSC%" /nologo /target:winexe /platform:anycpu /codepage:65001 /optimize+ /out:DevCheck.exe /reference:System.Windows.Forms.dll /reference:System.Drawing.dll "devcheck-desktop\windows\DevCheck.cs"
set "RC=%ERRORLEVEL%"
if "%RC%"=="0" echo DevCheck.exe is ready.
popd
exit /b %RC%
