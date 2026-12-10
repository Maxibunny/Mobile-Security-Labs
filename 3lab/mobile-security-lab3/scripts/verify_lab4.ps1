# Запуск из PowerShell. Без -Device проверяем сборку APK и unit-тесты.
# С -Device: дополнительно инструментальные тесты на подключённом тестовом AVD.
param([switch]$Device)
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    & .\gradlew.bat :notes:assembleDebug :client:assembleDebug :notes:testDebugUnitTest --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "Gradle build/unit tests failed (exit $LASTEXITCODE)" }
    if ($Device) {
        & .\gradlew.bat :notes:connectedDebugAndroidTest --stacktrace
        if ($LASTEXITCODE -ne 0) { throw "Instrumented tests failed (exit $LASTEXITCODE)" }
        Write-Host 'PASS: both APKs built; unit and instrumented tests completed.'
    } else {
        Write-Host 'PASS: both APKs built; unit tests completed. Device tests not run.'
    }
} finally { Pop-Location }
