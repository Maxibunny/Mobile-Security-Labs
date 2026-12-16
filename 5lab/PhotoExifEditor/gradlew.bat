@echo off
rem Download official Gradle Wrapper and verify SHA-256 if JAR is absent.
setlocal
cd /d "%~dp0"
set "WRAPPER_JAR=%~dp0gradle\wrapper\gradle-wrapper.jar"
if not exist "%WRAPPER_JAR%" (
  powershell -NoProfile -Command "$ErrorActionPreference='Stop'; $p=$env:WRAPPER_JAR; $tmp=$p+'.tmp'; try { Invoke-WebRequest -UseBasicParsing -Uri 'https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar' -OutFile $tmp; if ((Get-FileHash $tmp -Algorithm SHA256).Hash -ne '498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17') { throw 'Gradle wrapper checksum mismatch' }; Move-Item $tmp $p -Force } finally { if (Test-Path $tmp) { Remove-Item $tmp -Force } }"
  if errorlevel 1 exit /b 1
)
rem Use JAVA_HOME when available.
set "JAVA_EXE=java.exe"
if defined JAVA_HOME set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
"%JAVA_EXE%" -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
exit /b %ERRORLEVEL%
