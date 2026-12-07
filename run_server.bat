@echo off
chcp 65001 >nul
REM ============================================================
REM  NDBS Arena (Java) - Jalankan Matchmaking Server (TCP)
REM  Server ini harus jalan paling pertama, dan biarkan jendela
REM  ini terbuka. Client (run_game.bat) konek ke sini.
REM
REM  Pemakaian:
REM    run_server.bat                  -> IP server dideteksi otomatis
REM    run_server.bat 192.168.1.10     -> paksa IP yang dikirim ke client
REM                                       (pakai ini bila auto-detect salah,
REM                                        mis. ada adapter VPN / VirtualBox)
REM ============================================================
cd /d "%~dp0"

set JDBC=lib\sqlite-jdbc-3.36.0.3.jar

if not exist build\ndbs\tools\ServerMain.class (
    echo [INFO] Belum ada build. Jalankan build.bat dulu.
    call build.bat
)

if "%~1"=="" (
    java -cp "build;%JDBC%" ndbs.tools.ServerMain --host 0.0.0.0 --port 5000
) else (
    java -cp "build;%JDBC%" ndbs.tools.ServerMain --host 0.0.0.0 --port 5000 --advertise-host %~1
)

echo.
echo Server berhenti. Tekan tombol apa saja untuk menutup.
pause >nul
