@echo off
chcp 65001 >nul
REM ============================================================
REM  NDBS Arena (Java) - Jalankan CLIENT GAME (Swing)
REM
REM  Pemakaian:
REM    run_game.bat                     -> username diketik di dalam game
REM    run_game.bat budi                -> langsung sebagai "budi"
REM    run_game.bat budi 192.168.1.10   -> konek ke server di IP lain
REM
REM  Server (run_server.bat) HARUS sudah jalan lebih dulu.
REM ============================================================
cd /d "%~dp0"

set JDBC=lib\sqlite-jdbc-3.36.0.3.jar

if not exist build\ndbs\tools\ClientMain.class (
    echo [INFO] Belum ada build. Jalankan build.bat dulu.
    call build.bat
)

if "%~1"=="" (
    java -cp "build;%JDBC%" ndbs.tools.ClientMain
) else if "%~2"=="" (
    java -cp "build;%JDBC%" ndbs.tools.ClientMain --username %~1
) else (
    java -cp "build;%JDBC%" ndbs.tools.ClientMain --username %~1 --host %~2
)

echo.
echo Client berhenti. Tekan tombol apa saja untuk menutup.
pause >nul
